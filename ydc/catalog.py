"""Logging paths shared with the Android diagnostics screen."""
import json
from pathlib import Path

PACKAGE = Path(__file__).parent
DEFAULT_RULES = PACKAGE / "rules"
if not DEFAULT_RULES.is_dir():
    DEFAULT_RULES = PACKAGE.parent / "rules"


DATA = json.loads((PACKAGE / "data/logging.json").read_text(encoding="utf-8"))


def catalog():
    data = DATA
    paths = {}
    for group in data["wine"]:
        for name in group["channels"]:
            paths[name] = f"Отладка Wine → Каналы отладки Wine → {group['ru']} → {name}"
    for option in data["components"]:
        group = option["group"]
        prefix = "Логи Box64 → " if group == "Box64" else ""
        if group == "Logcat":
            prefix = "Системные логи эмулятора (Logcat) → "
        paths[option["key"]] = f"{prefix}{group} → {option['ru']}"
    paths["logcat"] = "Системные логи эмулятора (Logcat)"
    return paths


def recommendations(problems, rules, unknown):
    paths = catalog()
    data = DATA
    switches = {o["key"] for o in data["components"] if o["values"] == ["0", "1"]}
    suggestions = {}
    by_id = {rule["id"]: rule for rule in rules}
    for problem in problems:
        for spec in by_id[problem["rule_id"]].get("logs", []):
            key, _, value = spec.partition("=")
            if key in paths:
                if key in switches:
                    value = "Включено" if value == "1" else "Выкл."
                suggestions[key] = paths[key] + (" → " + value if value else "")
    if unknown or not problems:
        for key in ("pid", "timestamp", "process", "loaddll", "seh", "logcat"):
            suggestions.setdefault(key, paths[key])
    return suggestions
