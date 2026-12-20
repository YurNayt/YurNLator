import json
from pathlib import Path
import tempfile
import unittest

from ydc.catalog import DEFAULT_RULES
from ydc.core import analyze_records, analyze_session, load_rules, parse_file, render_markdown

ROOT = Path(__file__).parent
RULES = load_rules(DEFAULT_RULES)


class RuleTests(unittest.TestCase):
    def read(self, source, *lines):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / (source + ".log")
            path.write_text("\n".join(lines), encoding="utf-8")
            return list(parse_file(path, source))

    def test_examples_cover_all_rules(self):
        cases = json.loads((ROOT / "fixtures/rule_cases.json").read_text(encoding="utf-8"))
        self.assertEqual(set(cases), {r["id"] for r in RULES})
        for rule in RULES:
            key = rule["id"]
            source, yes, no = cases[key]
            with self.subTest(rule=key):
                self.assertIn(rule["kind"], {"fatal", "observation"})
                if rule.get("stage_failed"):
                    self.assertEqual(rule["kind"], "fatal")
                for line, expected in ((yes, True), (no, False)):
                    result = analyze_records(self.read(source, line), {}, RULES)
                    self.assertEqual(key in [p["rule_id"] for p in result["problems"]], expected, line)

    def test_mixed_formats(self):
        rows = self.read("auto", "wine: Unhandled exception 0xc0000005 in thread 24",
                         "12: Error: Received signal 11 (SIGSEGV)", "[BOX64] Error: File not found",
                         "123|SIGILL @0x4334", "12-20 11:10:01.100  1234  4321 E AndroidRuntime: Fatal")
        self.assertEqual([r.source for r in rows], ["wine", "box64", "box64", "box64", "logcat"])
        self.assertEqual([r.level for r in rows], ["err"] * 5)
        self.assertEqual([r.pid for r in rows], [None, "12", None, "123", "1234"])

    def test_noise_cannot_fail_stages(self):
        rows = self.read("wine", "0024:warn:vulkan:Extension VK_KHR_display is not supported",
                         "0024:fixme:vulkan:VK_ERROR_DEVICE_LOST", "0024:err:vulkan:VK_ERROR_FORMAT_NOT_SUPPORTED",
                         "0024:warn:heap:out of memory", "0024:err:mmdevapi:failed, not implemented",
                         "0024:fixme:xaudio2:failed", "0024:err:xaudio2:failed to start voice")
        report = analyze_records(rows, {}, RULES)
        self.assertEqual([p["rule_id"] for p in report["problems"]], ["audio-xaudio"])
        self.assertIsNone(report["summary"]["likely_cause"])
        self.assertTrue(all(s["status"] == "неизвестно" for s in report["stages"]))

    def test_first_fatal_wins(self):
        rows = self.read("wine", "0024:err:mmdevapi:Driver initialization failed",
                         "0024:err:module:loader_init failed, status c0000135",
                         *(["0024:err:seh:Unhandled exception code c0000005"] * 20))
        report = analyze_records(rows, {}, RULES)
        self.assertEqual(report["summary"]["cause_rule"], "dll-load-failed")
        self.assertEqual(report["summary"]["cause_reference"], "wine.log:2")
        self.assertIn("wine.log:2", render_markdown(report))

    def test_graphics_session_and_order(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp)
            (path / "game_d3d11.log").write_text("err:  D3D11InternalCreateDevice: Failed to create D3D11 device")
            (path / "game_dxgi.log").write_text("warn:  DXGI: MakeWindowAssociation: Ignoring flags")
            (path / "vkd3d-proton.log").write_text("err:vkd3d-proton:Failed to create Vulkan device, vr -3.")
            (path / "other.log").write_text("wine: Unhandled exception")
            report = analyze_session(path, DEFAULT_RULES)
            self.assertEqual(report["records_count"], 3)
            self.assertEqual({p["rule_id"] for p in report["problems"]}, {"dxvk-init-failed", "vkd3d-init-failed"})
            (path / "game_d3d11.log").write_text("22.000:0024:err: Vulkan: VK_ERROR_DEVICE_LOST")
            (path / "vkd3d-proton.log").write_text("10.000:0024:err:vkd3d-proton:Failed to create Vulkan device")
            report = analyze_session(path, DEFAULT_RULES)
            self.assertEqual(report["summary"]["cause_reference"], "vkd3d-proton.log:1")

    def test_trace_first_chance_and_controlled_fatal_exit(self):
        rows = self.read("wine", "0024:trace:seh:dispatch_exception code=c0000005",
                         "0024:trace:process:NtTerminateProcess handle 0x34, exit_code c0000005, process_exiting 0.",
                         "0024:trace:process:NtTerminateProcess handle 0xffffffff, exit_code c0000005, process_exiting 0.")
        report = analyze_records(rows, {}, RULES)
        self.assertEqual(report["summary"]["cause_reference"], "wine.log:3")
        self.assertEqual(report["summary"]["cause_rule"], "wine-fatal-exit")

    def test_custom_rule_without_channels_and_observation_cannot_fail(self):
        rules = [dict(id="custom", kind="observation", stage_failed=True, stage=5, cause="x",
                      action="x", confidence="low", match="substring", pattern="something")]
        report = analyze_records(self.read("wine", "0004:trace:custom:Something"), {}, rules)
        self.assertEqual(report["problems"][0]["count"], 1)
        self.assertEqual(report["stages"][4]["status"], "неизвестно")
        self.assertIsNone(report["summary"]["likely_cause"])
