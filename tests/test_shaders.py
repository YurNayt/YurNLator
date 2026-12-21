from pathlib import Path
import tempfile
import unittest

from ydc.catalog import DEFAULT_RULES
from ydc.cli import pick_file
from ydc.core import analyze_session, compare_reports, summary_lines


def row(kind, job="1", result=0, count=1, ms=0, pid=80):
    return f"[YurnShader] pid={pid} event={kind} id={job} count={count} result={result} ms={ms}\n"


class ShaderTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.log = self.root / "wine.log"
        self.log.write_text('1.0:0020:0024:trace:loaddll:Loaded L"D:\\game.exe"\n')
        self.side = self.root / "wine.shaders.log"

    def test_device_and_cache(self):
        before = analyze_session(self.log, DEFAULT_RULES)
        self.side.write_text(row("instance")+row("device")+row("cache")+row("graphics", count=4)+row("end", count=4, ms=160))
        after = analyze_session(self.log, DEFAULT_RULES)
        self.assertEqual(pick_file(self.root, "", True), self.log)
        self.assertEqual(after["shaders"]["completed"], 4)
        self.assertEqual(after["shaders"]["cached"], 1)
        self.assertEqual(after["shaders"]["longest_ms"], 160)
        self.assertEqual(compare_reports(before, after)["shaders_b"]["devices"], 1)
        self.assertFalse(after["gpu_events"])
        self.assertEqual(before["summary"]["reached_stage"], after["summary"]["reached_stage"])

    def test_loss_and_abort(self):
        self.side.write_text(row("compute")+row("compute", pid=81)+row("end", result=-4))
        report = analyze_session(self.root, DEFAULT_RULES)
        self.assertEqual(report["gpu_events"][0]["reference"], "wine.shaders.log:3")
        self.assertEqual(report["shaders"]["outstanding"][0]["pid"], "81")
        self.assertIn("VK_ERROR_DEVICE_LOST", "\n".join(summary_lines(report)))

    def test_replay_timeout(self):
        self.side.write_text("corrupt\n" + row("prepare", "abcd1234", pid=0)+row("timeout", result=-1, pid=0))
        report = analyze_session(self.log, DEFAULT_RULES)
        self.assertTrue(report["shaders"]["timeout"])
        self.assertIn("abcd1234", "\n".join(summary_lines(report)))
        self.assertIsNone(report["summary"]["likely_cause"])

    def test_truncation_not_failure(self):
        self.side.write_text(row("graphics") + "[YurnShader] pid=80 event=end")
        (self.root / "other.shaders.log").write_text(row("end", result=-4))
        report = analyze_session(self.root, DEFAULT_RULES)
        self.assertEqual(report["shaders"]["errors"], 0)
        self.assertEqual(len(report["shaders"]["outstanding"]), 1)
        self.assertFalse(report["gpu_events"])
