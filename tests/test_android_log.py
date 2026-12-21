from datetime import datetime
import os
from pathlib import Path
import tempfile
import unittest

from ydc.catalog import DEFAULT_RULES
from ydc.core import analyze_session, summary_lines


def event(seconds, tag="MESA"):
    return (f"12-21 17:18:{seconds:02d}.989 17736 18137 E {tag} : kbase: "
            "CSF group 0 fatal error: status 0x067002c1 (exception 0xc1)\n")


class AndroidLogTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.log = self.root / "game_2026-12-21_17-18-10.txt"
        self.part = self.root / "logcat-example.game.txt.2"
        self.part.write_text(event(9) + event(13) + event(14, "System.out") + event(27))
        self.launch()

    def launch(self, package=""):
        self.log.write_text("[YurNLator] package=" + package + "\n" if package else "Wine\n")
        end = datetime(2026, 12, 21, 17, 18, 19).timestamp()
        os.utime(self.log, (end, end))

    def test_rotation_and_package(self):
        (self.root / "logcat-other.app.txt").write_text(event(12))
        self.assertFalse(analyze_session(self.log, DEFAULT_RULES)["gpu_events"])
        self.launch("example.game")
        report = analyze_session(self.log, DEFAULT_RULES)
        self.assertEqual([item["reference"] for item in report["gpu_events"]], [self.part.name + ":2"])
        self.assertIn("совпадение по времени", "\n".join(summary_lines(report)))
        self.assertEqual(report["panvk"]["faults"][0]["code"], "0xc1")

    def test_prefer_dedicated_log(self):
        self.log.with_suffix(".panvk-system.log").write_text(event(13))
        report = analyze_session(self.log, DEFAULT_RULES)
        self.assertEqual(len(report["gpu_events"]), 1)
        self.assertNotIn("logcat_window", report["input"])

    def test_bound_by_next_launch(self):
        self.assertTrue(analyze_session(self.log, DEFAULT_RULES)["gpu_events"])
        (self.root / "other_2026-12-21_17-18-13.txt").write_text("Wine")
        self.assertFalse(analyze_session(self.log, DEFAULT_RULES)["gpu_events"])

    def test_supplement_truncated_dedicated_log(self):
        self.log.with_suffix(".panvk-system.log").write_text(event(11) + "12-21 17:18:12.123 1 1 I MESA : partial")
        self.part.write_text(event(11) + event(13))
        report = analyze_session(self.log, DEFAULT_RULES)
        self.assertEqual(len(report["gpu_events"]), 2)
        self.assertEqual(report["panvk"]["faults"][1]["reference"], self.part.name + ":2")
        self.assertIn("logcat_window", report["input"])
