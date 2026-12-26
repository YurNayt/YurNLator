import os
from pathlib import Path
import subprocess
import tempfile
import unittest

from tools.panvk.report11 import pending, records, reuse

SRC = Path(__file__).resolve().parents[1] / "tools/panvk"


class DevEleven(unittest.TestCase):
    def test_fragment_backlog_and_rotation(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            exe = root / "probe"
            subprocess.run(["cc", "-pthread", "-Wall", "-Wextra", "-Werror", "-I", SRC,
                            SRC/"ydc_trace.c", "-x", "c", "-", "-o", exe], input=r"""
#include "ydc_trace.h"
int main(void) {
    uint64_t page[512]={0};
    int q=1, d=2;
    ydc_event("geom_slot",&q,4096,0,0,8192);
    ydc7_queue(&d,&q,page,1);
    ydc_event("emit",&q,0,0,0,7);
    ydc_event("dependency",&q,0,7,1ull<<32,7);
    ydc_event("emit",&q,123,1584,1,7);
    ydc_event("geom_slot",&q,4160,1,0,16384);
    page[0]=7;
    page[8]=6;
    page[11]=(1ull<<44)|7;
    page[Y7_BASE/8+Y7_POINTS+Y7_FINISH]=1ull<<32|7;
    ydc_event("emit",&q,0,0,1,8);
    ydc_event("geom_slot",&q,4096,0,0,8192);
    ydc_event("vb",&q,0,0,0,0);
    ydc_snapshot("fs_heap",&q,4096,page,32,8);
    ydc_snapshot("ring",&q,4096,page,32,8);
    ydc_fault("test",&d,1,0x72,0);
    return 0;
}
""", text=True, check=True)
            for lite in ("1", "0"):
                env = dict(os.environ, YURN_VK_ERROR_PREFIX=str(root/lite), YDC_VK_ERRORS="1",
                           YDC_VK_DEEP="1", YDC_MODE="HEAP_ISOLATE", PANVK_YDC_LITE=lite)
                subprocess.run([exe], env=env, check=True)
                path = next(root.glob(lite+"-*.flight"))
                rows = list(records(path))
                tags = {r.tag for r in rows}
                self.assertIn("fs_heap", tags)
                for tag in ("ring", "vb"):
                    self.assertEqual(tag in tags, lite == "0")
                text = "\n".join(pending(rows))
                for value in ("FS=7 ", "preFS=7 ", "FINISH_FRAGMENT", "VT >= 7", "bytes=1584"):
                    self.assertIn(value, text)
                heap = path.with_suffix(".heap")
                self.assertIn("desc=1 chunk=1 завершение не подтверждено=2", list(reuse(heap))[-1])
                heap.write_text(heap.read_text().replace("slot_seen ", "queue_close "))
                self.assertIn("desc=0 chunk=0", list(reuse(heap))[-1])
