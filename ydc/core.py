"""Offline, streaming diagnostics for Wine/Box64 Android game sessions."""
from __future__ import annotations

import json
from itertools import chain
from . import panvk, shaders
from .android_log import gpu_rows
from .progress import Graphics, comparison, detail_lines
from .processes import ProcessHistory, executable, child_pid, describe_exit, game_summary
from .diagnostics import INTERRUPTED, tail_zeros, Storms, changes, noise, read_dxvk, read_header
from .catalog import DATA, recommendations
from .guidance import Evidence
import re
from collections import defaultdict
from functools import lru_cache
from dataclasses import dataclass, field
from pathlib import Path
from typing import Iterable, Iterator

from .matching import RuleIndex
from .parser import companions, Record, parse_file, file_source, session_files


def launch_metadata(path):
    env = {}
    package = None
    if not path.is_file():
        return {}
    with path.open("rb") as stream:
        for _ in range(64):
            line = stream.readline(16384).decode("utf-8-sig", "replace").strip()
            if not line.startswith("[YurNLator"):
                break
            if line.startswith("[YurNLator] package="):
                package = line.partition("=")[2]
            read_header(line, env)
    zeros = tail_zeros(path)
    return {"package": package, "environment": env or None, "zero_tail": bool(zeros), "zero_tail_bytes": zeros}


def session_metadata(folder):
    metadata = launch_metadata(folder / "wine.log")
    env = _read_json(folder / "env.json")
    if env is not None:
        metadata["environment"] = {**(metadata.get("environment") or {}), **env}
    metadata["session"] = _read_json(folder / "session.json")
    return metadata


def parse_session(session_dir: Path) -> tuple[list[Record], dict]:
    records: list[Record] = []
    for source, path in session_files(session_dir):
        records.extend(parse_file(path, source))
    return records, session_metadata(session_dir)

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
        if path.name == "ladder.json":
            continue
        data = json.loads(path.read_text(encoding="utf-8"))
        rules.extend(data if isinstance(data, list) else data.get("rules", []))
    for rule in rules:
        rule.setdefault("kind", "observation" if rule.get("observation") else "fatal")
        if rule["kind"] not in ("fatal", "observation"):
            raise ValueError(f"Недопустимый класс правила {rule['id']}")
    return rules


def _rule_matches(rule: dict, record: Record) -> bool:
    return bool(RuleIndex([rule]).match(record, (record.channel or "").lower(), record.message.lower()))


HEX = re.compile(r"0x[0-9a-f]+")
NUMBER = re.compile(r"\b\d+\b")
PATH = re.compile(r"[/\\][^\s:'\"]+")
SPACE = re.compile(r"\s+")


def _normalized_unknown(text: str) -> str:
    if "0x" in text:
        text = HEX.sub("<hex>", text)
    text = NUMBER.sub("<n>", text)
    if "/" in text or "\\" in text:
        text = PATH.sub("<path>", text)
    return SPACE.sub(" ", text).strip()[:240]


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
    re.compile(r"\b(?:presented (?:the )?first frame|first frame (?:was )?(?:presented|rendered)|swapchain.*present (?:succeeded|VK_SUCCESS))\b", re.I),
]


# Restrict expensive expressions to messages capable of proving each stage.
STAGE_CHANNELS = {
    "process": (0, 1), "server": (0,), "loaddll": (2,), "module": (2,),
    "win": (3,), "window": (3,), "x11drv": (3,), "waylanddrv": (3,),
    "seh": (1,), "vulkan": (4, 5), "d3d": (4, 5), "dxgi": (4, 5),
    "d3d11": (4, 5), "d3d12": (4, 5), "wined3d": (4, 5),
    "unparsed": tuple(range(6)), "wine": tuple(range(6)),
}
STAGE_WORDS = (("wineserver", "container", "wine:"), (".exe", "process", "game", "unhandled", "sig",),
               ("loaded",), ("window",), ("device",), ("frame", "present"))


def collect_stages(record, channel, text, hits):
    indices = STAGE_CHANNELS.get(channel, ()) if record.source == "wine" else range(6)
    for i in indices:
        if len(hits[i]) >= 30:
            continue
        for word in STAGE_WORDS[i]:
            if word in text:
                if STAGE_PATTERNS[i].search(record.message):
                    hits[i].append(record.reference)
                break


