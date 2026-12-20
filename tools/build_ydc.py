"""Build a self-contained zipapp with the YDC rules and example logs."""
from pathlib import Path
import sys
from zipfile import ZIP_DEFLATED, ZipFile

ROOT = Path(__file__).resolve().parents[1]
MAIN = """
import sys
import tempfile
import zipfile
from pathlib import Path

with tempfile.TemporaryDirectory() as tmp:
    with zipfile.ZipFile(sys.argv[0]) as package:
        package.extractall(tmp)
    sys.path.insert(0, tmp)
    from ydc.cli import main
    args = sys.argv[1:]
    if args == ["demo"]:
        print("ДЕМО — встроенные примеры, личные журналы не читаются.", file=sys.stderr)
        args = ["analyze", str(Path(tmp) / "tests" / "fixtures")]
    raise SystemExit(main(args))
"""

if __name__ == "__main__":
    with ZipFile(sys.argv[1], "x", compression=ZIP_DEFLATED) as archive:
        for pattern in ("ydc/*.py", "ydc/data/*.json", "rules/*.json"):
            for path in ROOT.glob(pattern):
                archive.write(path, path.relative_to(ROOT))
        for filename in ("wine.log", "box64.log", "logcat.log", "env.json", "session.json"):
            relative = Path("tests/fixtures") / filename
            archive.write(ROOT / relative, relative)
        archive.writestr("__main__.py", MAIN)
