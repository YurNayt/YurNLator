import os
from pathlib import Path
import subprocess
import tempfile
import unittest

from tools.panvk.report20 import analyze, tiler

SRC = Path(__file__).resolve().parents[1] / "tools/panvk"


class Dev20(unittest.TestCase):
    def test_partial_or_stale(self):
        for words in ([], [0]*22, [0x100000001, 1, 2]+[0]*19):
            self.assertIn("partial", next(tiler(words, 1, 1, 2, bytes(64), None, None)))

    def test_capture(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            exe = root / "probe"
            subprocess.run(["cc", "-pthread", "-Wall", "-Wextra", "-Werror", "-I", SRC,
                            SRC/"ydc_trace.c", "-x", "c", "-", "-o", exe], input=r"""
#include "ydc_trace.h"
#include <assert.h>
#include <string.h>
int main(int argc, char **argv) {
    (void)argv;
    int dev=1, q=2, bo=3, cmd=4;
    uint64_t page[512]={0}, code[280]={0}, mem[512]={0};
    assert(ydc_option(Y18_BASE) && ydc_option(Y15_WAIT));
    assert(ydc_option(Y20_TILER)==(argc>1));
    assert(ydc_option(Y20_ZS)==(argc==3));
    ydc7_queue(&dev,&q,page,2);
    ydc_range("BO",&dev,&bo,0x1000,sizeof(mem),0,true);
    ydc_mapping(&dev,&bo,0x1000,sizeof(mem),mem);
    uint64_t start=ydc_start();
    mem[0]=argc==3 ? 8 : 24;
    mem[3]=0x1200;
    mem[4]=973|(549<<16);
    mem[7]=0x1100;
    mem[0x280/8+12]=0x1404;
    mem[0x280/8+13]=0x1600;
    mem[0x400/8]=(1ull<<56)|0x1500;
    mem[0x408/8]=64;
    mem[0x520/8]=2;
    mem[0x530/8]=0x1700;
    mem[0x608/8]=0x1800;
    mem[0x700/8]=(64ull<<32)|0x1a;
    mem[0x708/8]=0x1900;
    ydc_snapshot("framebuffer",&cmd,0x1000,mem,256,0);
    ydc_fb17(&cmd,1,0x1000,256,974,550,4096,16384,1,1,1,0);
    ydc_root13(&q,1,0x80000,code,280,280,&dev,&cmd,start);
    mem[0x280/8+5]=0x1a00;
    ydc_event("submit",&q,0x80000,280*8,1,0);
    ydc_event("heap_renew",&q,0x2000,4096,0,3);
    ydc_event("heap_use",&q,0x3000,32,3,1);
    ydc_event("emit",&q,0x80000,280*8,1,1);
    ydc18_publish(&q,1);
    uint64_t *td=page+Y20_BASE/8;
    td[0]=td[21]=0x100000001ull;
    td[1]=0x1100;
    td[2]=0x1000;
    td[3]=0x2040;
    td[4]=(mem[4]<<32)|(12<<20)|3;
    td[6]=td[19]=0x3000;
    memcpy(td+11,mem,64);
    ydc_fault("group",&dev,0,0x086002c1,0);
}
""", text=True, check=True)
            for i in range(3):
                env = {k: v for k, v in os.environ.items() if not k.startswith(("YDC_", "PANVK_"))}
                env.update(YURN_VK_ERROR_PREFIX=str(root/str(i)), YDC_VK_ERRORS="1", YDC_VK_DEEP="1",
                           YDC_MODE="BASELINE", PANVK_YDC_FBD19="1", PANVK_YDC_WAIT19="1",
                           PANVK_YDC_TILER20=str(int(i>0)), PANVK_YDC_ZS20=str(int(i!=1)))
                subprocess.run([exe] + ["x"]*i, env=env, check=True)
                text = "\n".join(analyze(next(root.glob(str(i)+"-*.v7"))))
                if not i:
                    self.assertIn("TILER20 off", text)
                    continue
                for expected in (f"TILER20 on ZS20={i-1}", "FBD CPU→CS=same", "TD20 size=974x550",
                                 "polygon_list=inside", "ZS DCD=0x1280 root→submit=0x28",
                                 "ZS binary=0x1800 live", "ZS image=0x1900 bytes=64 live",
                                 "pre_frame_1=3" if i==1 else "pre_frame_1=1"):
                    self.assertIn(expected,text)
