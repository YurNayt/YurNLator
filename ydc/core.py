"""Offline, streaming diagnostics for Wine/Box64 Android game sessions."""
from __future__ import annotations

import json
from .processes import ProcessHistory, executable, child_pid, describe_exit
from .catalog import DATA, recommendations
import re
from collections import Counter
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
    filename: str | None = None

    @property
    def reference(self) -> str:
        return f"{self.filename or LOG_FILES[self.source]}:{self.line}"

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
            if source in ("wine", "auto"):
                match = WINE_PREFIX_RE.match(line)
                if match:
                    yield Record("wine", number, match["message"], filename=path.name, time=match["time"], pid=match["pid"], tid=match["tid"], level=match["level"].lower(), channel=match["channel"])
                    continue
            if source in ("box64", "auto"):
                match = BOX64_PREFIX_RE.match(line)
                if match:
                    yield Record("box64", number, match["message"], filename=path.name, time=match["time"], level=match["level"].lower())
                    continue
            if source in ("logcat", "auto"):
                match = LOGCAT_RE.match(line)
                if match:
                    yield Record("logcat", number, match["message"], filename=path.name, time=match["time"], pid=match["pid"], tid=match["tid"], level=match["level"], channel=match["tag"].strip())
                    continue
            # Keep malformed/unrecognized lines instead of dropping possible evidence.
            if source == "auto":
                kind = "box64" if "box64" in line.lower() else "wine"
            else:
                kind = source
            yield Record(kind, number, line, channel="unparsed", filename=path.name)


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
    re.compile(r"(created (?:a )?window|window (?:was )?created|CreateWindow\w*.*(?:succeeded|returned 0x[1-9a-f]))", re.I),
    re.compile(r"(?:created (?:a )?(?:d3d\w*|vulkan|logical) device|(?:vkCreateDevice|D3D\w*CreateDevice).{0,80}(?:VK_SUCCESS|S_OK|succeeded)|(?:d3d\w*|vulkan) device (?:was )?created)", re.I),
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


WINE_KEYS = {name for group in DATA["wine"] for name in group["channels"]}
BASIC_LOGS = ("pid", "timestamp", "process", "loaddll", "seh", "module")
DEBUG_SETTING = re.compile(r'\bWINEDEBUG\s*[=:]\s*["\x27]?([+\w.,-]+)', re.I)


def configured_wine(value: str) -> set[str]:
    """Only explicit trace selectors confirm channel configuration, e.g. warn+all does not."""
    selected = set()
    for token in value.lower().split(","):
        match = re.fullmatch(r"(?:trace)?([+-])(\w+)", token.strip())
        if not match:
            continue
        names = WINE_KEYS if match[2] == "all" else {match[2]} & WINE_KEYS
        if match[1] == "+":
            selected.update(names)
        else:
            selected.difference_update(names)
    return selected


@dataclass
class LogCoverage:
    counts: Counter = field(default_factory=Counter)
    configured: set[str] = field(default_factory=set)

    def observe(self, row: Record):
        if row.source == "logcat":
            self.counts["logcat"] += 1
        elif row.source == "wine":
            if row.tid:
                if row.pid:
                    self.counts["pid"] += 1
                if row.time:
                    self.counts["timestamp"] += 1
                channel = (row.channel or "").lower()
                if channel not in ("pid", "timestamp", "logcat"):
                    self.counts[channel] += 1
            elif "WINEDEBUG" in row.message.upper():
                for match in DEBUG_SETTING.finditer(row.message):
                    self.configured = configured_wine(match[1])


