import os
from pathlib import Path
import subprocess
import tempfile
import unittest

from tools.panvk.report14 import analyze

SRC = Path(__file__).resolve().parents[1] / "tools/panvk"


class DevSeventeen(unittest.TestCase):
    def test_fragment_plans_and_shader_groups(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            exe = root / "probe"
            subprocess.run(["cc", "-pthread", "-Wall", "-Wextra", "-Werror", "-I", SRC,
                            SRC/"ydc_trace.c", "-x", "c", "-", "-o", exe], input=r"""
#include "ydc_trace.h"
int main(void) {
    int q=1, dev=2, cmd=3, other=4, bo=5;
    uint64_t page[512]={0}, code[198]={0}, mem[256]={0};
    unsigned horizontal=ydc_option(Y17_HORIZONTAL);
    code[60]=(7ull<<56)|(horizontal<<4);
    code[80]=7ull<<56;
    ydc7_queue(&dev,&q,page,2);
    ydc_range("BO",&dev,&bo,0x1000,sizeof(mem),0,true);
    ydc_mapping(&dev,&bo,0x1000,sizeof(mem),mem);
    mem[0]=(1ull<<56)|0x1040;
    mem[1]=32;
    mem[8]=9|(32ull<<32);
    mem[9]=0x1200;
    ydc_draw17(&cmd,0,1,0xdead,64,3,4);
    uint64_t start=ydc_start();
    ydc_draw17(&cmd,0x1001,1,0x1100,64,32,8);
    ydc_draw17(&other,0,1,0xbeef,64,32,8);
    ydc_draw17(&cmd,0x1001,1,0x1100,64,32,8);
    ydc_fb17(&cmd,1,0x1300,256,1280,720,256,1024,1,2,1,horizontal);
    ydc_draw17(&cmd,0,2,0x1100,64,32,8);
    ydc_fb17(&cmd,2,0x1700,512,512,512,64,512,4,1,2,0);
    ydc_root13(&q,1,0x80000,code,198,198,&dev,&cmd,start);
    ydc_event("submit",&q,0x80000,198*8,1,0);
    ydc_event("emit",&q,0x80000,198*8,1,1);
    ydc_fault("group",&dev,0,0x72,0);
}
""", text=True, check=True)
            for wait, request in ((0, 1), (1, 0), (1, 1)):
                prefix = f"{wait}{request}"
                env = dict(os.environ, YURN_VK_ERROR_PREFIX=str(root/prefix), YDC_VK_ERRORS="1",
                           YDC_VK_DEEP="1", YDC_MODE="HEAP_ISOLATE", PANVK_YDC_LITE="1",
                           PANVK_YDC_PHASES="1", PANVK_YDC_FS_WAIT=str(wait),
                           PANVK_YDC_FS_HORIZONTAL=str(request))
                subprocess.run([exe], env=env, check=True)
                text = "\n".join(analyze(next(root.glob(prefix+"-*.v7"))))
                order = "horizontal" if wait and request else "Z"
                self.assertIn(f"RUN_FRAGMENT orders={order},Z", text)
                self.assertIn("pass=1 fb=1280x720 tile_px=256 tile_rt_B=1024", text)
                self.assertIn(f"layers=1 plan={order} fbd=0x1300 bytes=256 range=live", text)
                self.assertIn("layers=2 plan=Z fbd=0x1700 bytes=512 range=overrun", text)
                self.assertIn("pass=1 shader=0x1100 bytes=64 regs=32 tls=8 draws=2", text)
                self.assertIn("pass=2 shader=0x1100 bytes=64 regs=32 tls=8 draws=1", text)
                self.assertEqual(text.count("shader="), 2)
                self.assertIn("buffer[0] va=0x1200", text)