def detect_stages(records: Iterable[Record], session: dict | None = None) -> list[dict]:
    hits: list[list[str]] = [[] for _ in STAGE_NAMES]
    for record in records:
        collect_stages(record, (record.channel or "unparsed").lower(), record.message.lower(), hits)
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
    debug: str | None = None
    counts: dict = field(default_factory=lambda: defaultdict(int))
    configured: set[str] = field(default_factory=set)
    fex_output: bool = False
    traces: set[str] = field(default_factory=set)
    levels: set[str] = field(default_factory=set)

    def observe(self, row: Record, channel=None):
        if row.source in ("logcat", "wine") and not (row.source == "wine" and row.tid) and "WINEDEBUG" in row.message.upper():
            for match in DEBUG_SETTING.finditer(row.message):
                self.debug = match[1]
                self.configured = configured_wine(self.debug)
        if row.source == "logcat":
            self.counts["logcat"] += 1
        elif row.source == "wine":
            if row.tid:
                self.levels.add(row.level)
                if row.level == "trace":
                    self.traces.add(row.channel.lower())
                if row.pid:
                    self.counts["pid"] += 1
                if row.time:
                    self.counts["timestamp"] += 1
                channel = channel or (row.channel or "").lower()
                if channel not in ("pid", "timestamp", "logcat"):
                    self.counts[channel] += 1
            elif row.message.lower().startswith(("[fex", "fexcore:", "fex:")):
                self.fex_output = True


def event_time(value):
    if not value:
        return None
    if " " in value:
        return "calendar", value
    try:
        return "seconds", float(value)
    except ValueError:
        return None


