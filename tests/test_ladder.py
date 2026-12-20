import os
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from ydc import ladder
from ydc.catalog import DEFAULT_RULES
from ydc.core import analyze_session, summary_lines


LOGS = Path(__file__).parent / "fixtures" / "ladder"


class LadderTests(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.db = ladder.Journal(self.root / "experiments.json")

    def test_real_log_extracts(self):
        for name, guesses, mark, end, result in [
            ("dll", ["R4"], 10, "падение", "failure"),
            ("adapter", ["R4"], 65, "обрыв", "unknown"),
            ("mixed", ["R4", "R5", "R6"], 35, "самозавершение", "unknown"),
        ]:
            with self.subTest(name=name):
                row = self.db.add(LOGS / (name + ".txt"))
                self.assertEqual(row["candidates"], guesses)
                self.assertEqual(row["outcome"]["session_mark"], mark)
                self.assertEqual(row["outcome"]["result"], result)
                self.assertIn(end, row["outcome"]["termination"])
                self.assertFalse(row["gpu_risk"])
        self.assertIn("адаптер", self.db.rows[1]["outcome"]["stage"])
        self.assertIsNone(self.db.rows[1]["outcome"]["seconds"])
        self.assertEqual(self.db.rows[2]["outcome"]["seconds"], 26.323)
        self.assertIsNone(self.db.rows[2]["rung"])
        self.assertEqual(len(ladder.groups(self.db.rows)), 3)

    def test_observer_and_annotation(self):
        path = LOGS / "mixed.txt"
        template = analyze_session(path, DEFAULT_RULES)
        for key in ["R0", "R1", "R2", "R3", "R4", "R5"]:
            for _ in range(3):
                self.db.add(game="RDR2", rung=key, result="success", template=template)
        for result in ["failure", "unknown", "failure"]:
            self.db.add(game="RDR2", rung="R6", result=result, template=template)
        self.assertFalse(ladder.stats(self.db.rows)["R6"]["observer"])
        row = self.db.add(path, rung="R6", result="success")
        self.assertTrue(row["unreliable"])
        self.assertIn("R6.seh", "\n".join(ladder.plan(self.db.rows)))
        self.assertNotIn("virtual", ladder.settings("R6.seh"))
        self.assertIn("virtual", ladder.settings("R6.virtual"))
        with patch.dict(os.environ, YDC_HOME=str(self.root)):
            ladder.annotate(path, template)
            self.assertIn("Ненадёжно", summary_lines(template)[0])
        with self.assertRaises(ValueError):
            self.db.add(path)
        self.db.confirm(row["id"], "success", "R5")
        self.assertFalse(self.db.rows[-2]["unreliable"])

    def test_threshold_and_catalog(self):
        for key in ladder.RUNGS:
            self.assertTrue(ladder.instructions(key))
        for key in ("R0", "R1"):
            for i in range(4):
                result = "success" if key == "R0" or i < 2 else "failure"
                self.db.add(game="test", rung=key, result=result, n=4)
        self.assertFalse(ladder.stats(self.db.rows, 4)["R1"]["observer"])
        self.db.confirm(5, "failure", None, 4)
        self.assertTrue(ladder.stats(self.db.rows, 4)["R1"]["observer"])

    def test_gpu_watchdog_and_pause(self):
        (self.root / "wine.log").write_bytes((LOGS / "mixed.txt").read_bytes())
        (self.root / "last-gpu-error.txt").write_text("1797776000123 Native X11 Vulkan: vkQueueSubmit timeout (10 s)\n")
        report = analyze_session(self.root, DEFAULT_RULES)
        self.assertIsNone(report["summary"]["likely_cause"])
        self.assertEqual(report["gpu_events"][0]["reference"], "last-gpu-error.txt:1")
        self.db.add(self.root, rung="R3", report=report)
        self.assertIn("Пауза", ladder.plan(self.db.rows)[0])

    def test_environment_hash(self):
        a = dict(version="v", container_variables={"FEX_SILENTLOG": "0", "mode": "slow"})
        b = dict(version="v", container_variables={"WINEDEBUG": "+seh", "mode": "slow"})
        self.assertEqual(ladder.config_hash(a), ladder.config_hash(b))
        self.assertNotEqual(ladder.config_hash(a, "PanVK"), ladder.config_hash(b, "Turnip"))

    def test_loss_before_and_after_exit(self):
        log = self.root / "wine.log"
        loss = "3540.121:0140:0144:err:vulkan:test VK_ERROR_DEVICE_LOST\n"
        log.write_text(loss + (LOGS / "mixed.txt").read_text() + loss)
        report = analyze_session(log, DEFAULT_RULES)
        self.assertEqual([e["relative_to_exit"] for e in report["gpu_events"]], ["до выхода", "после выхода"])
