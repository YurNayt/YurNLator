import unittest

from ydc.catalog import DEFAULT_RULES
from ydc.core import analyze_records, load_rules, summary_lines
from ydc.guidance import diagnostic_text
from ydc.parser import Record


class GuidanceTests(unittest.TestCase):
    def analyze(self, *rows, env=None):
        load = Record("wine", 1, 'Loaded L"D:\\Game.exe"', pid="0020", tid="0024",
                      level="trace", channel="loaddll")
        return analyze_records([load, *rows], {"environment": env}, load_rules(DEFAULT_RULES))

    def test_zero_exit_with_configured_channels(self):
        report = self.analyze(
            Record("wine", 2, "NtTerminateProcess handle 0xffffffff, exit_code 0",
                   pid="0020", tid="0024", level="trace", channel="process"),
            env={"fex_version": "2611", "WINEDEBUG": "+module,+timestamp,+seh,+debugstr"})
        self.assertIsNone(report["summary"]["likely_cause"])
        self.assertEqual(set(report["recommended_logs"]), {"logcat", "FEX_SILENTLOG", "FEX_OUTPUTLOG"})
        self.assertIn("stderr", diagnostic_text(report))
        self.assertIn("wine.log:2", diagnostic_text(report))

    def test_missing_dll_and_decimal_exit(self):
        exit_row = Record("wine", 3, "NtTerminateProcess handle 0xffffffff, exit_code -1073741515",
                          pid="0020", tid="0024", level="trace", channel="process")
        report = self.analyze(exit_row)
        self.assertIn("0xc0000135", report["summary"]["likely_cause"])
        self.assertIn("падение", report["summary"]["finished_as"])
        report = self.analyze(Record("wine", 2, "import_dll Library missing.dll not found",
                                     pid="0020", tid="0024", level="err", channel="module"), exit_row)
        self.assertEqual(report["summary"]["cause_rule"], "missing-dll")
        self.assertIn("missing.dll", diagnostic_text(report))

    def test_waiting_threads_and_swapchain(self):
        rows = [Record("wine", 2, "RtlpWaitForCriticalSection wait timed out, blocked by 01c4",
                       pid="0020", tid=tid, level="err", channel="sync") for tid in ("01b0", "01b4", "01b4")]
        rows.append(Record("vkd3d", 3, "dxgi_vk_swap_chain_recreate_swapchain_in_present_task: Got 3 swapchain images."))
        report = self.analyze(*rows)
        self.assertIsNone(report["summary"]["likely_cause"])
        self.assertIn("01c4 — 2", "\n".join(summary_lines(report)))
        self.assertEqual(report["stages"][5]["status"], "неизвестно")
