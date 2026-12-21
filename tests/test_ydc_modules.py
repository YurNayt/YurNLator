import hashlib
import json
from pathlib import Path
import shutil
import sys
import tempfile
import unittest
from zipfile import ZipFile

from tools.build_ydc_modules import build

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "app/src/main/python"))
import ydc_modules as manager
sys.path.pop(0)


class ModuleTests(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.part = self.root / "download.part"
        self.catalog = json.loads(manager.BUILTIN.read_text(encoding="utf-8"))

    def install(self, name):
        shutil.copy(ROOT / "ydc/modules" / f"{name}-1.zip", self.part)
        manager.install(self.root, name, self.part)

    def test_published_packs_and_self_check(self):
        build(self.root)
        self.assertEqual((self.root / "app/src/main/python/ydc_catalog.json").read_bytes(),
                         manager.BUILTIN.read_bytes())
        for pack in json.loads(manager.inventory(self.root)):
            key = pack["id"]
            self.assertEqual(pack["installed"], 0)
            self.install(key)
            report = manager.run(self.root, key)
            self.assertRegex(report, r"Пройдено (\d+) из \1$")
            manager.remove(self.root, key)
            self.assertFalse(manager.packages(self.root, key))

    def test_bad_update_preserves_installed_version(self):
        self.install("graphics")
        before = manager.run(self.root, "graphics")
        self.catalog["modules"][0]["version"] = 2
        manager.refresh(self.root, json.dumps(self.catalog))
        shutil.copy(ROOT / "ydc/modules/graphics-1.zip", self.part)
        original = self.part.read_bytes()
        self.part.write_bytes(b"X" + original[1:])
        with self.assertRaises(ValueError):
            manager.install(self.root, "graphics", self.part)
        self.assertEqual(manager.run(self.root, "graphics"), before)
        self.part.write_bytes(original)
        manager.install(self.root, "graphics", self.part)
        self.assertEqual([x[0] for x in manager.packages(self.root, "graphics")], [2])
        with self.assertRaises(ValueError):
            manager.refresh(self.root, manager.BUILTIN.read_text(encoding="utf-8"))

    def test_extra_entries_rejected_even_with_matching_hash(self):
        with ZipFile(self.part, "w") as archive:
            archive.writestr("cases.json", "{}")
            archive.writestr("../other.txt", "unused")
        with self.assertRaises(ValueError):
            manager.examples(self.part, hashlib.sha256(self.part.read_bytes()).hexdigest())

    def test_recheck_before_run(self):
        self.install("launch")
        manager.packages(self.root, "launch")[0][2].write_bytes(b"corrupt")
        with self.assertRaises(ValueError):
            manager.run(self.root, "launch")

    def test_corrupt_cache_can_be_replaced(self):
        cache = self.root / "catalog.json"
        cache.write_bytes(b"truncated")
        self.install("graphics")
        manager.refresh(self.root, manager.BUILTIN.read_text(encoding="utf-8"))
        self.assertEqual(json.loads(cache.read_bytes()), self.catalog)

    def test_invalid_catalog_not_cached(self):
        for field, value in (("id", "../test"), ("sha256", "abc"), ("size", manager.LIMIT + 1)):
            data = json.loads(manager.BUILTIN.read_text(encoding="utf-8"))
            data["modules"][0][field] = value
            with self.assertRaises(ValueError):
                manager.refresh(self.root, json.dumps(data))
        self.assertFalse((self.root / "catalog.json").exists())