def analyze_records(records: Iterable[Record], metadata: dict, rules: list[dict],
                    *, full_log: LogCoverage | None = None) -> dict:
    index = RuleIndex(rules)
    normalize = lru_cache(maxsize=1024)(_normalized_unknown)
    memory = panvk.Panvk()
    shader = shaders.ShaderEvents()
    graphics = Graphics()
    history = ProcessHistory()
    evidence = Evidence()
    causes = {}
    failures = defaultdict(list)
    unidentified_crash = False
    ignored = 0
    selected = LogCoverage()
    grouped = {}
    unknown: dict[str, dict] = {}
    stage_hits: list[list[str]] = [[] for _ in STAGE_NAMES]
    process_hits = defaultdict(lambda: [[] for _ in STAGE_NAMES])
    stage_failures: list[list[str]] = [[] for _ in STAGE_NAMES]
    last_mark = None
    gpu_events = []
    storms = Storms()
    dxvk = metadata.get("dxvk", {})
    records_count = 0
    for record in records:
        if record.source in ("shaders", "replay"):
            records_count += 1
            signal = shader.observe(record)
            if signal and len(gpu_events) < 12:
                gpu_events.append(signal)
            continue
        channel = (record.channel or "unparsed").lower()
        selected.observe(record, channel)
        graphics.observe(record, channel, history.identity(record) if record.source == "wine" and record.tid else None)
        records_count += 1
        if record.source in ("panvk", "logcat") or "panvk-mem" in record.message or "CSF group" in record.message or record.message.startswith("[YurNLator] PanVK"):
            memory.observe(record)
        if channel == "panvk":
            dxvk.setdefault("driver_hint", "PanVK")
        if record.source == "dxvk":
            read_dxvk(record.message, dxvk)
        if record.message.startswith("[YurNLator"):
            if mark := re.match(r"\[YurNLator \+(\d{1,9})s\]", record.message):
                last_mark = int(mark[1])
            continue
        if record.time and record.tid:
            storms.observe(record)
            history.touch(record)
        candidates = index.candidates(record.source, channel, record.level)
        if record.source == "wine" and not candidates and channel not in STAGE_CHANNELS and record.level not in ("warn", "err"):
            continue
        text = record.message.lower()
        matches = index.filter(candidates, record.message, text) if candidates else ()
        if (record.level == "err" or (matches and channel != "virtual")) and noise(record):
            ignored += 1
            matches = [r for r in matches if r["id"] == "font-missing" and r.get("kind") == "observation"]
            if not matches:
                continue
        else:
            if record.source == "wine" and record.tid and channel in ("vulkan", "d3d", "dxgi", "d3d11", "d3d12", "wined3d"):
                collect_stages(record, channel, text, process_hits[history.identity(record)])
            else:
                collect_stages(record, channel, text, stage_hits)
        if record.source == "wine" and record.tid and (record.level in ("warn", "err") or channel == "process" or (channel in ("module", "loaddll") and ".exe" in text)):
            warning = None
            if record.level == "warn":
                warning = matches[0]["pattern"] if matches else normalize(text)
            history.observe(record, warning)
        if matches and any(r["id"] in ("dxgi-device-removed", "gpu-watchdog", "gpu-loss-record", "mali-csf-fatal") for r in matches):
            if any(r["id"] == "dxgi-device-removed" for r in matches):
                matches = [r for r in matches if r["id"] != "gpu-loss-record"]
            if len(gpu_events) < 12:
                gpu_events.append(dict(reference=record.reference, time=record.time, source=record.source,
                                       pid=record.pid, message=record.message[:180]))
        for rule in matches:
            evidence.observe(record, rule["id"])
            fatal = rule.get("kind", "observation" if rule.get("observation") else "fatal") == "fatal"
            signature = rule["pattern"] if not fatal else record.message[:240]
            item = grouped.get(rule["id"])
            if item is None:
                item = grouped[rule["id"]] = {
                    "rule_id": rule["id"], "kind": "fatal" if fatal else "observation",
                    "observation": not fatal, "cause": rule["cause"], "confidence": rule["confidence"],
                    "action": rule["action"], "stage": rule.get("stage"), "references": [],
                    "signature": signature, "signatures": {}, "count": 0,
                }
            if fatal:
                stamp = event_time(record.time)
                identity = history.identity(record) if record.source == "wine" and record.tid else None
                if rule.get("stage_failed") and rule.get("stage"):
                    refs = failures[identity, rule["stage"] - 1]
                    if len(refs) < 30:
                        refs.append(record.reference)
                if identity is None and record.source == "wine" and rule["id"] == "seh-exception":
                    unidentified_crash = True
                previous = causes.get(identity)
                if previous is None or (stamp and previous[0] and stamp[0] == previous[0][0] and stamp < previous[0]):
                    causes[identity] = (stamp, records_count, item, record.reference)
            item["count"] += 1
            item["signatures"][signature] = None
            if len(item["references"]) < (3 if item["observation"] else 100):
                item["references"].append(record.reference)
            elif item["observation"]:
                item["references"][-1] = record.reference
        if record.level == "err" and not matches:
            signature = normalize(text)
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
    game = game_summary(history.items, dxvk)
    game_id = game["pid"] if game else None
    for pid, hits in process_hits.items():
        if not game or pid == game_id:
            for i in (4, 5):
                stage_hits[i].extend(hits[i][:30 - len(stage_hits[i])])
    if game:
        data = graphics.by_pid.get(game_id, {})
        if data.get("device"):
            stage_hits[4].append(data["device"])
    if game:
        proc = next(p for p in history.items if p["pid"] == game_id and p["exe"] == game["exe"])
        exit_ref = proc.get("exit_at", "")
        for event in gpu_events:
            name, _, line = event["reference"].rpartition(":")
            if exit_ref and name == exit_ref.rpartition(":")[0]:
                event["relative_to_exit"] = "до выхода" if int(line) < int(exit_ref.rpartition(":")[2]) else "после выхода"
    if game and game["incomplete"] and unidentified_crash:
        game["finished_as"] = "падение"
    for (pid, stage), refs in failures.items():
        if not game or pid in (None, game_id):
            stage_failures[stage].extend(refs[:30 - len(stage_failures[stage])])
    if not game and "ahb-unsupported-format" in grouped:
        # A Wine explorer startup is not evidence that the game started.
        stage_hits[1] = []
    stages = [{"number": i + 1, "name": name, "status": "пройдена" if stage_hits[i] else ("не пройдена" if stage_failures[i] else "неизвестно"), "evidence": stage_hits[i], "failure_evidence": stage_failures[i]} for i, name in enumerate(STAGE_NAMES)]
    highest = max((s["number"] for s in stages if s["status"] == "пройдена"), default=0)
    coverage = full_log or selected
    env = metadata.get("environment") or {}
    setting = (env.get("WINEDEBUG") or coverage.debug or
               (env.get("shortcut_variables") or {}).get("WINEDEBUG") or
               (env.get("container_variables") or {}).get("WINEDEBUG"))
    if isinstance(setting, str):
        coverage.configured = configured_wine(setting)
    available = coverage.configured.union(coverage.counts)
    finished = outcome.get("exit_reason", outcome.get("termination", outcome.get("exit_code")))
    zero_tail = metadata.get("zero_tail", False)
    relevant = [entry for pid, entry in causes.items() if not game or pid in (None, game_id)]
    if relevant:
        comparable = all(e[0] and e[0][0] == relevant[0][0][0] for e in relevant) if relevant[0][0] else False
        _, _, cause, cause_ref = min(relevant, key=lambda e: (e[0] if comparable else 0, e[1]))
    else:
        cause = cause_ref = None
    if game:
        finished = game["finished_as"]
    elif zero_tail:
        finished = "обрыв — " + INTERRUPTED
    report = {"last_mark_seconds": last_mark, "gpu_events": gpu_events, "game": game, "zero_tail": zero_tail, "dxvk": dxvk,
            "storms": storms.report(game), "ignored_noise": ignored,
            "zero_tail_bytes": metadata.get("zero_tail_bytes", 0),
            "processes": history.items, "repeated_warnings": history.repeated(),
            "log_coverage": {"all": dict(coverage.counts), "selected": dict(selected.counts),
                             "configured": sorted(coverage.configured), "traces": sorted(coverage.traces),
                             "levels": sorted(coverage.levels), "fex_output": coverage.fex_output},
            "recommended_logs": recommendations(grouped.values(), rules, available), "summary": {"reached_stage": stages[highest - 1]["name"] if highest else "не определена", "finished_as": finished, "likely_cause": cause["cause"] if cause else None, "cause_rule": cause["rule_id"] if cause else None, "cause_reference": cause_ref}, "stages": stages, "problems": list(grouped.values()), "unknown_errors": sorted(unknown.values(), key=lambda x: (-x["count"], x["signature"])), "environment": metadata.get("environment"), "session": metadata.get("session"), "records_count": records_count}
    report["shaders"] = shader.report()
    report["panvk"] = memory.report(env)
    report["progress"] = graphics.report(game, env, setting)
    if game and process_hits.get(game_id) and process_hits[game_id][5]:
        report["progress"]["milestones"]["frame"] = True
    if game and exit_ref:
        name, _, line = exit_ref.rpartition(":")
        xio = graphics.shutdown.get(name)
        if xio and int(xio.rpartition(":")[2]) < int(line):
            report["progress"]["exit_after_xio"] = True
            if game["finished_as"].startswith("самозавершение"):
                game["finished_as"] = report["summary"]["finished_as"] = "выход после разрыва X11"
    report["guidance"] = evidence.advise(report, coverage.fex_output)
    if not game and "ahb-unsupported-format" in grouped:
        report["guidance"]["notes"].append("Запуск игрового EXE не подтверждён. Сначала проверьте формат поверхности.")
    if report["panvk"]["faults"]:
        report["guidance"]["notes"].append("Сбой группы команд Mali зарегистрирован. Причина и состояние телефона требуют отдельной проверки.")
        report["guidance"]["steps"] = ["Сохраните файлы этого запуска. Не повторяйте опасную конфигурацию ради статистики."]
        report["recommended_logs"] = {}
    elif memory.enabled and not memory.processes:
        report["guidance"]["steps"].insert(0, "Проверьте поддержку отчётов памяти в сборке PanVK и доступ к каталогу logs.")
    return report


