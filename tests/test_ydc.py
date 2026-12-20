import json
from pathlib import Path
import tempfile
import unittest

from ydc.core import analyze_session, compare_reports, load_rules, parse_file, parse_session, render_markdown

ROOT = Path(__file__).resolve().parents[1]
FIXTURE = ROOT / "tests" / "fixtures"
RULES = ROOT / "rules"

class ParserTests(unittest.TestCase):
    def test_normalizes_wine_and_logcat_and_keeps_source_lines(self):
        records, _ = parse_session(FIXTURE)
        wine = next(r for r in records if r.source == "wine" and r.channel == "module")
        android = next(r for r in records if r.source == "logcat")
        self.assertEqual(wine.reference, "wine.log:2")
        self.assertEqual(wine.level, "err")
        self.assertEqual(wine.tid, "0024")
        self.assertEqual(android.pid, "1234")
        self.assertEqual(android.level, "err")

    def test_streams_invalid_utf8_and_truncated_final_line(self):
        with tempfile.TemporaryDirectory() as td:
            path = Path(td) / "box64.log"
            path.write_bytes(b"not utf8: \xff\ntruncated")
            lines = list(parse_file(path, "box64"))
        self.assertEqual(len(lines), 2)
        self.assertIn("\ufffd", lines[0].message)
        self.assertEqual(lines[1].line, 2)

class AnalysisTests(unittest.TestCase):
    def test_rules_stages_unknowns_and_report(self):
        report = analyze_session(FIXTURE, RULES)
        ids = {p["rule_id"] for p in report["problems"]}
        self.assertIn("missing-dll", ids)
        self.assertIn("seh-exception", ids)
        self.assertIn("box64-sigsegv", ids)
        self.assertEqual(report["stages"][3]["status"], "неизвестно")
        self.assertEqual(report["stages"][4]["status"], "не пройдена")
        self.assertEqual(report["summary"]["finished_as"], "process crashed")
        self.assertTrue(render_markdown(report).startswith("# YDC diagnostic report"))

    def test_unknown_errors_are_grouped_with_counts(self):
        with tempfile.TemporaryDirectory() as td:
            session = Path(td)
            (session / "wine.log").write_text(
                "0010:err:unknown:Failure at 0x1234\n0011:err:unknown:Failure at 0x5678\n",
                encoding="utf-8",
            )
            report = analyze_session(session, RULES)
        self.assertEqual(len(report["unknown_errors"]), 1)
        self.assertEqual(report["unknown_errors"][0]["count"], 2)
        self.assertEqual(report["unknown_errors"][0]["references"], ["wine.log:1", "wine.log:2"])

    def test_compare_stage_and_environment(self):
        a = analyze_session(FIXTURE, RULES)
        with tempfile.TemporaryDirectory() as td:
            target = Path(td)
            for name in ("wine.log", "box64.log", "logcat.log", "env.json", "session.json"):
                (target / name).write_bytes((FIXTURE / name).read_bytes())
            (target / "wine.log").write_text("0024:trace:process:Starting game.exe\n0024:trace:win:Created window hwnd=1\n0024:trace:d3d11:Created D3D device\n0024:trace:dxgi:Presented first frame\n", encoding="utf-8")
            (target / "box64.log").write_text("", encoding="utf-8")
            (target / "logcat.log").write_text("", encoding="utf-8")
            b = analyze_session(target, RULES)
        comparison = compare_reports(a, b)
        self.assertTrue(comparison["progressed"])
        self.assertTrue(comparison["environment_changed"] is False)
        self.assertTrue(comparison["disappeared_signatures"])

    def test_all_rules_have_required_fields(self):
        for rule in load_rules(RULES):
            for key in ("id", "pattern", "cause", "action", "confidence", "stage"):
                self.assertIn(key, rule)

if __name__ == "__main__":
    unittest.main()
