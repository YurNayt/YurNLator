import os
from pathlib import Path
import subprocess
import tempfile
import unittest

from tools.panvk.report19 import analyze, snapshot, changes

SRC = Path(__file__).resolve().parents[1] / "tools/panvk"


class Dev19(unittest.TestCase):
    def test_partial_capture(self):
        meta = bytes(24) + (1).to_bytes(8, "little")
        rows = [(24, 4096, 64, 1, meta), (27, 4096, 32, 1, bytes(32))]
        self.assertEqual(snapshot(rows, 24, 4096, 64, 1), (None, None))
        self.assertEqual(changes(None, bytes(64)), "unknown")

    def test_fbd_and_remap(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            exe = root / "probe"
            subprocess.run(["cc", "-pthread", "-Wall", "-Wextra", "-Werror", "-I", SRC,
                            SRC/"ydc_trace.c", "-x", "c", "-", "-o", exe], input=r"""
#include "ydc_trace.h"
#include <assert.h>
int main(int argc, char **argv) {
    (void)argv;
    int dev=1, q=2, bo=3, cmd=4;
    uint64_t page[512]={0}, code[198]={0};
    uint32_t mem[48]={0};
    assert(ydc_option(Y18_BASE));
    assert(ydc_option(Y15_WAIT)==(argc==3));
    ydc7_queue(&dev,&q,page,2);
    ydc_range("BO",&dev,&bo,0x1000,sizeof(mem),0,true);
    ydc_mapping(&dev,&bo,0x1000,sizeof(mem),mem);
    uint64_t start=ydc_start();
    mem[8]=973|(549<<16);
    mem[33]=0x201;
    mem[40]=0x1020;
    ydc_snapshot("framebuffer",&cmd,0x1000,mem,sizeof(mem),0);
    mem[1]=7;
    ydc_fb17(&cmd,1,0x1000,sizeof(mem),974,550,4096,16384,1,1,1,0);
    for (unsigned j=1; j<=2; ++j) {
        ydc_root13(&q,1,0x80000,code,198,198,&dev,&cmd,start);
        ydc_mapping(&dev,&bo,0,0,NULL);
        ydc_mapping(&dev,&bo,0x1000,sizeof(mem),mem);
        mem[2]++;
        ydc_event("submit",&q,0x80000,198*8,1,j-1);
        ydc_event("emit",&q,0x80000,198*8,1,j);
        ydc18_publish(&q,j);
    }
    page[8]=1;
    ydc_range("BO",&dev,&bo,0x1000,sizeof(mem),0,false);
    ydc_range("BO",&dev,&bo,0x1000,sizeof(mem),0,true);
    ydc_fault("group",&dev,0,0x086002c1,0);
}
""", text=True, check=True)
            for i in range(3):
                env = {k: v for k, v in os.environ.items() if not k.startswith(("YDC_", "PANVK_"))}
                env.update(YURN_VK_ERROR_PREFIX=str(root/str(i)), YDC_VK_ERRORS="1", YDC_VK_DEEP="1",
                           YDC_MODE="BASELINE", PANVK_YDC_FBD19=str(int(i > 0)),
                           PANVK_YDC_WAIT19=str(int(i != 1)))
                subprocess.run([exe] + ["x"]*i, env=env, check=True)
                text = "\n".join(analyze(next(root.glob(str(i)+"-*.v7"))))
                if not i:
                    self.assertIn("FBD19 off", text)
                    continue
                for expected in (f"WAIT19={i-1}", "TRANSLATION_FAULT_L1 access=read",
                                 "pre_emit VT/FS/C=0/0/0", "pack→root=0x4,0x8 root→submit=0x8",
                                 "FBD BO changed or released", "FBD mapping changed", "map=(2,", "→(3,", "overlap_at_submit FS=1",
                                 "FBD dimensions=974x550 plan=974x550", "rt0=0x1020 live"):
                    self.assertIn(expected, text)
