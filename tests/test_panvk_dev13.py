import os
from pathlib import Path
import subprocess
import tempfile
import unittest

from tools.panvk.report13 import analyze, allocations, locate

SRC = Path(__file__).resolve().parents[1] / "tools/panvk"


class DevThirteen(unittest.TestCase):
    def test_bounds_and_generation(self):
        rows = [dict(op=op, seq=i, obj="1", va="0x1000", bytes=n)
                for i, (op, n) in enumerate([("alloc", 64), ("free", 64), ("alloc", 32)], 1)]
        self.assertIn("live BO#1", locate(allocations(rows, 1), 0x1020, 32))
        self.assertEqual("unknown", locate(allocations(rows, 2), 0x1000, 1))
        self.assertIn("overrun BO#3", locate(allocations(rows, 3), 0x1010, 17))
        self.assertEqual("unknown", locate(allocations(rows, 3), 0x1020, 1))

    def test_submit_metadata(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            exe = root / "probe"
            subprocess.run(["cc", "-pthread", "-Wall", "-Wextra", "-Werror", "-I", SRC,
                            SRC/"ydc_trace.c", "-x", "c", "-", "-o", exe], input=r"""
#include "ydc_trace.h"
#include <stdlib.h>
int main(int argc, char **argv) {
    (void)argc;
    int q=1, d=2, cmd=3, other=4, bo=5;
    uint64_t page[512]={0}, code[198]={0}, mem[64]={0};
    unsigned n = atoi(argv[1]);
    ydc7_queue(&d,&q,page,2);
    ydc_range("BO",&d,&bo,0x1000,sizeof(mem),0,true);
    ydc_mapping(&d,&bo,0x1000,sizeof(mem),mem);
    mem[0]=(1ull<<56)|0x1040;
    mem[1]=64;
    mem[8]=2;
    mem[10]=0x1100;
    mem[12]=9|(64ull<<32);
    mem[13]=0x11f0;
    code[19]=(1ull<<56)|(40ull<<48)|0x10c3;
    code[20]=(1ull<<56)|(58ull<<48)|0x2000;
    ydc_event("fs",&cmd,0x9001,0,0,0);
    uint64_t start=ydc_start();
    ydc_event("fs",&other,0x8001,0,0,0);
    ydc_event("fs",&cmd,0x1001,0,0,0);
    ydc_event("fs",&cmd,0x1001,0,0,0);
    ydc_event("fs",&cmd,0x11c5,0,0,0);
    ydc_root13(&q,1,0x3000,code,n,198,&d,&cmd,start);
    ydc_event("emit",&q,0x3000,n*8,1,1);
    ydc_mapping(&d,&bo,0,0,NULL);
    ydc_range("BO",&d,&bo,0x1000,sizeof(mem),0,false);
    page[11]=(1ull<<44)|1;
    code[19]=0;
    for (unsigned i=0;i<200;i++)
        ydc_root13(&q,1,0x3000,code,195,198,&d,&cmd,start);
    ydc_fault("group",&d,0,0xc1,0);
}
""", text=True, check=True)
            for n, enabled in ((195, "1"), (198, "1"), (194, "1"), (195, "0")):
                prefix = str(n) + enabled
                env = dict(os.environ, YURN_VK_ERROR_PREFIX=str(root/prefix), YDC_VK_ERRORS="1",
                           YDC_VK_DEEP="1", YDC_MODE="HEAP_ISOLATE", PANVK_YDC_LITE="1",
                           PANVK_YDC_PHASES="1", PANVK_YDC_FS=enabled)
                subprocess.run([exe, str(n)], env=env, check=True)
                text = "\n".join(analyze(next(root.glob(prefix+"-*.v7"))))
                if n == 194 or enabled == "0":
                    self.assertIn("Нет сохранённого", text)
                    continue
                self.assertIn("raw=0x10c3 va=0x10c0 live", text)
                self.assertIn("unknown map=0", text)
                self.assertIn("texture source=0x1040 va=0x1100 bytes=32 live", text)
                self.assertIn("buffer source=0x1060 va=0x11f0 bytes=64 overrun", text)
                self.assertIn("-> unknown", text)
                self.assertIn("'table_unreadable': 1", text)
                self.assertIn("'set': 1", text)
