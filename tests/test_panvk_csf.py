import os
from pathlib import Path
import subprocess
import tempfile
import unittest

from tools.shaders.analyze_vk import analyze_csf


class CsfReport(unittest.TestCase):
    def test_ring_windows_and_frozen_stream(self):
        src = Path(__file__).resolve().parents[1] / "tools/panvk"
        with tempfile.TemporaryDirectory() as tmp:
            program = Path(tmp) / "csf"
            subprocess.run(["cc", "-Wall", "-Wextra", "-Werror", "-pthread", "-I", src,
                            src / "ydc_trace.c", "-x", "c", "-", "-o", program],
                           input="""
#include "ydc_trace.h"
#include <stddef.h>

static const char *name(unsigned op) {
    return op == 1 ? "RUN_FRAGMENT" : "NOP";
}
int main(void) {
    static uint64_t ring[8192];
    int q = 0;
    uint64_t stream[] = {1ull << 56, 0};
    ydc_root(&q, 1, 0x3000, stream, 2, 2);
    ydc_event("emit", &q, 0x3000, 16, 1, 4409);
    stream[0] = 0;
    ydc_root(&q, 1, 0x3000, stream, 2, 2);
    ydc_event("emit", &q, 0x3000, 16, 1, 4410);
    ydc_fault("group", &q, 0, 0xc1, 0x44830a60c0);
#define DUMP(i, ptr, lo, hi) ydc_csf_dump(&q, i, 4411, 4408, 0x5fff950000, ptr, \\
                                           sizeof(ring), lo, hi, 32, name)
    DUMP(1, ring, 1556072, 1556928);
    DUMP(1, NULL, 0, 8);
    DUMP(0, ring, 65528, 65544);
    DUMP(2, ring, 8, 8);
    DUMP(3, NULL, 0, 8);
    DUMP(4, ring, 8, 0);
    DUMP(5, ring, 0, 65544);
    DUMP(6, ring, 1, 9);
    DUMP(7, (void *)UINTPTR_MAX, 0, 8);
    DUMP(8, ring, UINT64_MAX - 15, UINT64_MAX - 7);
    DUMP(9, ring, 65536, 131072);
}
""", text=True, check=True)
            prefix = tmp + "/vk-errors-123"
            for mode in ("0", "1"):
                env = dict(os.environ, YDC_VK_ERRORS="1", YDC_VK_DEEP=mode, YURN_VK_ERROR_PREFIX=prefix)
                with subprocess.Popen([program], env=env) as proc:
                    self.assertEqual(proc.wait(), 0)
                stem = f"{prefix}-{proc.pid}.log.panvk.cs"
                if mode == "0":
                    self.assertFalse(list(Path(tmp).glob("*.cs*")))

            def read(i):
                return analyze_csf(Path(stem + str(i)).read_text(), proc.pid, i)

            actual = read(1)
            self.assertEqual(actual["first_gpu"], "0x5fff95be68")
            self.assertEqual(actual["ring_words"], 107)
            self.assertEqual(actual["fragment_stage"], "after_run")
            self.assertEqual(actual["root"]["job"], "4409")
            self.assertEqual(actual["fragment_indices"], [0])
            self.assertEqual(read(0)["last_gpu"], "0x5fff950000")
            self.assertEqual(read(0)["ring_words"], 2)
            self.assertEqual(read(2)["ring_words"], 0)
            for i in range(3, 8):
                self.assertFalse(read(i)["ring_available"])
            self.assertEqual(read(8)["ring_words"], 1)
            self.assertEqual(read(9)["ring_words"], 8192)
            text = Path(stem + "1").read_text()
            self.assertIn("error", analyze_csf(text, proc.pid + 1, 1))
            self.assertIn("error", analyze_csf(text[:-10], proc.pid, 1))
