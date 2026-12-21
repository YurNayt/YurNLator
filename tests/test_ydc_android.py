"""Exercise the Android entry point without the source tree or the terminal UI."""
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest


ROOT = Path(__file__).resolve().parents[1]


class AndroidEntryTest(unittest.TestCase):
    def test_isolated_package(self):
        with tempfile.TemporaryDirectory() as work:
            folder = Path(work)
            shutil.copy(ROOT / "app/src/main/python/ydc_android.py", folder)
            for pattern in ("ydc/*.py", "ydc/data/logging.json", "rules/*.json"):
                for src in ROOT.glob(pattern):
                    if src.name in {"__main__.py", "cli.py", "menu.py", "ladder_menu.py", "ladder.py"}:
                        continue
                    dest = folder / src.relative_to(ROOT)
                    dest.parent.mkdir(parents=True, exist_ok=True)
                    shutil.copy(src, dest)
            log = folder / "Тест игры.txt"
            shutil.copy(ROOT / "tests/fixtures/wine.log", log)
            log.with_suffix(".panvk-system.log").write_text(
                "12-21 17:18:13.989 17736 18137 E MESA : kbase: CSF group 0 fatal error: "
                "status 0x067002c1 (exception 0xc1)\n", encoding="utf-8")
            output = subprocess.check_output(
                [sys.executable, "-B", "-S", "-c",
                 "import sys, ydc_android; print(ydc_android.diagnose(sys.argv[1]))", str(log)],
                cwd=folder, encoding="utf-8")
            self.assertIn("0xc1", output)
            self.assertIn("Стадия", output)
