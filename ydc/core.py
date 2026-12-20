"""Offline, streaming diagnostics for Wine/Box64 Android game sessions."""
from __future__ import annotations

import json
from .catalog import recommendations
import re
from collections import Counter, defaultdict
from dataclasses import asdict, dataclass, field
from pathlib import Path
from typing import Iterable, Iterator

LOG_FILES = {"wine": "wine.log", "box64": "box64.log", "logcat": "logcat.log"}
LINE_RE = re.compile(r"^(?:(?P<prefix>\S+):\s*)?(?:(?P<level>trace|warn|err|fixme|info|debug):)?(?:(?P<channel>[^:]+):)?\s*(?P<message>.*)$", re.I)
WINE_PREFIX_RE = re.compile(r"^\s*(?:(?P<time>[0-9]+[.][0-9]+):)?(?:(?P<pid>[0-9a-fA-F]+):)?(?P<tid>[0-9a-fA-F]+):(?P<level>trace|warn|err|fixme):(?P<channel>[^:]+):\s*(?P<message>.*)$", re.I)
BOX64_PREFIX_RE = re.compile(r"^(?P<time>\S+)?\s*\d+:\s*(?P<level>Warning|Error|Info|Debug|Dynarec|Trace):\s*(?P<message>.*)$", re.I)
LOGCAT_RE = re.compile(r"^(?:(?P<time>\d{2}-\d{2}\s+\S+)\s+)?(?:(?P<pid>\d+)\s+)?(?:(?P<tid>\d+)\s+)?(?P<level>[VDIWEF])\s+(?P<tag>[^:]+):\s*(?P<message>.*)$")

@dataclass
class Record:
    source: str
    line: int
    message: str
    time: str | None = None
    pid: str | None = None
    tid: str | None = None
    level: str | None = None
    channel: str | None = None

    @property
    def reference(self) -> str:
        return f"{LOG_FILES[self.source]}:{self.line}"

    def to_dict(self) -> dict:
        result = asdict(self)
        result["reference"] = self.reference
        return result


def _decode_line(raw: bytes) -> str:
    # UTF-8 is the common case; replacement keeps malformed/truncated bytes usable.
    return raw.decode("utf-8-sig", errors="replace").rstrip("\r\n\x00")


def parse_file(path: Path, source: str) -> Iterator[Record]:
    """Yield normalized records one line at a time; never reads the whole log."""
    with path.open("rb") as stream:
        for number, raw in enumerate(stream, 1):
            line = _decode_line(raw)
            if not line:
                continue
            if source == "wine":
                match = WINE_PREFIX_RE.match(line)
                if match:
                    yield Record(source, number, match["message"], time=match["time"], pid=match["pid"], tid=match["tid"], level=match["level"].lower(), channel=match["channel"])
                    continue
            if source == "box64":
                match = BOX64_PREFIX_RE.match(line)
                if match:
                    yield Record(source, number, match["message"], time=match["time"], level=match["level"].lower())
                    continue
            if source == "logcat":
                match = LOGCAT_RE.match(line)
                if match:
                    yield Record(source, number, match["message"], time=match["time"], pid=match["pid"], tid=match["tid"], level=match["level"], channel=match["tag"].strip())
                    continue
            # Keep malformed/unrecognized lines instead of dropping possible evidence.
            yield Record(source, number, line, channel="unparsed")


def parse_session(session_dir: Path) -> tuple[list[Record], dict]:
    records: list[Record] = []
    for source, filename in LOG_FILES.items():
        path = session_dir / filename
        if path.is_file():
            records.extend(parse_file(path, source))
    env = _read_json(session_dir / "env.json")
    session = _read_json(session_dir / "session.json")
    return records, {"environment": env, "session": session}


def _read_json(path: Path) -> dict | None:
    if not path.is_file():
        return None
    try:
        with path.open(encoding="utf-8-sig") as stream:
            value = json.load(stream)
        return value if isinstance(value, dict) else {"value": value}
    except (OSError, UnicodeError, json.JSONDecodeError) as exc:
        return {"_error": f"Не удалось прочитать {path.name}: {exc}"}


def load_rules(rules_dir: Path) -> list[dict]:
    rules = []
    for path in sorted(rules_dir.glob("*.json")):
        data = json.loads(path.read_text(encoding="utf-8"))
        rules.extend(data if isinstance(data, list) else data.get("rules", []))
    return rules


