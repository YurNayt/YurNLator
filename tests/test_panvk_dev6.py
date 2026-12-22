import os
from pathlib import Path
import subprocess
import tempfile
import unittest

from tools.panvk.unpack import extract
from tools.shaders.analyze_vk import analyze_driver


class MaxCapture(unittest.TestCase):
    def test_bytes_limits_and_lifetime(self):
        src = Path(__file__).resolve().parents[1] / "tools/panvk"
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            exe = root / "probe"
            subprocess.run(["cc", "-pthread", "-Wall", "-Wextra", "-Werror", "-I", src,
                            src / "ydc_trace.c", "-x", "c", "-", "-o", exe],
                           input=r"""
#include "ydc_trace.h"
#include <assert.h>
#include <string.h>
static unsigned char data[1024*1024];
int main(void) {
  int dev = 0, cmd = 0;
  assert(ydc_option(YDC_MAX) && ydc_option(YDC_INPUTS));
  uint64_t table[] = {0x100000000010000ull, 64};
  uint32_t set[] = {9, 1024, 0x20000, 0, 0, 0, 0, 0,
                    2, 0, 0, 0, 0x11000, 0, 0, 0};
  uint32_t plane[] = {0x1a, 32768, 0x20000, 0, 0, 0, 0, 0};
  ydc_event("hold_set", &cmd, 0, 0, 0, 0);
  for (int i=0; i<17000; i++) ydc_event("emit", &cmd, 0, 0, 1, i);
  for (int i=0; i<12; i++) {
    memset(data, i, sizeof(data));
    ydc_snapshot("large", &cmd, i, data, sizeof(data), 0);
  }
  ydc_mapping(&dev, set, 0x10000, sizeof(set), set);
  ydc_mapping(&dev, plane, 0x11000, sizeof(plane), plane);
  ydc_mapping(&dev, data, 0x20000, sizeof(data), data);
  uint64_t start = ydc_start();
  ydc_event("begin", &cmd, 0, 0, 0, 0);
  ydc_event("idx_range", &cmd, 0x20004, 100, 0, 0);
  ydc_event("vb", &cmd, 0x11ffff, 2, 0, 0);
  ydc_table(&cmd, 0x50000, table, 1);
  ydc_inputs(&dev, &cmd, start);
  ydc_mapping(&dev, data, 0, 0, NULL);
  memset(data, 42, sizeof(data));
  ydc_inputs(&dev, &cmd, start);
  ydc_fault("test", &dev, 0, 0xc1, 0);
}
""", text=True, check=True)
            env = dict(os.environ, YURN_VK_ERROR_PREFIX=str(root / "trace"),
                       YDC_VK_ERRORS="1", YDC_VK_DEEP="1", YDC_MAX="1",
                       YDC_MAX_MIB="8", YDC_INPUTS="0", YDC_LIVE="0")
            subprocess.run([exe], env=env, check=True)
            path = next(root.glob("*.panvk"))
            report = analyze_driver(path.read_text(), int(path.name.split("-")[-1].split(".")[0]))
            self.assertEqual(report["trace"]["total_hold_set"], "1")
            self.assertNotIn("hold_set", report["event_counts"])
            dest = root / "out"
            info = extract(next(root.glob("*.raw")), dest)
            self.assertTrue(info["complete"])
            self.assertLessEqual(info["extra_bytes"], 8*1024*1024)
            self.assertEqual(info["counts"]["full_snapshot"], 7)
            self.assertNotIn("vertex_bytes", info["counts"])
            for name, size in (("image_bytes", 16384), ("index_bytes", 100), ("full_buffer", 1024)):
                self.assertEqual(info["counts"][name], 1)
                self.assertEqual(next(dest.glob(name+"-*.bin")).read_bytes(), bytes([11])*size)
            self.assertEqual(info["clipped_retained"], 1)
