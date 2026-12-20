import tempfile
import unittest
from pathlib import Path

from ydc.catalog import DEFAULT_RULES
from ydc.core import analyze_file, compare_reports, render_markdown


class ProcessTests(unittest.TestCase):
    def analyze(self, count=10, **filters):
        with tempfile.TemporaryDirectory() as folder:
            log = Path(folder) / "wine.log"
            log.write_text(
                '1.0:0010:0014:trace:loaddll:Loaded L"Launcher.exe"\n'
                '1.1:0010:0014:trace:process:CreateProcessInternalW started process pid 0020 tid 0024\n'
                '1.2:0030:0034:trace:loaddll:Loaded L"Other.exe"\n'
                '2.0:0020:0024:trace:module:Loaded module L"game.exe"\n'
                '2.0:0020:0024:trace:loaddll:Loaded L"game.exe"\n'
                + "".join(f'2.1:0020:0024:warn:virtual:exception outside of stack limits addr {hex(i)}\n'
                          for i in range(count))
                + '2.5:0020:0024:trace:process:NtQueryInformationProcess (0xffffffff,0x0000001f,0x0)\n'
                '3.5:0020:0024:trace:process:NtTerminateProcess handle 0xffffffffffffffff, exit_code 0, process_exiting 0.\n'
                '3.6:0010:0014:trace:process:NtTerminateProcess handle 0x34, exit_code 1, process_exiting 0.\n')
            return analyze_file(log, DEFAULT_RULES, **filters)

    def test_children_and_exit(self):
        report = self.analyze(exe="Launcher.exe")
        launcher, game = report["processes"]
        self.assertNotIn("exit_code", launcher)
        self.assertEqual(game["parent_pid"], "0010")
        self.assertEqual(game["elapsed_seconds"], 1.5)
        self.assertEqual(game["events"][-1]["info_class"], "0x1f")
        self.assertEqual(report["repeated_warnings"][0]["count"], 10)
        self.assertIsNone(report["summary"]["likely_cause"])
        self.assertIn("кодом 0", render_markdown(report))

    def test_strict_filter_and_comparison(self):
        strict = self.analyze(exe="Launcher.exe", only_exe=True)
        self.assertFalse(strict["problems"])
        self.assertEqual(len(strict["processes"]), 1)
        a = self.analyze(exe="game.exe")
        b = self.analyze(2, exe="game.exe")
        diff = compare_reports(a, b)
        self.assertIn("кодом 0", a["summary"]["finished_as"])
        self.assertEqual(diff["counts"]["wine-stack-limits"], [10, 2])
        self.assertFalse(diff["termination_changed"])
        self.assertFalse(diff["disappeared_signatures"])
