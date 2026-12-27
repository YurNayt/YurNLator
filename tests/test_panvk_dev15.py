import os
from pathlib import Path
import subprocess
import tempfile
import unittest

from tools.panvk.report14 import analyze, passes15

SRC = Path(__file__).resolve().parents[1] / "tools/panvk"


class DevFifteen(unittest.TestCase):
    def test_markers_are_job_and_pass_specific(self):
        rows = [f"MARK queue=0x1 slot=1 point={p} pass=1 job=5" for p in (1, 8, 2)]
        rows += ["MARK queue=0x1 slot=1 point=9 pass=1 job=4",
                 "MARK queue=0x2 slot=1 point=9 pass=1 job=5",
                 "MARK queue=0x1 slot=2 point=9 pass=1 job=5"]
        self.assertEqual(list(passes15(rows, 1, 5)), ["FS=5 pass=1 visible=tiling,before_run,issued"])

    def test_extended_capture_and_clean(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            exe = root / "probe"
            subprocess.run(["cc", "-pthread", "-Wall", "-Wextra", "-Werror", "-I", SRC,
                            SRC/"ydc_trace.c", "-x", "c", "-", "-o", exe], input=r"""
#include "ydc_trace.h"
#include <assert.h>
#include <errno.h>
#include <stdlib.h>
static int calls;
static bool clean(const void *bo, uint64_t off, uint64_t bytes) {
    assert(bo && bytes == 32 && off < 256);
    calls++;
    errno = EIO;
    return off == 0;
}
int main(int argc, char **argv) {
    (void)argc;
    int q=1, dev=2, cmd=3, bo=4, maps[4]={0};
    uint64_t page[512]={0}, code[222]={0}, mem[16500]={0}, data[4][32]={{0}};
    unsigned count=atoi(argv[1]);
    ydc7_queue(&dev,&q,page,2);
    ydc_mapping(&dev,&bo,0x1000,sizeof(mem),mem);
    for (unsigned i=0; i<4; i++)
        ydc_mapping15(&dev,&maps[i],0x50000+i*4096,sizeof(data[i]),data[i],i+1,clean);
    mem[0]=(1ull<<56)|0x1040;
    mem[1]=count*32;
    for (unsigned i=0; i<count; i++) {
        mem[8+4*i]=9|(32ull<<32);
        mem[9+4*i]=0x50000+(i%4)*4096+((i/4)%2)*32;
    }
    uint64_t start=ydc_start();
    ydc_event("fs",&cmd,0x1001,0,0,0);
    if (ydc_option(Y16_DRAIN))
        ydc_event("fs_drain16",&cmd,0,0,1,0);
    errno=EINVAL;
    ydc_root13(&q,1,0x80000,code,222,222,&dev,&cmd,start);
    assert(calls == (ydc_option(Y15_CPU) ? 3 : 0));
    assert(errno==EINVAL);
    ydc_event("submit",&q,0x80000,222*8,1,0);
    ydc_event("emit",&q,0x80000,222*8,1,1);
    page[Y7_BASE/8+Y7_POINTS+Y7_A]=(1ull<<32)|1;
    page[Y7_BASE/8+Y7_POINTS+Y7_B]=(1ull<<32)|1;
    ydc_fault("group",&dev,0,0x72,0);
}
""", text=True, check=True)
            for count, enabled in ((200, "0"), (200, "1"), (520, "1"), (400, "1"), (4096, "0"), (4097, "0")):
                prefix = str(count) + enabled
                env = dict(os.environ, YURN_VK_ERROR_PREFIX=str(root/prefix), YDC_VK_ERRORS="1",
                           YDC_VK_DEEP="1", YDC_MODE="HEAP_ISOLATE", PANVK_YDC_LITE="1",
                           PANVK_YDC_PHASES="1", PANVK_YDC_FS_SYNC="1", PANVK_YDC_FS_WAIT="1",
                           PANVK_YDC_CPU_SYNC=enabled, PANVK_YDC_FS_DRAIN=str(int(count >= 400)))
                subprocess.run([exe, str(count)], env=env, check=True)
                text = "\n".join(analyze(next(root.glob(prefix+"-*.v7"))))
                self.assertIn("FS=1 pass=1 visible=before_run,iterators_done", text)
                self.assertIn(f"fs_wait=1 cpu_sync={enabled}", text)
                self.assertIn(f"clipped={int(count > 4096)}", text)
                self.assertIn(f"records={3 + 3*min(4096, count)} ", text)
                drain = int(count >= 400)
                self.assertIn(f"fs_drain={drain} recorded_drains={drain}", text)
                self.assertIn("cpu=uncached/none", text)
                self.assertIn("cpu=coherent/none", text)
                if enabled == "1":
                    for mode in ("cached/ok", "cached/error", "dma/ok", "dma/repeat"):
                        self.assertIn(f"cpu={mode}", text)
                else:
                    self.assertIn("cpu=cached/none", text)