def _rule_matches(rule: dict, record: Record) -> bool:
    sources = rule.get("sources", [])
    if sources and record.source not in sources:
        return False
    channels = rule.get("channels", [])
    if channels and (record.channel or "").lower() not in {x.lower() for x in channels}:
        return False
    text = record.message
    pattern = rule.get("pattern", "")
    if rule.get("match", "regex") == "substring":
        return pattern.lower() in text.lower()
    return re.search(pattern, text, re.I) is not None


def _normalized_unknown(record: Record) -> str:
    text = record.message.lower()
    text = re.sub(r"0x[0-9a-f]+", "<hex>", text)
    text = re.sub(r"\b\d+\b", "<n>", text)
    text = re.sub(r"[/\\][^\s:'\"]+", "<path>", text)
    return re.sub(r"\s+", " ", text).strip()[:240]

STAGE_NAMES = [
    "Контейнер и wineserver запущены", "Процесс игры создан", "Ключевые DLL загружены",
    "Окно создано", "Графическое устройство создано", "Первый кадр", "Игра работает заданное время",
]
STAGE_PATTERNS = [
    re.compile(r"wineserver.*(start|running)|container.*(start|started)|wine:.*initialized", re.I),
    re.compile(r"(starting|started|create|launch).*\.exe|process.*(created|started)|create_process|starting game|unhandled exception|received signal|sigsegv|sigill", re.I),
    re.compile(r"loaded.*(d3d11|d3d12|dxgi|vulkan-1|xaudio2)", re.I),
    re.compile(r"(createwindow|created.*window|window.*created|hwnd|created window)", re.I),
    re.compile(r"(d3d.*(device|adapter)|vkCreate(Device|Instance)|vulkan.*device|created.*device|created d3d device)", re.I),
    re.compile(r"(present(ed|ing)? first frame|first frame|swapchain.*present|presented first frame)", re.I),
]


def detect_stages(records: Iterable[Record], session: dict | None = None) -> list[dict]:
    hits: list[list[str]] = [[] for _ in STAGE_NAMES]
    for record in records:
        for i, pattern in enumerate(STAGE_PATTERNS):
            if pattern.search(record.message):
                hits[i].append(record.reference)
    stages = []
    for i, name in enumerate(STAGE_NAMES):
        passed = bool(hits[i])
        failure = False
        if i == 6 and session:
            duration = session.get("duration_seconds")
            required = session.get("required_duration_seconds")
            try:
                if duration is not None and required is not None:
                    passed = passed or float(duration) >= float(required)
                    failure = not passed
            except (TypeError, ValueError):
                pass
        stages.append({"number": i + 1, "name": name, "status": "пройдена" if passed else ("не пройдена" if failure else "неизвестно"), "evidence": hits[i]})
    return stages


def analyze_records(records: list[Record], metadata: dict, rules: list[dict]) -> dict:
    problems = []
    unknown: dict[str, dict] = {}
    stage_hits: list[list[str]] = [[] for _ in STAGE_NAMES]
    stage_failures: list[list[str]] = [[] for _ in STAGE_NAMES]
    records_count = 0
    for record in records:
        records_count += 1
        for stage_index, stage_pattern in enumerate(STAGE_PATTERNS):
            if stage_pattern.search(record.message):
                stage_hits[stage_index].append(record.reference)
        matches = [rule for rule in rules if _rule_matches(rule, record)]
        for rule in matches:
            if rule.get("stage_failed") and rule.get("stage"):
                stage_failures[int(rule["stage"]) - 1].append(record.reference)
            problems.append({"rule_id": rule["id"], "cause": rule["cause"], "confidence": rule["confidence"], "action": rule["action"], "stage": rule.get("stage"), "references": [record.reference], "signature": record.message[:240]})
        if record.level == "err" and not matches:
            signature = _normalized_unknown(record)
            item = unknown.setdefault(signature, {"signature": signature, "count": 0, "references": []})
            item["count"] += 1
            if len(item["references"]) < 30:
                item["references"].append(record.reference)
    # Collapse repeated rule matches while retaining all useful source references.
    grouped: dict[str, dict] = {}
    for problem in problems:
        item = grouped.setdefault(problem["rule_id"], {**problem, "references": [], "count": 0})
        item["count"] += 1
        if problem["signature"] not in item.setdefault("signatures", []):
            item["signatures"].append(problem["signature"])
        if len(item["references"]) < 100:
            item["references"].extend(problem["references"])
    outcome = metadata.get("session") or {}
    required_duration = outcome.get("required_duration_seconds")
    duration = outcome.get("duration_seconds")
    try:
        if required_duration is not None and duration is not None:
            if float(duration) >= float(required_duration):
                stage_hits[6].append("session.json:duration_seconds")
            else:
                stage_failures[6].append("session.json:duration_seconds")
    except (TypeError, ValueError):
        pass
    stages = [{"number": i + 1, "name": name, "status": "пройдена" if stage_hits[i] else ("не пройдена" if stage_failures[i] else "неизвестно"), "evidence": stage_hits[i], "failure_evidence": stage_failures[i]} for i, name in enumerate(STAGE_NAMES)]
    highest = max((s["number"] for s in stages if s["status"] == "пройдена"), default=0)
    cause = next(iter(sorted(grouped.values(), key=lambda item: (item["confidence"] != "high", -item["count"]))), None)
    return {"recommended_logs": recommendations(grouped.values(), rules, unknown), "summary": {"reached_stage": stages[highest - 1]["name"] if highest else "не определена", "finished_as": outcome.get("exit_reason", outcome.get("termination", outcome.get("exit_code"))), "likely_cause": cause["cause"] if cause else None}, "stages": stages, "problems": list(grouped.values()), "unknown_errors": sorted(unknown.values(), key=lambda x: (-x["count"], x["signature"])), "environment": metadata.get("environment"), "session": metadata.get("session"), "records_count": records_count}


