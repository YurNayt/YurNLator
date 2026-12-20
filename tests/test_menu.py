import importlib.util
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch


@unittest.skipUnless(importlib.util.find_spec("curses"), "terminal UI needs curses")
class MenuTests(unittest.TestCase):
    def setUp(self):
        from ydc import menu
        self.ui = menu
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.log = self.root / "game.txt"
        self.log.write_text('1.0:0020:0024:trace:loaddll:Loaded L"D:\\game.exe"\n')

    def drive(self, keys):
        class Screen:
            def __init__(self):
                self.keys = iter(keys)
                self.output = []

            def getch(self):
                return next(self.keys)

            def addstr(self, y, x, text, style):
                self.output.append(text)

            def getmaxyx(self):
                return 16, 40

            def refresh(self):
                pass

            erase = refresh

            def timeout(self, delay):
                pass

        screen = Screen()
        with patch.object(self.ui.curses, "has_colors", return_value=False), patch.object(self.ui, "DOWNLOAD", self.root):
            self.ui.Menu(screen, self.root).main()
        return "\n".join(screen.output)

    def test_analysis_and_export(self):
        right, left, down = map(lambda seq: list(map(ord, seq)), ("\033[C", "\033OD", "\033[B"))
        keys = right + right + right + [self.ui.curses.KEY_NPAGE] + left + right + down + down + right + left + left + left
        output = self.drive(keys)
        self.assertIn("game.exe", output)
        self.assertIn("## Стадии", output)
        reports = list((self.root / "YDC").glob("*.json"))
        self.assertEqual(len(reports), 1)
        self.assertEqual(self.ui.json.loads(reports[0].read_text())["game"]["exe"], "game.exe")

    def test_diagnostic_action(self):
        output = self.drive([10, 10, self.ui.curses.KEY_UP, 10, 113, 113, 113])
        self.assertIn("Что нужно для диагностики", output)
        self.assertIn("Настройки → Диагностика", output)

    def test_compare_files_and_back(self):
        (self.root / "before.log").write_text("wine: Unhandled exception 0xc0000005")
        down = self.ui.curses.KEY_DOWN
        output = self.drive([down, down, 10, 10, 10, 113, 113])
        self.assertIn("Сравнение", output)
        self.assertIn("before.log", output)
        self.assertIn("game.txt", output)

    def test_empty_folder_and_channel_list(self):
        self.log.unlink()
        up = self.ui.curses.KEY_UP
        output = self.drive([10, 113, up, up, 10, 10, 10, 113, 113, 113, 113])
        self.assertIn("нет подходящих файлов", " ".join(output.split()))
        self.assertIn("Каналы", output)

    def test_ladder_manual(self):
        from ydc import ladder
        down = self.ui.curses.KEY_DOWN
        with patch.dict("os.environ", YDC_HOME=str(self.root)):
            keys = [down]*3 + [10, down, down, 10, 10, 10, 10] + [self.ui.curses.KEY_UP]*5 + [10, 10, 113, 113, 113]
            output = self.drive(keys)
            self.assertIn("Записано", output)
            row, = ladder.Journal().rows
            self.assertEqual(row["rung"], "R0")
            self.assertIsNone(row["log"])
            self.assertEqual(row["outcome"]["result"], "success")
