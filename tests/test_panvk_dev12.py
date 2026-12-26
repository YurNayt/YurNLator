import os
from pathlib import Path
import subprocess
import tempfile
import unittest

from tools.panvk.report12 import analyze, phase

SRC = Path(__file__).resolve().parents[1] / "tools/panvk"


class DevTwelve(unittest.TestCase):
    def test_phases(self):
        for i, stage in enumerate(("unknown", "pre", "returned", "retired")):
            row = dict(done=6, pre=6, returned=6, retired=6)
            for key in ("pre", "returned", "retired")[:i]:
                row[key] = 7
            self.assertEqual(phase(row), f"FS=7 last_visible={stage}")

    def test_combined_capture(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            exe = root / "probe"
            subprocess.run(["cc", "-pthread", "-Wall", "-Wextra", "-Werror", "-I", SRC,
                            SRC/"ydc_trace.c", "-x", "c", "-", "-o", exe], input=r"""
#include "ydc_trace.h"
#include <assert.h>
#include <sys/mman.h>
int main(void) {
    uint64_t page[512]={0};
    int q=1, d=2, bo=3;
    ydc7_queue(&d,&q,page,2);
    ydc_event("emit",&q,0,0,1,7);
    page[8]=6;
    page[11]=(1ull<<44)|7;
    page[12]=(2ull<<44)|7;
    page[13]=(3ull<<44)|6;
    ydc_range("BO",&d,&bo,4096,8192,0,false);
    page[8]=7;
    ydc_range("BO",&d,&bo,4096,4096,0,true);
    struct ydc7_hold *h = ydc7_create(&d);
    assert(!!h == ydc_option(Y12_DEFER));
    if (h) {
        size_t n = 1024*1024;
        void *p=mmap(NULL,n,PROT_READ|PROT_WRITE,MAP_PRIVATE|MAP_ANONYMOUS,-1,0);
        assert(p!=MAP_FAILED && ydc7_defer(h,p,n));
        assert(!ydc7_defer(h,&q,sizeof(q)));
        assert(!mprotect(p,n,PROT_READ));
        ydc7_destroy(h);
        assert(mprotect(p,n,PROT_READ)==-1);
    }
    page[8]=6;
    ydc_fault("group",&d,0,0xc1,0);
}
""", text=True, check=True)
            for phases, defer in ("00", "01", "10", "11"):
                prefix = phases + defer
                env = dict(os.environ, YURN_VK_ERROR_PREFIX=str(root/prefix), YDC_VK_ERRORS="1",
                           YDC_VK_DEEP="1", YDC_MODE="HEAP_ISOLATE", PANVK_YDC_LITE="1",
                           PANVK_YDC_PHASES=phases, PANVK_YDC_DEFER=defer, YDC_BO_MIB="1")
                subprocess.run([exe], env=env, check=True)
                text = "\n".join(analyze(next(root.glob(prefix+"-*.v7"))))
                self.assertIn("same_base=1 smaller=1", text)
                self.assertIn("sent=0,7,0 done=0,6,0", text)
                self.assertEqual("FS=7 last_visible=returned" in text, phases == "1")
                for tag in ("hold", "limit", "unmap"):
                    self.assertEqual(f"'{tag}': 1" in text, defer == "1")