def analyze_file(path: Path, rules_dir: Path, *, source="auto", exe=None, pid=None, only_exe=False) -> dict:
    """Only attribute Wine rows after the executable load, never by a path mention."""
    if not path.is_file():
        raise ValueError(f"Файл не найден — {path}")
    if only_exe and not exe:
        raise ValueError("--only-exe требует --exe")
    if exe and pid:
        raise ValueError("Для --exe нужен журнал Wine без фильтра --pid")
    if source == "auto":
        source = file_source(path) or source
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

    metadata = launch_metadata(path)
    metadata["dxvk"] = {}
    def records():
        for row in parse_file(path, source):
            if row.source == "dxvk":
                read_dxvk(row.message, metadata["dxvk"])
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

    stream = records() if exe or pid else parse_file(path, source)
    if not exe and not pid and source in ("wine", "auto"):
        extra = list(companions(path))
        dedicated = [file for kind, file in extra if kind == "logcat"]
        stream = chain(stream, (record for kind, file in extra if kind != "logcat" for record in parse_file(file, kind)),
                       gpu_rows(path, metadata.get("package"), scope, dedicated))
    report = analyze_records(stream, metadata, load_rules(rules_dir), full_log=full_log)
    if not report["records_count"] and (exe or pid or not report["zero_tail"]):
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
    files = list(session_files(session_dir))
    if not files and not any((session_dir / name).is_file() for name in ("env.json", "session.json")):
        raise ValueError("Файлы сессии не найдены. Укажите файл или используйте pick для выбора.")
    metadata = session_metadata(session_dir)
    def records() -> Iterator[Record]:
        for source, path in files:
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
        return report["game"]["exe"] if report["game"] else None
    diff = changes(a.get("environment") or {}, b.get("environment") or {})
    diff.update(changes(a.get("dxvk", {}), b.get("dxvk", {}), "dxvk."))

    def evidence_rank(report, stage):
        flags = report["progress"]["milestones"]
        return max(rank.get(stage, 0), 8 if flags.get("menu") else 6 if flags.get("frame") else
                   5.5 if flags.get("present") else 5 if flags.get("device") else 0)

    return {"shaders_a": a["shaders"], "shaders_b": b["shaders"], "panvk_a": a["panvk"], "panvk_b": b["panvk"],
            "progress_notes": comparison(a, b) + panvk.compare_tests(a["panvk"], b["panvk"]), "progress_a": a["progress"], "progress_b": b["progress"],
            "unreliable": bool(a.get("unreliable") or b.get("unreliable")), "environment_diff": diff, "storms_a": a["storms"], "storms_b": b["storms"],
            "game_a": a["game"], "game_b": b["game"],
            "counts": {key: [ca.get(key, 0), cb.get(key, 0)] for key in sorted(ca.keys() | cb.keys())},
            "exits_a": a.get("processes", []), "exits_b": b.get("processes", []),
            "stage_a": old, "stage_b": new, "progressed": evidence_rank(b, new) > evidence_rank(a, old), "disappeared_signatures": sorted(sa - sb), "new_signatures": sorted(sb - sa), "termination_changed": exits(a) != exits(b) or a["summary"].get("finished_as") != b["summary"].get("finished_as"), "termination_a": a["summary"].get("finished_as"), "termination_b": b["summary"].get("finished_as"), "environment_changed": bool(diff), "environment_a": a.get("environment"), "environment_b": b.get("environment")}


