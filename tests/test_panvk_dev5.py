import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

from tools.panvk.unpack import extract
from tools.panvk.compare import compare


class DevFive(unittest.TestCase):
    def test_resubmit_and_release(self):
        src = Path(__file__).resolve().parents[1] / "tools/panvk"
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            exe = root / "probe"
            subprocess.run(["cc", "-pthread", "-Wall", "-Wextra", "-Werror", "-I", src,
                            src / "ydc_trace.c", "-x", "c", "-", "-o", exe],
                           input="""
#include "ydc_trace.h"
#include <assert.h>
int main(void) {
  int cmd = 0, dev = 0;
  uint64_t table[] = {0x100000000010000ull, 96};
  uint32_t bytes[] = {9, 4, 0x20000, 0, 0, 0, 0, 0,
                      9, 5, 0x20000, 0, 0, 0, 0, 0,
                      2, 0, 0, 0, 0x30000, 0, 0, 0};
  uint32_t data = 123;
  assert(ydc_option(YDC_SYNC) && ydc_option(YDC_HOLD) && ydc_option(YDC_QUARANTINE));
  ydc_mapping(&dev, bytes, 0x10000, sizeof(bytes), bytes);
  ydc_mapping(&dev, &data, 0x20000, 4, &data);
  uint64_t start = ydc_start();
  ydc_table(&cmd, 0x50000, table, 1);
  ydc_inputs(&dev, &cmd, start);
  ydc_mapping(&dev, &data, 0, 0, NULL);
  ydc_inputs(&dev, &cmd, start);
  data = 321;
  ydc_mapping(&dev, &data, 0x20000, 4, &data);
  ydc_inputs(&dev, &cmd, start);
  ydc_inputs(&dev, &cmd, ydc_start());
  for (int i = 0; i < 4100; ++i)
     ydc_event("emit", &cmd, 1, 8, 1, i);
  ydc_fault("test", &dev, 0, 0xc1, 0);
}
""", text=True, check=True)
            env = dict(os.environ, YURN_VK_ERROR_PREFIX=str(root / "trace"),
                       YDC_VK_ERRORS="1", YDC_VK_DEEP="1", YDC_SYNC="1", YDC_HOLD="1",
                       YDC_QUARANTINE="1", YDC_INPUTS="1", YDC_LIVE="1")
            subprocess.run([exe], env=env, check=True)
            trace = next(root.glob("*.panvk"))
            self.assertEqual(next(root.glob("*.live")).stat().st_size, 4096*192)
            for kind in ("short_map", "past_map", "unknown_map", "modes=31"):
                self.assertIn(kind, trace.read_text())
            dest = root / "decoded"
            info = extract(next(root.glob("*.raw")), dest)
            self.assertEqual(info["counts"]["set_bytes"], 3)
            samples = [r for r in map(json.loads, (dest / "index.jsonl").read_text().splitlines())
                       if r["kind"] == "buffer"]
            self.assertEqual([r["hex"] for r in samples], ["41010000", "7b000000"])
            self.assertNotEqual(samples[0]["y"], samples[1]["y"])

    def test_compare(self):
        with tempfile.TemporaryDirectory() as d:
            tmp = Path(d)
            path = tmp / "test.panvk"
            (tmp / "test.panvk.cs1").write_text("CSF pid=9 queue=0x5 target=2 completed=1\n")
            (tmp / "summary.json").write_text('{"pid":9,"complete":true}')
            rows = [dict(kind="shader", gpu="0xff", seq=1, x="0xab", verified=True)]
            events = ["DRIVER pid=9"]
            for job in [1, 2]:
                n = job*10
                rows.append(dict(kind="root", seq=n+2, gpu="0x10", obj="0x5", x="0x1", y="0x1"))
                (tmp / f"root-{n+2}-10.bin").write_bytes(bytes([job])*8)
                events.extend([f"EVENT kind=begin obj=0x1 gpu=0x0 seq={n}",
                               f"EVENT kind=fs_code obj=0x1 gpu=0xff seq={n+1}",
                               f"EVENT kind=stream obj=0x1 gpu=0x10 x=1 seq={n+3}",
                               f"EVENT kind=emit obj=0x5 gpu=0x10 x=1 y={job} seq={n+4} bytes=8"])
            path.write_text("\n".join(events))
            (tmp / "index.jsonl").write_text("\n".join(map(json.dumps, rows)))
            result = compare(path, tmp)["comparisons"][0]
            self.assertTrue(result["same_fragment_sequence"])
            self.assertTrue(result["opcode_changes"])