def analyze_records(records: Iterable[Record], metadata: dict, rules: list[dict],
                    *, full_log: LogCoverage | None = None) -> dict:
    history = ProcessHistory()
    selected = LogCoverage()
    grouped = {}
    unknown: dict[str, dict] = {}
    stage_hits: list[list[str]] = [[] for _ in STAGE_NAMES]
    stage_failures: list[list[str]] = [[] for _ in STAGE_NAMES]
    records_count = 0
    for record in records:
        selected.observe(record)
        records_count += 1
        for stage_index, stage_pattern in enumerate(STAGE_PATTERNS):
            if record.channel != "file" and len(stage_hits[stage_index]) < 30 and stage_pattern.search(record.message):
                stage_hits[stage_index].append(record.reference)
        matches = [rule for rule in rules if _rule_matches(rule, record)]
        observation = next((r["pattern"] for r in matches if r.get("observation")), None)
        history.observe(record, observation or (_normalized_unknown(record) if record.level == "warn" else None))
        for rule in matches:
            if rule.get("stage_failed") and rule.get("stage") and len(stage_failures[rule["stage"] - 1]) < 30:
                stage_failures[int(rule["stage"]) - 1].append(record.reference)
            signature = rule["pattern"] if rule.get("observation") else record.message[:240]
            item = grouped.setdefault(rule["id"], {
                "rule_id": rule["id"], "observation": rule.get("observation", False), "cause": rule["cause"], "confidence": rule["confidence"],
                "action": rule["action"], "stage": rule.get("stage"), "references": [],
                "signature": signature, "signatures": {}, "count": 0,
            })
            item["count"] += 1
            item["signatures"][signature] = None
            if len(item["references"]) < (3 if item["observation"] else 100):
                item["references"].append(record.reference)
            elif item["observation"]:
                item["references"][-1] = record.reference
        if record.level == "err" and not matches:
            signature = _normalized_unknown(record)
            item = unknown.setdefault(signature, {"signature": signature, "count": 0, "references": []})
            item["count"] += 1
            if len(item["references"]) < 30:
                item["references"].append(record.reference)
    for item in grouped.values():
        item["signatures"] = list(item["signatures"])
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
    cause = next(iter(sorted((p for p in grouped.values() if not p["observation"]), key=lambda item: (item["confidence"] != "high", -item["count"]))), None)
    coverage = full_log or selected
    setting = (metadata.get("environment") or {}).get("WINEDEBUG")
    if isinstance(setting, str):
        coverage.configured = configured_wine(setting)
    available = coverage.configured.union(coverage.counts)
    finished = outcome.get("exit_reason", outcome.get("termination", outcome.get("exit_code")))
    if finished is None and len(history.items) == 1 and "exit_code" in history.items[0]:
        finished = describe_exit(history.items[0])
    elif finished is None and any("exit_code" in p for p in history.items):
        finished = "см. завершение отдельных процессов"
    return {"processes": history.items, "repeated_warnings": history.repeated(),
            "log_coverage": {"all": dict(coverage.counts), "selected": dict(selected.counts),
                             "configured": sorted(coverage.configured)},
            "recommended_logs": recommendations(grouped.values(), rules, available), "summary": {"reached_stage": stages[highest - 1]["name"] if highest else "не определена", "finished_as": finished, "likely_cause": cause["cause"] if cause else None}, "stages": stages, "problems": list(grouped.values()), "unknown_errors": sorted(unknown.values(), key=lambda x: (-x["count"], x["signature"])), "environment": metadata.get("environment"), "session": metadata.get("session"), "records_count": records_count}


