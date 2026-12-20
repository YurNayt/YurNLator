import io
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path

from ydc.catalog import DEFAULT_RULES
from ydc.cli import main
from ydc.core import analyze_file, compare_reports, parse_file, summary_lines


HEADER = """[YurNLator 1.1.4-dev.676] launch: wine explorer
[YurNLator] Wine / Proton: Proton-11-arm64ec
[YurNLator] x86 emulator (64-bit games: FEXCore arm64ec; 32-bit: FEXCore) 2611, preset CUSTOM-1 (FEX_TSOENABLED=1)
[YurNLator] container variables: WINEESYNC=1
[YurNLator] program DLL overrides: game.exe: vulkan-1=builtin
"""
LOAD = '2.0:0020:0024:trace:loaddll:build_module Loaded L"D:\\Games\\game.exe"\n'


class LaunchTests(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.log = Path(folder.name) / "launcher.txt"

    def analyze(self, text, **kwargs):
        self.log.write_bytes(text.encode())
        return analyze_file(self.log, DEFAULT_RULES, **kwargs)

    def test_header_survives_filters(self):
        a = self.analyze(HEADER + LOAD, exe="game.exe")
        b = self.analyze(HEADER.replace("CUSTOM-1", "FAST").replace("ENABLED=1", "ENABLED=0") + LOAD)
        self.assertEqual(a["environment"]["version"], "1.1.4-dev.676")
        self.assertEqual(a["environment"]["proton"], "Proton-11-arm64ec")
        self.assertEqual(a["environment"]["container_variables"], {"WINEESYNC": "1"})
        self.assertEqual(a["environment"]["program_dll_overrides"], "game.exe: vulkan-1=builtin")
        self.assertEqual(compare_reports(a, b)["environment_diff"], {
            "fex_preset": ["CUSTOM-1", "FAST"], "fex_variables.FEX_TSOENABLED": ["1", "0"]})

    def test_process_endings(self):
        body = '1.0:0010:0014:trace:module:Loaded L"C:\\\\windows\\\\abc.exe"\n' + LOAD
        body += '3.2:0020:0024:trace:seh:dispatch_exception code=c0000005\n'
        report = self.analyze(body)
        self.assertEqual(report["game"]["exe"], "game.exe")
        self.assertEqual(report["game"]["elapsed_seconds"], 1.2)
        self.assertIn("обрыв", report["summary"]["finished_as"])
        crash = self.analyze(body + '3.3:0020:0024:err:seh:Unhandled exception code c0000005')
        self.assertIn("падение", crash["summary"]["finished_as"])
        end = self.analyze(body + '3.4:0020:0024:trace:process:NtTerminateProcess handle 0xffffffff, exit_code 7')
        self.assertEqual(end["summary"]["finished_as"], "самозавершение с кодом 7")

    def test_old_log_dxvk_and_padding(self):
        report = self.analyze('0024:trace:module:build_module loaded L"Launcher.exe"\n'
                              'info:  Wrapper(PanVK-G720):\ninfo:    Driver : Wrapper driver 26.99.99\n'
                              'warn:  Ignoring flags\n' + '\0' * 4096)
        self.assertTrue(report["zero_tail"])
        self.assertIn("процесс убит", report["summary"]["finished_as"])
        self.assertEqual(report["dxvk"], {"device": "Wrapper(PanVK-G720)", "driver": "Wrapper driver 26.99.99"})
        self.assertEqual([r.source for r in parse_file(self.log, "auto")], ["wine"] + ["dxvk"] * 3)

    def test_storm_window_and_noise(self):
        messages = ['Extension "VK_TEST" is not supported', 'openvr_api_dxvk', 'wineopenxr',
                    'winewayland', 'winebth', 'nsi bind failed', 'font']
        text = ''.join(f'0024:err:module:import_dll Library {m} not found\n' for m in messages)
        for channel in ("seh:dispatch_exception", "virtual:virtual_setup_exception"):
            for t in ("2.9", "3.1", "4.1"):
                text += f'{t}:0020:0024:trace:{channel}\n' * 55
        report = self.analyze(text)
        self.assertEqual([s["per_second"] for s in report["storms"]], [110, 110])
        self.assertFalse(any(s["failure_evidence"] for s in report["stages"]))
        self.assertIn("Явной причины нет.", summary_lines(report))

    def test_last_skips_logcat(self):
        self.log.write_text(LOAD)
        (self.log.parent / "logcat-test.txt").write_text("noise")
        for flags in ([], ["--full"]):
            with redirect_stdout(io.StringIO()) as out:
                self.assertEqual(main(["last", str(self.log.parent), *flags]), 0)
            self.assertIn("game.exe", out.getvalue())
            self.assertEqual("## Стадии" in out.getvalue(), bool(flags))