def render_markdown(report: dict, title: str = "YDC diagnostic report") -> str:
    lines = [f"# {title}", "", *summary_lines(report), "", "## Стадии", "",
             "| № | Стадия | Статус |", "|---:|---|---|"]
    if scope := report.get("input"):
        details = [scope["file"], scope["exe"], scope["pid"], *scope.get("ids", [])]
        lines[2:2] = [" · ".join(filter(None, details)), f"Строк в анализе — {report['records_count']}",
                      scope.get("warning", ""), ""]
    lines.extend(f"| {s['number']} | {s['name']} | {s['status']} |" for s in report["stages"])
    if report.get("processes"):
        lines.extend(["", "## Процессы Wine", ""])
    for proc in report.get("processes", []):
        parent = f" ← PID {proc['parent_pid']} (`{proc['created_at']}`)" if proc["parent_pid"] else ""
        identity = proc["pid"] if proc["pid"].startswith("TID ") else "PID " + proc["pid"]
        lines.append(f"### {proc['exe']} · {identity}{parent}")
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
        lines.extend([f"### [{p['kind']}] {p['rule_id']} — {p['cause']}", f"Уверенность: {p['confidence']}; совпадений: {p['count']}.", f"Что попробовать: {p['action']}", f"Строки: {refs}", ""])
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
        lines.extend(["", "## Что нужно для диагностики", "",
                      "Если канал уже включён, он мог не вывести сообщений. Настройки → Диагностика", ""])
        lines.extend(f"- {path}" for path in report["recommended_logs"].values())
    lines.extend(["", "## Неопознанные ошибки", ""])
    if not report["unknown_errors"]:
        lines.append("Неопознанных ошибок нет.")
    for item in report["unknown_errors"]:
        lines.append(f"- `{item['signature']}` — {item['count']} раз; " + ", ".join(f"`{r}`" for r in item["references"]))
    lines.extend(["", "## Окружение", "", "```json", json.dumps(report.get("environment"), ensure_ascii=False, indent=2), "```", ""])
    return "\n".join(lines)