def analyze_file(path: Path, rules_dir: Path, *, source="auto", exe=None, pid=None, only_exe=False) -> dict:
    """Only attribute Wine rows after the executable load, never by a path mention."""
    if not path.is_file():
        raise ValueError(f"Файл не найден — {path}")
    if only_exe and not exe:
        raise ValueError("--only-exe требует --exe")
    if exe and pid:
        raise ValueError("Для --exe нужен журнал Wine без фильтра --pid")
    if source == "auto" and path.name.lower() in LOG_FILES.values():
        source = path.stem.lower()
    if pid and source == "auto":
        source = "wine"
    if exe and source not in ("auto", "wine"):
        raise ValueError("Для --exe нужен журнал Wine")
    if exe:
        source = "wine"
    scope = {"file": path.name, "source": source, "exe": exe, "pid": pid}
    active = {}
    children = set()
    full_log = LogCoverage() if exe or pid else None

    def records():
        for row in parse_file(path, source):
            if full_log is not None:
                full_log.observe(row)
            if pid and (not row.pid or row.pid.lower() != pid.lower()):
                continue
            if exe:
                if not row.tid:
                    continue
                identity = ("PID", row.pid.lower()) if row.pid else ("TID", row.tid.lower())
                name = executable(row)
                if name:
                    if name.casefold() == exe.casefold() or identity in children or active.get(identity) == name:
                        active[identity] = name
                        scope.setdefault("loads", []).append(row.reference)
                        scope.setdefault("ids", set()).add(" ".join(identity))
                    else:
                        active.pop(identity, None)
                    children.discard(identity)
                if identity not in active:
                    continue
                if not only_exe and (child := child_pid(row)):
                    children.add(("PID", child))
            yield row

    report = analyze_records(records(), {}, load_rules(rules_dir), full_log=full_log)
    if not report["records_count"]:
        if exe:
            raise ValueError(f"В module и loaddll не найдена загрузка {exe}. Проверьте имя EXE или откройте файл без --exe.")
        if pid:
            raise ValueError(f"Нет записей с PID {pid}. Проверьте источник и номер процесса в файле.")
        raise ValueError("Файл не содержит записей.")
    if exe:
        stage = report["stages"][1]
        stage["status"] = "пройдена"
        stage["evidence"] = scope.pop("loads")
        if not any(s["status"] == "пройдена" for s in report["stages"][2:]):
            report["summary"]["reached_stage"] = stage["name"]
        scope["ids"] = sorted(scope["ids"])
        if any(key.startswith("TID ") for key in scope["ids"]):
            scope["warning"] = "Неполный отчёт. Без PID виден только поток загрузки EXE. У строки загрузки EXE нет метки PID."
    report["input"] = scope
    return report


def analyze_session(session_dir: Path, rules_dir: Path) -> dict:
    if session_dir.is_file():
        return analyze_file(session_dir, rules_dir)
    if not session_dir.is_dir():
        raise ValueError(f"Папка не найдена — {session_dir}")
    if not any((session_dir / name).is_file() for name in (*LOG_FILES.values(), "env.json", "session.json")):
        raise ValueError("Файлы сессии не найдены. Укажите файл или используйте pick для выбора.")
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
    def counts(report):
        return {p["rule_id"]: p["count"] for p in report["problems"]}
    ca, cb = counts(a), counts(b)
    def exits(report):
        return sorted((p["exe"], p["exit_code"]) for p in report.get("processes", []) if "exit_code" in p)
    return {"counts": {key: [ca.get(key, 0), cb.get(key, 0)] for key in sorted(ca.keys() | cb.keys())},
            "exits_a": a.get("processes", []), "exits_b": b.get("processes", []),
            "stage_a": old, "stage_b": new, "progressed": rank.get(new, 0) > rank.get(old, 0), "disappeared_signatures": sorted(sa - sb), "new_signatures": sorted(sb - sa), "termination_changed": exits(a) != exits(b) or a["summary"].get("finished_as") != b["summary"].get("finished_as"), "termination_a": a["summary"].get("finished_as"), "termination_b": b["summary"].get("finished_as"), "environment_changed": a.get("environment") != b.get("environment"), "environment_a": a.get("environment"), "environment_b": b.get("environment")}


