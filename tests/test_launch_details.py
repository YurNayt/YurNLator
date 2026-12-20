import os
import tempfile
import unittest
from pathlib import Path

from ydc.catalog import DEFAULT_RULES
from ydc.cli import pick_file
from ydc.core import analyze_file, compare_reports
from ydc.core import summary_lines


def brief(report):
    return "\n".join(summary_lines(report))


HEADER = r'''[YurNLator 1.1.4-dev.676] launch: wine explorer winhandler.exe "Launcher.exe"
[YurNLator] Wine / Proton: Proton-11.0-3-arm64ec
[YurNLator] x86 emulator (64-bit games: FEXCore arm64ec; 32-bit: FEXCore) 2611, preset CUSTOM-4 (FEX_TSOENABLED=1 FEX_SMCCHECKS=none)
[YurNLator] container variables: VKD3D_SHADER_MODEL=6_6 TOKEN=secret
[YurNLator] program DLL overrides: game.exe: vulkan-1=builtin
0.0:0001:0002:trace:loaddll:Loaded L"C:\\windows\\explorer.exe"
0.1:0001:0002:err:module:loader_init status c0000135
1.0:0010:0014:trace:loaddll:Loaded L"D:\\Launcher.exe"
1.5:0010:0014:trace:process:NtCreateUserProcess L"D:\\game.exe" pid 0020 tid 0024 handles 0x7/0x8
2.0:0020:0024:trace:loaddll:Loaded L"D:\\game.exe"
info:  Found device: Mali-G720 (PanVK Mesa 26.0)
info:    Driver   : PanVK 26.0
[YurNLator +35s] shutdown
'''


class LaunchTests(unittest.TestCase):
    def analyze(self, content):
        with tempfile.TemporaryDirectory() as tmp:
            log = Path(tmp) / "game.txt"
            log.write_bytes(content.encode())
            return analyze_file(log, DEFAULT_RULES)

    def test_environment_and_game(self):
        report = self.analyze(HEADER + "4.5:0020:0024:trace:process:NtTerminateProcess handle 0xffffffff, exit_code 0, process_exiting 0.")
        env = report["environment"]
        self.assertEqual(env["version"], "1.1.4-dev.676")
        self.assertEqual(env["fex_preset"], "CUSTOM-4")
        self.assertEqual(report["dxvk"]["driver"], "PanVK 26.0")
        self.assertEqual(report["dxvk"]["device"], "Mali-G720")
        self.assertEqual(env["container_variables"]["TOKEN"], "***")
        self.assertIn("vulkan-1", env["program_dll_overrides"])
        self.assertEqual(report["game"]["elapsed_seconds"], 2.5)
        self.assertIn("самозавершение", brief(report))
        self.assertNotIn("Launcher.exe", brief(report))
        self.assertIsNone(report["summary"]["likely_cause"])

    def test_anomalies(self):
        rows = ("2.1:0020:0024:trace:seh:dispatch_exception\n" * 122
                + "2.2:0020:0024:warn:virtual:virtual_setup_exception exception outside of stack limits\n" * 105)
        report = self.analyze(HEADER + rows + "\0" * 70000)
        self.assertEqual(report["zero_tail_bytes"], 70000)
        self.assertIn("обрыв", brief(report))
        self.assertEqual([x["per_second"] for x in report["storms"]], [122, 105])
        self.assertTrue(report["game"]["incomplete"])
        self.assertIn("обрыв", brief(self.analyze(HEADER)))
        self.assertIn("падение", brief(self.analyze(HEADER + "3.0:0020:0024:err:seh:Unhandled exception code c0000005")))

    def test_compare_and_noise(self):
        noisy = HEADER + "".join("2.1:0020:0024:err:module:failed to load " + word + "\n"
                                 for word in ("winebth", "wineopenxr", "openvr_api_dxvk.dll", "winewayland", "Arial.ttf"))
        noisy += '2.1:0020:0024:err:vulkan:Extension "VK_EXT_xyz" is not supported.\n2.2:0020:0024:err:nsi:poll_events bind failed, errno 13.'
        a = self.analyze(noisy.replace("0.1:0001:0002:err", "0.1:0001:0002:trace"))
        self.assertFalse(any(s["failure_evidence"] for s in a["stages"]))
        self.assertEqual(a["ignored_noise"], 7)
        b = self.analyze(HEADER.replace("CUSTOM-4", "CUSTOM-5").replace("TSOENABLED=1", "TSOENABLED=0"))
        diff = compare_reports(a, b)
        self.assertEqual(diff["environment_diff"]["fex_preset"], ["CUSTOM-4", "CUSTOM-5"])
        self.assertEqual(diff["environment_diff"]["fex_variables.FEX_TSOENABLED"], ["1", "0"])

    def test_last(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            for name, t in (("old.txt", 1), ("new.log", 2), ("env.json", 3)):
                (root / name).write_text("data")
                os.utime(root / name, (t, t))
            self.assertEqual(pick_file(root, "", True).name, "new.log")
            self.assertEqual(pick_file(root, "old", True).name, "old.txt")

    def test_isolated_storms_and_unprefixed_crash(self):
        report = self.analyze(HEADER + "2.0:0010:0014:trace:seh:dispatch_exception\n" * 140
                              + "2.2:0020:0024:trace:seh:dispatch_exception\n" * 60
                              + "wine: Unhandled exception 0xc0000005")
        self.assertFalse(report["storms"])
        self.assertIn("падение", brief(report))
        self.assertEqual(report["summary"]["cause_rule"], "seh-exception")
        self.assertFalse(report["stages"][2]["failure_evidence"])

    def test_create_without_loaddll(self):
        report = self.analyze(HEADER.replace('2.0:0020:0024:trace:loaddll:', '2.0:0020:0024:trace:file:'))
        self.assertEqual(report["game"]["exe"], "game.exe")
        self.assertEqual(report["game"]["pid"], "0020")
