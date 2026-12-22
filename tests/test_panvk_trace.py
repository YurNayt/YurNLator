import os
from pathlib import Path
import subprocess
import tempfile
import unittest

from tools.shaders.analyze_vk import analyze_driver


class DriverTrace(unittest.TestCase):
    def test_trace(self):
        with tempfile.TemporaryDirectory() as d:
            src = Path(__file__).resolve().parents[1] / "tools/panvk"
            program = Path(d) / "trace"
            subprocess.run(["cc", "-Wall", "-Wextra", "-Werror", "-pthread", "-I", src,
                            src / "ydc_trace.c", "-x", "c", "-", "-o", program],
                           input="""
#include "ydc_trace.h"
int main(void) {
    int a = 0, b = 0;
    ydc_range("VK", &a, &b, 0x10000, 256, 9, true);
    ydc_range("VK", &a, &b, 0x10000, 256, 9, false);
    ydc_range("POOL", &a, &b, 0x10000, 256, 2, true);
    ydc_range("POOL", &b, &a, 0x10000, 256, 1, true);
    for (int i = 0; i < 4100; i++)
        ydc_event("vb", &a, 0x10000, 256, i, 0);
    ydc_fault("group", &a, 0, 0xc1, 0x10080);
    ydc_fault("group", &a, 1, 0xc1, 0);
}
""", text=True, check=True)
            env = dict(os.environ, YURN_VK_ERROR_PREFIX=d + "/vk-errors-10", YDC_VK_ERRORS="1")
            for enabled in ("0", "1"):
                with subprocess.Popen([program], env=dict(env, YDC_VK_DEEP=enabled)) as proc:
                    self.assertEqual(proc.wait(), 0)
                path = Path(d) / f"vk-errors-10-{proc.pid}.log.panvk"
                self.assertEqual(path.exists(), enabled == "1")
            data = path.read_text()
            report = analyze_driver(data, proc.pid)
            self.assertEqual(report["event_counts"], {"vb": 4096})
            self.assertEqual(report["header"]["group"], "0")
            self.assertEqual([(h["state"], h["type"], h["offset"]) for h in report["candidate_ranges"]],
                             [("ACTIVE", "shader", 128), ("RETIRED", "buffer", 128)])
            self.assertFalse(analyze_driver(data.replace("0x10080", "0x10100"), proc.pid)["candidate_ranges"])
            self.assertIn("error", analyze_driver(data, proc.pid + 1))
            self.assertIn("error", analyze_driver(data[:-20], proc.pid))
