"""API 1 accepts only diagnostic examples. Never extract or import downloaded code."""
from hashlib import sha256
from io import BytesIO
import json
from pathlib import Path
import re
from tempfile import TemporaryDirectory
from zipfile import ZipFile

from ydc.catalog import DEFAULT_RULES
from ydc.core import analyze_records, load_rules, parse_file

BUILTIN = Path(__file__).with_name("ydc_catalog.json")
LIMIT = 1024 * 1024


def check(ok):
    if not ok:
        raise ValueError("YDC — неверный формат, версия или SHA-256 пакета")


def catalog(text):
    data = json.loads(text)
    check(data["api"] == 1 and 1 <= len(data["modules"]) <= 64)
    result = {}
    for item in data["modules"]:
        key = item["id"]
        check(re.fullmatch("[a-z][a-z0-9-]{0,39}", key) and key not in result)
        check(type(item["version"]) is int and 1 <= item["version"] <= 2147483647)
        check(type(item["size"]) is int and 0 < item["size"] <= LIMIT)
        check(re.fullmatch("[0-9a-f]{64}", item["sha256"]))
        check(isinstance(item["title"], str) and 1 <= len(item["title"]) <= 80)
        result[key] = {k: item[k] for k in ("id", "title", "version", "size", "sha256")}
    return result


def available(root):
    items = catalog(BUILTIN.read_text(encoding="utf-8"))
    cached = root / "catalog.json"
    if cached.is_file() and not cached.is_symlink() and cached.stat().st_size <= 65536:
        try:
            extra = catalog(cached.read_text(encoding="utf-8"))
        except (ValueError, KeyError, TypeError, RecursionError):
            return items  # A broken cache must not prevent a manual refresh.
        for key, item in extra.items():
            if key not in items or item["version"] > items[key]["version"]:
                items[key] = item
    return items


def packages(root, key):
    # Version and digest travel with the file. A rename commits the complete update.
    pattern = re.compile(rf"{key}\.([1-9][0-9]{{0,9}})\.([a-f0-9]{{64}})\.zip")
    return sorted(((int(m[1]), m[2], f) for f in root.glob(key + ".*.zip")
                   if (m := pattern.fullmatch(f.name)) and not f.is_symlink() and f.is_file()), reverse=True)


def inventory(directory):
    root = Path(directory)
    rows = []
    for key, item in available(root).items():
        local = packages(root, key)
        rows.append(dict(item, installed=local[0][0] if local else 0))
    return json.dumps(rows)


def refresh(directory, text):
    root = Path(directory)
    new = catalog(text)
    for key, item in available(root).items():
        check(key in new and (new[key]["version"] > item["version"] or new[key] == item))
    tmp = root / "catalog.tmp"
    tmp.unlink(missing_ok=True)
    tmp.write_text(text, encoding="utf-8")
    tmp.replace(root / "catalog.json")
    return inventory(directory)


def examples(path, digest):
    check(not path.is_symlink() and path.is_file() and path.stat().st_size <= LIMIT)
    data = path.read_bytes()
    check(sha256(data).hexdigest() == digest)
    with ZipFile(BytesIO(data)) as archive:
        check(archive.namelist() == ["cases.json"])
        check(archive.getinfo("cases.json").file_size <= LIMIT)
        cases = json.loads(archive.read("cases.json"))
    check(isinstance(cases, dict) and 1 <= len(cases) <= 128)
    known = {rule["id"] for rule in load_rules(DEFAULT_RULES)}
    for key, row in cases.items():
        check(key in known and isinstance(row, list) and len(row) == 3)
        check(row[0] in ("wine", "logcat", "box64", "dxvk", "vkd3d", "gpu"))
        check(all(isinstance(line, str) and 0 < len(line) <= 2048 and "\n" not in line for line in row[1:]))
    return cases


def install(directory, key, filename):
    root = Path(directory)
    item = available(root)[key]
    path = Path(filename)
    check(path.stat().st_size == item["size"])
    examples(path, item["sha256"])
    old = packages(root, key)
    check(not old or old[0][0] <= item["version"])
    target = root / f"{key}.{item['version']}.{item['sha256']}.zip"
    path.replace(target)
    for _, _, previous in old:
        if previous != target:
            previous.unlink(missing_ok=True)
    return inventory(directory)


def remove(directory, key):
    root = Path(directory)
    item = available(root)[key]
    for _, _, path in packages(root, key):
        path.unlink()
    (root / (item["sha256"] + ".part")).unlink(missing_ok=True)
    return inventory(directory)


def run(directory, key):
    root = Path(directory)
    item = available(root)[key]
    version, digest, path = packages(root, key)[0]
    if version == item["version"]:
        check(digest == item["sha256"])
    cases = examples(path, digest)
    rules = load_rules(DEFAULT_RULES)
    failures = []
    with TemporaryDirectory(dir=root) as work:
        for name, (source, positive, negative) in cases.items():
            log = Path(work) / (source + ".log")
            for expected, line in ((True, positive), (False, negative)):
                log.write_text(line, encoding="utf-8")
                report = analyze_records(parse_file(log, source), {}, rules)
                if any(p["rule_id"] == name for p in report["problems"]) != expected:
                    failures.append(name + (" — пропуск" if expected else " — ложное срабатывание"))
    total = len(cases) * 2
    return "\n".join([f"{item['title']} · v{version}", "Самопроверка анализатора YDC",
                      f"Пройдено {total - len(failures)} из {total}", *failures])