def analyze_session(session_dir: Path, rules_dir: Path) -> dict:
    metadata = {"environment": _read_json(session_dir / "env.json"), "session": _read_json(session_dir / "session.json")}
    def records() -> Iterator[Record]:
        for source, filename in LOG_FILES.items():
            path = session_dir / filename
            if path.is_file():
                yield from parse_file(path, source)
    return analyze_records(records(), metadata, load_rules(rules_dir))


def compare_reports(a: dict, b: dict) -> dict:
    def sigs(report: dict) -> set[str]:
        matched = {signature for problem in report["problems"] for signature in problem.get("signatures", [problem.get("signature", "")])}
        return {x["signature"] for x in report["unknown_errors"]} | matched
    sa, sb = sigs(a), sigs(b)
    rank = {"не определена": 0, **{s["name"]: s["number"] for s in a["stages"]}}
    old, new = a["summary"]["reached_stage"], b["summary"]["reached_stage"]
    return {"stage_a": old, "stage_b": new, "progressed": rank.get(new, 0) > rank.get(old, 0), "disappeared_signatures": sorted(sa - sb), "new_signatures": sorted(sb - sa), "termination_changed": a["summary"].get("finished_as") != b["summary"].get("finished_as"), "termination_a": a["summary"].get("finished_as"), "termination_b": b["summary"].get("finished_as"), "environment_changed": a.get("environment") != b.get("environment"), "environment_a": a.get("environment"), "environment_b": b.get("environment")}


def render_markdown(report: dict, title: str = "YDC diagnostic report") -> str:
    lines = [f"# {title}", "", f"- Достигнутая стадия: **{report['summary']['reached_stage']}**", f"- Завершение: **{report['summary'].get('finished_as') or 'неизвестно'}**", f"- Вероятная причина: **{report['summary'].get('likely_cause') or 'не определена'}**", "", "## Стадии", "", "| № | Стадия | Статус |", "|---:|---|---|"]
    lines.extend(f"| {s['number']} | {s['name']} | {s['status']} |" for s in report["stages"])
    lines.extend(["", "## Найденные проблемы", ""])
    if not report["problems"]:
        lines.append("Проблем по правилам не найдено.")
    for p in report["problems"]:
        refs = ", ".join(f"`{r}`" for r in p["references"])
        lines.extend([f"### {p['rule_id']} — {p['cause']}", f"Уверенность: {p['confidence']}; совпадений: {p['count']}.", f"Что попробовать: {p['action']}", f"Строки: {refs}", ""])
    lines.extend(["## Что включить при повторном запуске", "", "Настройки → Диагностика", ""])
    lines.extend(f"- {path}" for path in report["recommended_logs"].values())
    lines.extend(["", "## Неопознанные ошибки", ""])
    if not report["unknown_errors"]:
        lines.append("Неопознанных ошибок нет.")
    for item in report["unknown_errors"]:
        lines.append(f"- `{item['signature']}` — {item['count']} раз; " + ", ".join(f"`{r}`" for r in item["references"]))
    lines.extend(["", "## Окружение", "", "```json", json.dumps(report.get("environment"), ensure_ascii=False, indent=2), "```", ""])
    return "\n".join(lines)
