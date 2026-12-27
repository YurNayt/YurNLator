import os
from pathlib import Path
import subprocess
import tempfile
import unittest

from tools.panvk.report14 import analyze

SRC = Path(__file__).resolve().parents[1] / "tools/panvk"


class DevFourteen(unittest.TestCase):
    def test_compare_submissions(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            exe = root / "probe"
            subprocess.run(["cc", "-pthread", "-Wall", "-Wextra", "-Werror", "-I", SRC,
                            SRC/"ydc_trace.c", "-x", "c", "-", "-o", exe], input=r"""
#include "ydc_trace.h"
#include <assert.h>
#include <errno.h>
int main(void) {
    int q=1, d=2, cmd=3, bo=4;
    uint64_t page[512]={0}, code[200]={0}, mem[256]={0};
    unsigned n = ydc_option(Y14_SYNC) ? 200 : 198;
    ydc7_queue(&d,&q,page,2);
    ydc_range("BO",&d,&bo,0x1000,sizeof(mem),0,true);
    ydc_mapping(&d,&bo,0x1000,sizeof(mem),mem);
    mem[0]=(1ull<<56)|0x1040;
    mem[1]=128;
    mem[8]=2|(2047ull<<32)|(2047ull<<48);
    mem[10]=0x1100;
    mem[12]=9|(64ull<<32);
    mem[13]=0x1200;
    mem[16]=9|(80ull<<32);
    mem[17]=0x1300;
    mem[20]=2;
    mem[22]=0x17f0;
    mem[32]=0x1a|(512ull<<32);
    mem[33]=0x1400;
    for (unsigned j=1; j<=2; j++) {
        uint64_t start=ydc_start();
        ydc_event("fs",&cmd,0x1001,0,0,0);
        if (ydc_option(Y14_SYNC)) ydc_event("fs_flush14",&cmd,0,0,1,0);
        ydc_root13(&q,1,0x3000,code,n,200,&d,&cmd,start);
        if (j==2) mem[64]=123;
        errno=EINVAL;
        ydc_cache14(&d,&bo,512,64,Y14_USER);
        ydc_cache14(&d,&bo,768,80,Y14_IOCTL_ERROR);
        ydc_cache14(&d,&bo,768,16,Y14_IOCTL);
        assert(errno==EINVAL);
        ydc_event("submit",&q,0x3000,8*n,1,j-1);
        ydc_event("emit",&q,0x3000,8*n,1,j);
    }
    page[8]=1;
    ydc_fault("group",&d,0,0xc0,0);
}
""", text=True, check=True)
            for enabled in ("0", "1"):
                env = dict(os.environ, YURN_VK_ERROR_PREFIX=str(root/enabled), YDC_VK_ERRORS="1",
                           YDC_VK_DEEP="1", YDC_MODE="HEAP_ISOLATE", PANVK_YDC_LITE="1",
                           PANVK_YDC_PHASES="1", PANVK_YDC_FS_SYNC=enabled)
                subprocess.run([exe], env=env, check=True)
                text = "\n".join(analyze(next(root.glob(enabled+"-*.v7"))))
                self.assertIn(f"extra_flush={enabled} recorded_flushes={int(enabled)*2}", text)
                self.assertIn("FS=2 previous_FS=1 clipped=0", text)
                self.assertIn("2048x2048 plane=1 data=0x1400 bytes=512 live", text)
                self.assertIn("unreadable", text)
                self.assertIn("previous=changed before_submit=changed clean=user", text)
                self.assertIn("previous=same before_submit=same clean=ioctl_error", text)
