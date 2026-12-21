"""Generate reproducible data packs for the optional Android YDC self-check."""
import hashlib
import json
from pathlib import Path
from zipfile import ZipFile, ZipInfo

ROOT = Path(__file__).resolve().parents[1]
GRAPHICS = ("mali-", "ahb-", "swapchain-", "vulkan-", "d3d-", "dxgi-", "vkd3d-", "gpu-", "dxvk-")


def build(root=ROOT):
    cases = json.loads((ROOT / "tests/fixtures/rule_cases.json").read_text(encoding="utf-8"))
    catalog = []
    for name, title, version in (("graphics", "Vulkan · DXVK · GPU", 1), ("launch", "Wine · Box64 · Runtime", 1)):
        subset = {k: v for k, v in cases.items() if k.startswith(GRAPHICS) == (name == "graphics")}
        path = root / "ydc/modules" / f"{name}-{version}.zip"
        path.parent.mkdir(parents=True, exist_ok=True)
        with ZipFile(path, "w") as archive:
            archive.writestr(ZipInfo("cases.json"), json.dumps(subset, sort_keys=True).encode())
        catalog.append(dict(id=name, title=title, version=version, size=path.stat().st_size,
                            sha256=hashlib.sha256(path.read_bytes()).hexdigest()))
    target = root / "app/src/main/python/ydc_catalog.json"
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(json.dumps({"api": 1, "modules": catalog}, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    build()
