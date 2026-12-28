"""Exercise the production memory gate with deterministic proc samples."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

SRC = Path(__file__).resolve().parents[1] / "tools/panvk"


class Memory21(unittest.TestCase):
    def test_gate(self):
        code = r'''
#include "ydc_trace.c"
#include <assert.h>
#define M (1ull << 20)
int main(void) {
   if (!strcmp(getenv("YDC_MODE"), "BASELINE")) {
      assert(!ydc_memory21_enabled() && !ydc_wls_enabled());
      return 0;
   }
   assert(ydc_memory21_enabled());
   assert(read_kib21("/dev/null", "VmSwap:") == UINT64_MAX);
   avail21 = 769 * 1024;
   assert(!strcmp(reason21(0, M), "available"));
   assert(!reason21(0, M-1024));
   avail21 = 4096 * 1024;
   swap21 = 2560 * 1024;
   assert(!strcmp(reason21(0, 0), "swap"));
   swap21 = UINT64_MAX;
   assert(!strcmp(reason21(0, 0), "telemetry"));
   swap21 = 0;
   uint64_t live = 760*M;
   sampled21 = ydc_ns(CLOCK_MONOTONIC);
   assert(ydc21_reserve(&live, 8*M));
   ydc21_finish(8*M);
   assert(pending21 == 0);
   assert(ydc21_reserve(&live, 6*M));
   assert(!ydc21_reserve(&live, 3*M));
   ydc21_finish(6*M);
   live = 0;
   assert(!ydc21_reserve(&live, 0));
}
'''
        with tempfile.TemporaryDirectory() as d:
            exe = Path(d) / "probe"
            subprocess.run(["cc", "-Wall", "-Wextra", "-Werror", "-pthread", "-I", SRC,
                            "-x", "c", "-", "-o", exe], input=code, text=True, check=True)
            env = dict(os.environ, YDC_VK_ERRORS="1", YDC_VK_DEEP="1", YDC_MODE="HEAP_ISOLATE",
                       YURN_VK_ERROR_PREFIX=str(Path(d)/"vk"), PANVK_YDC_MEMORY21="1")
            subprocess.run([exe], env=env, check=True)
            data = next(Path(d).glob("*.v7")).read_text()
            self.assertIn("CONFIG21 PANVK_YDC_MEMORY21=1", data)
            self.assertEqual(data.count("MEM21 reason="), 1)
            self.assertIn("MEM21 reason=cmd_tls", data)
            subprocess.run([exe], env=dict(env, YDC_MODE="BASELINE"), check=True)
