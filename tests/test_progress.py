import os
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from ydc import ladder
from ydc.catalog import DEFAULT_RULES
from ydc.core import analyze_session, compare_reports, summary_lines
from ydc.progress import global_warn

GAME = '1.0:0010:0014:trace:loaddll:Loaded L"D:\\Game.exe"\n'
VK = "1.1:0010:0014:trace:vulkan:"
PRESENT = VK + "win32u_vkQueuePresentKHR queue 0x10\n"
DEVICE = VK + "win32u_vkCreateDevice Created device 0x20\n"
OUTDATED = "Swapchain status changed to VK_ERROR_OUT_OF_DATE_KHR\n"
EXIT = "1.9:0010:0014:trace:process:NtTerminateProcess handle 0xffffffff, exit_code 0\n"


class ProgressTests(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.log = self.root / "wine.log"
        self.journal = ladder.Journal(self.root / "experiments.json")

    def read(self, text):
        self.log.write_text(GAME + text)
        return analyze_session(self.log, DEFAULT_RULES)

    def test_scoped_calls_and_recovery(self):
        report = self.read(DEVICE + PRESENT + OUTDATED + PRESENT.replace(":0010:", ":0090:")
                           + VK + "thunk64_vkQueuePresentKHR 0x11\n")
        p = report["progress"]
        self.assertEqual(p["calls"], 1)
        self.assertNotIn("last", p["outdated"])
        self.assertFalse(report["gpu_events"])
        self.assertIsNone(report["summary"]["cause_rule"])
        self.assertEqual(report["stages"][5]["status"], "неизвестно")
        self.assertEqual(ladder.outcome(report)["result"], "unknown")
        recovered = self.read(DEVICE + PRESENT + OUTDATED + VK +
                              "win32u_vkCreateSwapchainKHR Created swapchain 0x10\n" + PRESENT)
        event = recovered["progress"]["outdated"]
        self.assertEqual(event["last"], "wine.log:6")
        self.assertEqual(event["swapchain"], "wine.log:5")
        self.assertNotIn("ERR_GFX_STATE", " ".join(summary_lines(recovered)))
        self.assertTrue(compare_reports(self.read(DEVICE), recovered)["progressed"])

    def test_xio_then_manual_exit_does_not_hide_loss(self):
        report = self.read(PRESENT + "0010:0014:err:vulkan:VK_ERROR_DEVICE_LOST\n"
                           + "XIO: fatal IO error 4\n" + EXIT)
        self.assertTrue(report["progress"]["exit_after_xio"])
        self.assertIn("X11", report["summary"]["finished_as"])
        row = self.journal.add(self.log, report=report, result="failure")
        self.journal.confirm(row["id"], None, None, marks=dict(manual_close=True, game_error="ERR_GFX_STATE"))
        with patch.dict(os.environ, YDC_HOME=str(self.root)):
            ladder.annotate(self.log, report)
        text = " ".join(summary_lines(report))
        self.assertIn("вручную", text)
        self.assertIn("ERR_GFX_STATE", text)
        self.assertNotIn("сама вызвала", text)
        self.assertTrue(report["gpu_events"])
        self.assertIn("Пауза", ladder.plan(self.journal.rows)[0])
        self.assertNotIn("exit_after_xio", self.read(EXIT + "XIO: fatal IO error 4\n")["progress"])

    def test_warn_and_no_log(self):
        self.assertEqual(global_warn("-all,warn+all,+seh"), "on")
        self.assertEqual(global_warn("warn+all,-all,+seh"), "off")
        self.assertEqual(global_warn("+seh"), "unknown")
        trace = "0010:0014:warn:seh:message\n"
        self.assertEqual(self.read(trace)["progress"]["warn"], "unknown")
        a = self.read("WINEDEBUG=-all,warn+all\n" + trace + EXIT)
        b = self.read("WINEDEBUG=-all,+seh\n" + trace + DEVICE + PRESENT)
        self.assertIn("общий WARN", " ".join(compare_reports(a, b)["progress_notes"]))
        for report in [a, b]:
            self.journal.add(game="game", rung="R5", report=report, result="failure")
        self.journal.add(game="game", rung="R0", result="failure", marks={"milestone": "frame"})
        rows = ladder.Journal(self.journal.path).rows
        self.assertEqual(ladder.progress_of(rows[2])["milestones"]["frame"], True)
        self.assertNotIn("present", ladder.progress_of(rows[2])["milestones"])
        self.assertEqual(len(ladder.stage_counts(rows)), 3)
        self.assertIn("Вызов Present 1/0", " ".join(ladder.status(rows)))
        self.assertFalse(ladder.stats(rows)["R0"]["observer"])

    def test_driver_isolation_and_no_cross_file_order(self):
        for gpu in ("Adreno", "Mali"):
            r = self.read(PRESENT)
            r["dxvk"].update(device=gpu, driver="Wrapper")
            self.journal.add(game="game", rung="R5", report=r, result="failure")
        self.assertEqual(len(ladder.groups(self.journal.rows)), 2)
        (self.root / "logcat.log").write_text("12-20 23:51:15.200 123 456 I Mesa: " + OUTDATED)
        report = analyze_session(self.root, DEFAULT_RULES)
        self.assertNotIn("last", report["progress"]["outdated"])

    def test_outdated_error_level(self):
        report = self.read("0010:0014:err:vulkan:" + OUTDATED)
        self.assertIsNone(report["summary"]["cause_rule"])
        self.assertFalse(report["gpu_events"])

    def test_other_process_frame_and_game_launch_arguments(self):
        rows = ('0010:0014:trace:process:NtCreateUserProcess image L"D:\\Launcher.exe" cmdline L"Launcher.exe -vulkan"\n'
                '0010:0014:trace:process:NtCreateUserProcess image L"D:\\RDR2.exe" cmdline L"RDR2.exe"\n'
                '0090:0094:trace:dxgi:Presented first frame\n')
        report = self.read(rows)
        self.assertEqual(report["progress"]["arguments"], {"Launcher.exe": ["-vulkan"], "RDR2.exe": []})
        self.assertEqual(ladder.outcome(report)["result"], "unknown")
        frame = self.read(rows + "0010:0014:trace:dxgi:Presented first frame\n")
        self.assertTrue(frame["progress"]["milestones"]["frame"])

    def test_marks_menu(self):
        from unittest.mock import Mock
        from ydc.ladder_menu import Experiments
        row = self.journal.add(game="game", rung="R0", result="failure")
        menu = Mock()
        menu.choose.side_effect = [0, 4, 1, 2, 3, 4]
        Experiments(menu).edit_marks(self.journal, row)
        self.assertEqual(row["marks"], dict(milestone="frame", warn="off", manual_close=True))

    def test_fill_unknown_gpu_for_same_config(self):
        early = self.read(EXIT)
        late = self.read(PRESENT)
        late["dxvk"]["device"] = "Mali"
        for report in (early, late):
            self.journal.add(report=report, game="game", rung="R5", result="failure", gpu="Mali")
        self.assertEqual(len(ladder.groups(self.journal.rows)), 1)
        with self.assertRaises(ValueError):
            self.journal.add(report=late, game="game", rung="R5", result="failure", gpu="Adreno")
