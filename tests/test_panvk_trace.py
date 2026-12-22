import os
from pathlib import Path
import subprocess
import tempfile
import unittest

from tools.panvk.unpack import extract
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
    for (int i = 0; i < 16388; i++)
        ydc_event("vb", &a, 0x10000, 256, i, 0);
    uint64_t table[] = {0x100000000010000ull, 96, 0, 0, 0, 0, 0, 0};
    uint32_t slots[24] = {9, 64, 0x3f800000, 0, 0, 0, 0, 0,
                          2, 0, 0, 0, 0x10080, 0, 0, 0,
                          1, 0, 0x3f800000, 0, 0, 0, 0, 0};
    ydc_descriptors(&a, 0x10000, slots, 3, 5, 0, 6);
    ydc_table(&a, 0x11000, table, 4);
    ydc_binary(&b, 0x10200, "abc", 3, 0);
    ydc_event("vs_code", &a, 0x10200, 3, 8, 4);
    ydc_event("vs", &a, 0x11004, 0, 0x10000, (uintptr_t)&b);
    ydc_event("stream", &a, 0x33000, 64, 1, 0);
    ydc_event("emit", &b, 0x33000, 64, 1, 42);
    ydc_event("done", &b, 0x50000, 8, 1, 41);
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
            raw = Path(str(path) + ".raw")
            dest = Path(d) / "dump"
            summary = extract(raw, dest)
            self.assertTrue(summary["complete"])
            self.assertEqual(summary["bad_code"], [])
            self.assertEqual(summary["counts"], {"table": 4, "desc": 3, "shader": 1})
            self.assertEqual(next(dest.glob("shader-*.bin")).read_bytes(), b"abc")
            raw.write_bytes(raw.read_bytes()[:-1])
            self.assertFalse(extract(raw, Path(d) / "partial")["complete"])
            data = path.read_text()
            report = analyze_driver(data, proc.pid)
            self.assertEqual(report["event_counts"]["vb"], 16379)
            self.assertEqual(report["candidate_field_count"], 2)
            self.assertEqual(report["latest_jobs"][0]["observed_complete_through"], 41)
            vs, stage = report["recent"][-5:-3]
            command = dict(begin_ns=vs["mono_ns"], end_ns=stage["mono_ns"], tid=vs["tid"])
            linked = analyze_driver(data, proc.pid, [command])["linked_commands"][0]
            self.assertEqual(linked["stages"][0]["binary_id"], "0xe71fa2190541574b")
            self.assertEqual(linked["streams"], ["0x33000"])
            group = linked["vs_resources"][0]
            self.assertEqual(group["observed"], 3)
            self.assertEqual(group["suspect_count"], 2)
            self.assertTrue(group["suspects"][0]["float_one_bits"])
            self.assertEqual(group["suspects"][1]["mapping"], "active")
            command["tid"] = "0"
            self.assertEqual(analyze_driver(data, proc.pid, [command])["linked_commands"], [])
            self.assertEqual(report["header"]["group"], "0")
            self.assertEqual([(h["state"], h["type"], h["offset"]) for h in report["candidate_ranges"]],
                             [("ACTIVE", "shader", 128), ("RETIRED", "buffer", 128)])
            self.assertFalse(analyze_driver(data.replace("0x10080", "0x10100"), proc.pid)["candidate_ranges"])
            self.assertIn("error", analyze_driver(data, proc.pid + 1))
            self.assertIn("error", analyze_driver(data[:-20], proc.pid))