def summary_lines(report):
    result = report["summary"]
    lines = []
    game = report["game"]
    if game:
        duration = game["elapsed_seconds"]
        lifetime = "время неизвестно" if duration is None else (
            ("не менее " if game["incomplete"] else "") + f"{duration} с")
        lines.append(f"{game['exe']} · {lifetime} · {game['finished_as']}")
    elif result["finished_as"] is not None:
        lines.append(f"Завершение — {result['finished_as']}")
    if report["zero_tail"]:
        lines.append(f"Обрыв журнала, нулевых байтов в конце — {report['zero_tail_bytes']}.")
    if not report["guidance"].get("wrong_log"):
        lines.append(f"Стадия — {result['reached_stage']}")
    env = report["environment"] or {}
    fields = [str(env[k]) for k in ("version", "proton", "fex_preset") if env.get(k)]
    if fields:
        lines.append(" · ".join(fields))
    gpu = report["dxvk"]
    details = [gpu[k] for k in ("dxvk", "device", "driver") if gpu.get(k)]
    if details:
        lines.append("DXVK · " + " · ".join(details))
    if result["likely_cause"]:
        lines.append(f"Причина — {result['likely_cause']} ({result['cause_reference']})")
    elif report["panvk"]["faults"]:
        lines.append("Ошибка CSF в графической очереди Mali. Первопричина не установлена.")
    else:
        lines.append("Явной причины нет.")
    if report.get("unreliable"):
        lines.insert(0, "Ненадёжно — ступень отмечена как «наблюдатель».")
    if window := report.get("input", {}).get("logcat_window"):
        lines.append("Logcat · совпадение по времени · " + window)
    if report.get("gpu_events"):
        event = report["gpu_events"][0]
        order = event.get("relative_to_exit", "время относительно выхода неизвестно")
        lines.append(f"Сигнал GPU — {event['message']} ({event['reference']}, {order}).")
        lines.append("Если зависает весь телефон, прекратите тесты с этим драйвером.")
    elif gpu.get("driver_hint") == "PanVK":
        lines.append("Видно предупреждение PanVK. Явных признаков сбоя GPU в журнале нет.")
    lines.extend(panvk.lines(report["panvk"]))
    lines.extend(shaders.lines(report["shaders"]))
    lines.extend(detail_lines(report["progress"]))
    lines.extend(report["guidance"]["notes"])
    lines.extend("→ " + step for step in report["guidance"]["steps"])
    if report["recommended_logs"]:
        labels = {"FEX_SILENTLOG": "журнал FEXCore", "FEX_OUTPUTLOG": "вывод stderr", "logcat": "Logcat"}
        lines.append("Проверьте логирование — " + ", ".join(labels.get(k, k) for k in report["recommended_logs"]))
    for peak in report["storms"]:
        lines.append(f"Шквал {peak['channel']} — всего {peak['total']}, пик {peak['count']} событий за 1 с "
                     f"({peak['start']}–{peak['end']} с), {peak['per_second']}/с")
    for item in [p for p in report["problems"] if p["observation"] and p["rule_id"] not in ("font-missing", "wine-stack-limits", "wine-lock-timeout")][:3]:
        lines.append(f"Наблюдение · {item['rule_id']} × {item['count']}")
    if not any(p["channel"] == "virtual_setup_exception" for p in report["storms"]):
        for item in report["repeated_warnings"]:
            if item["signature"] == "exception outside of stack limits" and (not game or item["pid"] == game["pid"]):
                lines.append(f"Предупреждения о границах стека × {item['count']}")
    for item in report["unknown_errors"][:2] if not report["guidance"].get("wrong_log") else ():
        lines.append(f"Ошибка · {item['signature']} × {item['count']}")
    return lines