def render_markdown(report: dict, title: str = "YDC diagnostic report") -> str:
    lines = [f"# {title}", "", f"- Достигнутая стадия: **{report['summary']['reached_stage']}**", f"- Завершение: **{report['summary']['finished_as'] if report['summary']['finished_as'] is not None else 'неизвестно'}**", f"- Вероятная причина: **{report['summary'].get('likely_cause') or 'не определена'}**", "", "## Стадии", "", "| № | Стадия | Статус |", "|---:|---|---|"]
    if scope := report.get("input"):
        details = [scope["file"], scope["exe"], scope["pid"], *scope.get("ids", [])]
        lines[2:2] = [" · ".join(filter(None, details)), f"Строк в анализе — {report['records_count']}",
                      scope.get("warning", ""), ""]
    lines.extend(f"| {s['number']} | {s['name']} | {s['status']} |" for s in report["stages"])
    if report.get("processes"):
        lines.extend(["", "## Процессы Wine", ""])
    for proc in report.get("processes", []):
        parent = f" ← PID {proc['parent_pid']} (`{proc['created_at']}`)" if proc["parent_pid"] else ""
        lines.append(f"### {proc['exe']} · PID {proc['pid']}{parent}")
        if proc["loaded_at"]:
            lines.append(f"- Загрузка `{proc['loaded_at']}`")
        for event in proc["events"]:
            label = (f"NtQueryInformationProcess ({event['info_class']})" if event["kind"] == "query"
                     else f"{event['channel']} · {event['signature']}")
            lines.append(f"- {label} (`{event['reference']}`)")
        if "exit_code" in proc:
            elapsed = f" через {proc['elapsed_seconds']} с после загрузки" if "elapsed_seconds" in proc else ""
            lines.append(f"- {describe_exit(proc)}{elapsed} (`{proc['exit_at']}`)")
        else:
            lines.append("- Самостоятельное завершение не зафиксировано")
        lines.append("")
    if report.get("repeated_warnings"):
        lines.extend(["## Повторяющиеся предупреждения", ""])
        for w in report["repeated_warnings"]:
            lines.append(f"- PID {w['pid']} · {w['channel']} · {w['count']} раз — {w['signature']}")
    lines.extend(["", "## Найденные проблемы и наблюдения", ""])
    if not report["problems"]:
        lines.append("Проблем по правилам не найдено.")
    for p in report["problems"]:
        refs = ", ".join(f"`{r}`" for r in p["references"])
        lines.extend([f"### {p['rule_id']} — {p['cause']}", f"Уверенность: {p['confidence']}; совпадений: {p['count']}.", f"Что попробовать: {p['action']}", f"Строки: {refs}", ""])
    coverage = report["log_coverage"]
    lines.extend(["", "## Какие данные есть в журнале", "",
                  "| Канал или метка | Во всём журнале | В анализе |",
                  "|---|---:|---:|"])
    for key in (*BASIC_LOGS, "logcat"):
        total = coverage["all"].get(key, 0)
        count = coverage["selected"].get(key, 0)
        lines.append(f"| {key} | {total} | {count} |")
    silent = set(coverage["configured"]).difference(coverage["all"])
    if silent:
        lines.extend(["", "Указаны в WINEDEBUG без отдельных записей — " + ", ".join(sorted(silent))])
    lines.extend(["", "Ноль строк не означает, что канал выключен. PID и время учитываются по префиксам Wine."])
    if report["recommended_logs"]:
        lines.extend(["", "## Дополнительные данные для найденных проблем", "",
                      "Если канал уже включён, он мог не вывести сообщений. Настройки → Диагностика", ""])
        lines.extend(f"- {path}" for path in report["recommended_logs"].values())
    lines.extend(["", "## Неопознанные ошибки", ""])
    if not report["unknown_errors"]:
        lines.append("Неопознанных ошибок нет.")
    for item in report["unknown_errors"]:
        lines.append(f"- `{item['signature']}` — {item['count']} раз; " + ", ".join(f"`{r}`" for r in item["references"]))
    lines.extend(["", "## Окружение", "", "```json", json.dumps(report.get("environment"), ensure_ascii=False, indent=2), "```", ""])
    return "\n".join(lines)
