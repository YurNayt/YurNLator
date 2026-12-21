import tempfile
import unittest
from pathlib import Path

from ydc.cli import pick_file
from ydc.core import analyze_file, analyze_session, compare_reports, summary_lines
from ydc.ladder import infer

RULES = Path(__file__).resolve().parents[1] / "rules"
FAULT = "CSF group 1 fatal error: status 0x20c00488 (exception 0x88)"
HEADER = "[YurNLator] PanVK memory: enabled interval_ms=1000 events=true"


def memory(t, size, free=500, suffix=""):
    return (f"panvk-mem{suffix} t={t}.0s devmem={size}.0 priv=12.1 dev_pool=2.3 shader=1.0 "
            "cmd_cs=1.5/8 cmd_desc=2.5/9 cmd_tls=1.1 dev_tls=2.2 desc_pool=3.0/5 "
            "bc_raw=6.6/10 utrace=0.0 other_pool=0.0 misc=0.0 prerast=0.0 "
            "| peaks cmd=10.1 desc_pool=99.0 bc_raw=70.0 dev_tls=3.3 | heap live=9 "
            f"| rss=500.0 anon=400.0 file=100.0 swap=0.0 avail={free}.0")


def android(pid, msg):
    return f"12-21 13:00:34.513 {pid} 12345 E MESA    : {msg}"


class PanvkTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)

    def write(self, name, *rows):
        path = self.root / name
        path.write_text("\n".join(rows), encoding="utf-8")
        return path

    def test_companions(self):
        log = self.write("launcher.txt", HEADER)
        self.write("launcher.panvk-12345.log", memory(0, 100), memory(1, 200, 300),
                   memory(2, 150), memory(3, 0, 20, "-final"))
        self.write("launcher.panvk-23456.log", memory(0, 700))
        self.write("launcher2.panvk-12345.log", memory(0, 900))
        self.write("launcher.panvk-system.log.1", android(12345, FAULT))
        self.write("launcher.panvk-system.log", android(12345, "queueBuffer: fence 4 didn't signal in 3000 ms"))
        self.assertEqual(pick_file(self.root, "", True), log)
        report = analyze_file(log, RULES)
        data = report["panvk"]
        self.assertTrue(data["enabled"])
        first, second = data["processes"]
        self.assertTrue(first["csf_fault"])
        self.assertFalse(second["csf_fault"])
        self.assertEqual(first["samples"], 4)
        self.assertEqual(first["peak_mib"]["devmem"], 200)
        self.assertEqual(first["delta_mib"]["devmem"], 50)
        self.assertEqual(first["min_available_mib"], 300)
        self.assertEqual(first["last"]["mib"]["desc_pool"], 3)
        self.assertEqual(first["last"]["mib"]["cmd_cs"], 1.5)
        self.assertNotIn("before", data["faults"][0])
        self.assertTrue(report["gpu_events"])
        self.assertIn("mali-fence-timeout", [p["rule_id"] for p in report["problems"]])
        self.assertEqual(infer(report), [])
        self.assertIn("GPU_SHAREABILITY_FAULT", "\n".join(summary_lines(report)))
        self.assertEqual(compare_reports(report, report)["panvk_b"], data)

    def test_order_within_logcat(self):
        log = self.write("logcat.log", android(12345, memory(0, 100)), android(23456, memory(1, 200)),
                         android(12345, FAULT), android(12345, memory(2, 300)),
                         android(23456, "CSF group 2 fatal error: status 0xc3"),
                         android(34567, "CSF group 3 fatal error: status 0xfe"))
        a, b, c = analyze_file(log, RULES)["panvk"]["faults"]
        self.assertEqual(a["before"]["mib"]["devmem"], 100)
        self.assertIn("TRANSLATION_FAULT_3", b["name"])
        self.assertEqual(c["code"], "0xfe")
        self.assertNotIn("before", c)

    def test_incomplete(self):
        self.write("wine.log", HEADER)
        self.write("panvk.log", "panvk-mem t=0.0s devmem=1.0")
        report = analyze_session(self.root, RULES)
        self.assertEqual(report["panvk"]["partial"], 1)
        self.assertIn("замеров нет", "\n".join(summary_lines(report)))
        self.write("panvk.log", memory(0, 50))
        self.assertIsNone(analyze_session(self.root, RULES)["panvk"]["processes"][0]["pid"])

    def test_format_assertion(self):
        log = self.write("wine.log", "to_ahardware_buffer_format: unsupported format")
        self.assertIsNone(analyze_file(log, RULES)["summary"]["cause_rule"])
        self.write("wine.log", "to_ahardware_buffer_format(VkFormat): assertion 'unsupported format' failed")
        report = analyze_file(log, RULES)
        self.assertEqual(report["summary"]["cause_rule"], "ahb-unsupported-format")
        self.assertFalse(report["stages"][1]["evidence"])
