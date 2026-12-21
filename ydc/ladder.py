"""Offline, per-game logging experiments. No writes to the emulator."""
from __future__ import annotations

import hashlib
import json
import os
import re
from .progress import MILESTONES, WARN, MANUAL, apply_marks, annotate_report
import tempfile
from collections import defaultdict
from datetime import datetime, timezone
from pathlib import Path

from .catalog import DATA, DEFAULT_RULES, catalog
from .core import analyze_session
from .parser import session_files

COMPONENTS = {item["key"]: item["values"] for item in DATA["components"]}
WINE = {key for group in DATA["wine"] for key in group["channels"]}
OUTCOMES = {"success": "Запуск удался", "failure": "Не запустилась", "hang": "Зависание",
            "black": "Чёрный экран", "crash": "Падение", "unknown": "Неизвестно"}


def read_ladder():
    rows = json.loads((DEFAULT_RULES / "ladder.json").read_text(encoding="utf-8"))["rungs"]
    result = {}
    for i, row in enumerate(rows):
        if row["id"] != f"R{i}" or row["base"] and row["base"] not in result:
            raise ValueError("Нарушен порядок ступеней")
        if not set(row["classes"] + row["channels"]) <= WINE:
            raise ValueError("Неизвестный канал Wine")
        for key, value in row["variables"].items():
            if value not in COMPONENTS.get(key, ()):
                raise ValueError(f"Недопустимая настройка {key}={value}")
        result[row["id"]] = row
    if len(result) != 9:
        raise ValueError("Нужны ступени R0–R8")
    return result


RUNGS = read_ladder()


def additions(row):
    return row["classes"] + row["channels"] + list(row["variables"])


def splits(rung):
    row = RUNGS.get(rung)
    if not row or len(additions(row)) < 2:
        return []
    return [rung + "." + key for key in additions(row)]


def settings(rung):
    name, _, only = rung.partition(".")
    if name not in RUNGS or (rung != name and rung not in splits(name)):
        raise ValueError(f"Неизвестная ступень {rung}")
    row = RUNGS[name]
    base = settings(row["base"]) if row["base"] else {}
    for key in additions(row):
        if not only or only == key:
            base[key] = row["variables"].get(key, True)
    return base


def instructions(rung):
    config = settings(rung)
    row = RUNGS[rung.split(".")[0]]
    lines = [f"{rung} · {row['name']} · нагрузка {row['cost']}", row["question"], row["entry"]]
    if rung == "R0":
        return lines + ["Настройки ярлыка → Логи → Выкл", "Результат запишите вручную. Журнал не требуется."]
    paths = catalog()
    lines += ["Настройки ярлыка → Логи → Включить для этой игры",
              "Сбросьте лишние настройки компонентов. Остальные переключатели выключите.",
              "Пути из «Настройки → Диагностика» приведены для ориентира. Настройте их в ярлыке."]
    lines.append("Отладка Wine — " + ("вкл" if WINE.intersection(config) else "выкл"))
    for key, value in config.items():
        if key == "LOGCAT_LEVEL":
            lines.append("Системные логи эмулятора (Logcat) → Включено")
        if key == "FEX_SILENTLOG":
            value = "Включено"
        lines.append(paths[key] + ("" if key in WINE else " → " + value))
    if rung == "R1":
        lines.append("Оставьте выключенными Wine, Box64 и Logcat. Компоненты по умолчанию.")
    return lines


def infer(report):
    """Match observed trace channels, not messages from global warn/err selectors."""
    coverage = report["log_coverage"]
    traces = set(coverage["traces"])
    groups = []
    if report.get("panvk", {}).get("enabled") or report.get("panvk", {}).get("processes"):
        return []  # Custom memory diagnostics do not imply a standard rung.
    for rung, keys in (("R4", {"module", "loaddll"}),
                       ("R5", {"vulkan", "d3d11", "d3d12", "dxgi"}),
                       ("R6", {"seh", "virtual"})):
        if traces & keys:
            groups.append(rung)
    if coverage["fex_output"]:
        groups.append("R7")
    if coverage["all"].get("logcat"):
        groups.append("R8")
    if not groups and report["dxvk"].get("dxvk"):
        groups.append("R5")
    if not groups and ("process" in traces or coverage["all"].get("pid") or coverage["all"].get("timestamp")):
        groups.append("R3")
    if not groups and coverage["levels"] == ["err"]:
        groups.append("R2")
    if not groups and not coverage["levels"] and (report["environment"] or {}).get("version"):
        groups.append("R1")
    return groups


def config_hash(env, driver=None):
    excluded = set(COMPONENTS) | {"WINEDEBUG", "PANVK_MEM_LOG", "PANVK_MEM_LOG_MS", "session_id", "timestamp", "config_hash"}
    def clean(value):
        if isinstance(value, dict):
            return {k: clean(v) for k, v in value.items() if k not in excluded}
        if isinstance(value, list):
            return [clean(v) for v in value]
        return value
    profile = clean(env)
    for field in ("container_variables", "shortcut_variables"):
        if not profile.get(field):
            profile.pop(field, None)
    if driver:
        profile["driver"] = driver
    return hashlib.sha256(json.dumps(profile, sort_keys=True, ensure_ascii=False).encode()).hexdigest()


def fingerprint(path):
    digest = hashlib.sha256()
    files = [path] if path.is_file() else [p for _, p in session_files(path)]
    for file in files:
        with file.open("rb") as stream:
            for chunk in iter(lambda: stream.read(1024 * 1024), b""):
                digest.update(chunk)
    return digest.hexdigest()


def game_name(name):
    return name.strip().casefold().removesuffix(".exe")


def outcome(report):
    if not report:
        return dict(stage=None, seconds=None, termination=None, result="unknown")
    game = report.get("game") or {}
    stage = report["summary"]["reached_stage"]
    gpu = report["dxvk"]
    graphics = None
    if gpu.get("device"):
        graphics = "DXVK обнаружил адаптер"
    elif gpu.get("dxvk"):
        graphics = "DXVK запущен"
    if graphics and not any(s["status"] == "пройдена" for s in report["stages"][4:]):
        stage = graphics
    end = report["summary"]["finished_as"]
    result = "unknown"
    if report["stages"][5]["status"] == "пройдена":
        result = "success"
    elif str(end).startswith("падение") or report["summary"]["cause_rule"] in (
            "missing-dll", "dll-load-failed", "dxvk-init-failed", "vkd3d-init-failed",
            "box64-sigill", "box64-sigsegv", "seh-exception", "wine-fatal-exit"):
        result = "failure"
    return dict(stage=stage, seconds=game.get("elapsed_seconds"), lower_bound=game.get("incomplete"),
                session_mark=report.get("last_mark_seconds"), termination=end, result=result)


def default_path():
    root = Path("/sdcard/Download/YDC") if Path("/sdcard/Download").is_dir() else Path.home() / ".ydc"
    return Path(os.environ.get("YDC_HOME", root)) / "experiments.json"


def groups(rows, game=None):
    result = defaultdict(list)
    for row in rows:
        if not game or game_name(game) == game_name(row["game"]):
            result[(game_name(row["game"]), row["build"], row["env_hash"])].append(row)
    return result


def update_marks(row, marks):
    if not marks:
        return
    if marks.get("game_error") and not re.fullmatch(r"[a-zA-Z0-9_.-]{1,64}", marks["game_error"]):
        raise ValueError("Укажите код ошибки длиной до 64 символов")
    if marks.get("milestone") and marks["milestone"] not in MILESTONES:
        raise ValueError("Неизвестный этап")
    if marks.get("warn") and marks["warn"] not in WARN:
        raise ValueError("Неизвестное состояние WARN")
    row.setdefault("marks", {}).update(marks)


def progress_of(row):
    observed = row.get("progress", {})
    p = {**observed, "milestones": dict(observed.get("milestones", {}))}
    apply_marks(p, row.get("marks", {}))
    return p


def stage_counts(rows):
    counts = {}
    for row in rows:
        p = progress_of(row)
        key = (row["rung"] or "+".join(row["candidates"]) or "?", p.get("warn", "unknown"))
        group = counts.setdefault(key, {"total": 0, **dict.fromkeys(MILESTONES, 0)})
        group["total"] += 1
        for stage in MILESTONES:
            if p["milestones"].get(stage):
                group[stage] += 1
    return counts


def stats(rows, n=3):
    if n < 1:
        raise ValueError("N должно быть положительным")
    table = {}
    for rung in list(RUNGS) + sorted({r["rung"] for r in rows if r["rung"] and "." in r["rung"]}):
        samples = [r for r in rows if r["rung"] == rung]
        known = [r for r in samples if r["outcome"]["result"] != "unknown"][-n:]
        ok = sum(r["outcome"]["result"] == "success" for r in known)
        base = table.get("R0", {})
        observer = (len(known) == n and base.get("known") == n and
                    3 * abs(ok - base["ok"]) >= 2 * n)
        table[rung] = dict(total=len(samples), known=len(known), ok=ok, observer=observer,
                           estimated=any(r["inferred"] for r in known))
    return table


def status(rows, n=3):
    lines = ["Ступень · всего · успехи · доля"]
    for key, values in stats(rows, n).items():
        ok, count = values["ok"], values["known"]
        rate = f"{ok/count:.0%}" if count else "—"
        note = " · наблюдатель · ненадёжно" if values["observer"] else ""
        if values["estimated"]:
            note += " · оценка"
        lines.append(f"{key} · {values['total']} · {ok}/{count} · {rate}{note}")
    unknown = sum(not r["rung"] or r["outcome"]["result"] == "unknown" for r in rows)
    if unknown:
        lines.append(f"Вне расчёта из-за неизвестной ступени или исхода — {unknown}")
    lines.append(f"Для сравнения берутся последние {n} определённых исходов на каждой ступени.")
    if rows:
        lines.append("Все запуски · этапы (подтверждено / нет данных)")
        for (rung, warn), counts in stage_counts(rows).items():
            lines.append(f"{rung} · общий WARN {WARN[warn]} · всего {counts['total']}")
            lines.extend(f"  {title} {counts[key]}/{counts['total']-counts[key]}"
                         for key, title in MILESTONES.items())
    return lines


def plan(rows, n=3):
    table = stats(rows, n)
    if any(row["gpu_risk"] for row in rows):
        return ["Пауза — есть признаки сбоя GPU или зависания устройства.",
                "Не повторяйте опасный запуск ради статистики. Проверьте историю конфликтов и время сбоя.",
                "Для другого драйвера начните отдельную серию с R0."]
    disabled = set()
    notes = []
    if any(progress_of(r).get("warn") == "on" for r in rows):
        notes.append("Для сравнения этапов оставьте общий WARN выключенным. Используйте отдельные каналы.")
    for rung, row in RUNGS.items():
        if row["base"] in disabled:
            disabled.add(rung)
            continue
        if rung == "R7" and rows and rows[-1].get("translator") == "other":
            continue
        sample = table[rung]
        if sample["observer"]:
            disabled.add(rung)
            notes.append(f"{rung} — наблюдатель. Выводы по трассам ненадёжны.")
            for sub in splits(rung):
                if table.get(sub, {}).get("known", 0) < n:
                    return notes + ["Разбиение по одному параметру от базы " + row["base"]] + instructions(sub)
            continue
        if sample["known"] < n:
            return notes + [f"Следующий запуск {sample['known']+1} из {n}"] + instructions(rung)
    return notes + ["Проверки доступных ступеней завершены."]


def describe(row):
    o = row["outcome"]
    rung = row["rung"] or "неизвестна"
    if row["inferred"]:
        rung += " (оценка)"
    seconds = o["seconds"]
    duration = "нет времени" if seconds is None else f"{'≥' if o.get('lower_bound') else ''}{seconds} с"
    mark = f" · сессия +{o['session_mark']} с" if o.get("session_mark") is not None else ""
    p = progress_of(row)
    notes = [MILESTONES[key] for key in MILESTONES if p["milestones"].get(key)]
    if p.get("warn"):
        notes.append("WARN " + WARN[p["warn"]])
    if p.get("user_error"):
        notes.append(p["user_error"])
    termination = MANUAL if p.get("manual_close") else o["termination"]
    return (f"{row['id']} · {rung} · {OUTCOMES[o['result']]} · {o['stage'] or '—'} · "
            f"{duration}{mark} · {termination if termination is not None else '—'}"
            + "".join(" · " + note for note in notes)
            + (" · GPU" if row["gpu_risk"] else "") + (" · ненадёжно" if row.get("unreliable") else ""))


class Journal:
    def __init__(self, path=None):
        self.path = Path(path) if path else default_path()
        self.original = self.path.read_bytes() if self.path.is_file() else None
        self.rows = json.loads(self.original) if self.original is not None else []
        required = {"id", "game", "build", "env_hash", "outcome", "rung", "log", "digest", "gpu_risk",
                    "inferred", "candidates", "cause", "driver", "preset"}
        if not isinstance(self.rows, list) or not all(
                isinstance(r, dict) and required <= r.keys() and isinstance(r["outcome"], dict)
                and r["outcome"].get("result") in OUTCOMES for r in self.rows):
            raise ValueError("Неверный формат experiments.json")

    def save(self, n, changed):
        for series in groups(self.rows).values():
            if changed not in series:
                continue
            table = stats(series, n)
            for row in series:
                row["unreliable"] = table.get(row["rung"], {}).get("observer", False)
        data = json.dumps(self.rows, ensure_ascii=False, indent=2).encode()
        self.path.parent.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(dir=self.path.parent) as tmp:
            new = Path(tmp) / "experiments.json"
            new.write_bytes(data)
            current = self.path.read_bytes() if self.path.is_file() else None
            if current != self.original:
                raise ValueError("Журнал изменился параллельно. Откройте его заново.")
            if current:
                backup = Path(tmp) / "backup"
                backup.write_bytes(current)
                backup.replace(self.path.with_suffix(".json.bak"))
            new.replace(self.path)
        self.original = data

    def add(self, path=None, *, report=None, game=None, rung=None, result=None, template=None,
            driver=None, gpu=None, gpu_risk=False, n=3, reference=None, marks=None):
        if n < 1:
            raise ValueError("N должно быть положительным")
        if path:
            path = Path(path).resolve()
            if path == self.path.resolve():
                raise ValueError("Журнал экспериментов нельзя использовать как лог запуска")
            report = report or analyze_session(path, DEFAULT_RULES)
        elif not rung or not game or not result:
            raise ValueError("Без журнала укажите --game, --rung и --result")
        digest = fingerprint(path) if path else None
        if digest and any(r["digest"] == digest for r in self.rows):
            raise ValueError("Этот запуск уже зарегистрирован. Используйте подтверждение результата.")
        guessed = infer(report) if report else []
        explicit = bool(rung)
        if not rung and len(guessed) == 1:
            rung = guessed[0]
        if rung:
            settings(rung)
        if report:
            game = game or (report["game"] or {}).get("exe") or report["dxvk"].get("game")
        if not game or not game_name(game):
            raise ValueError("Игра не распознана. Укажите --game")
        profile = report or template or {}
        env = profile.get("environment") or {}
        dxvk = profile.get("dxvk") or {}
        driver = driver or env.get("driver") or dxvk.get("driver") or dxvk.get("driver_hint")
        build = env.get("version") or "неизвестна"
        detected = env.get("gpu") or dxvk.get("device")
        if gpu and detected and gpu != detected:
            raise ValueError("GPU отличается от указанного в журнале")
        if gpu or detected:
            env = dict(env, gpu=gpu or detected)
        signature = config_hash(env, driver)
        out = outcome(report)
        if result:
            if result not in OUTCOMES:
                raise ValueError("Неверный результат")
            out["result"] = result
        row = dict(id=len(self.rows)+1, date=datetime.now(timezone.utc).isoformat(),
                   game=game, build=build, env_hash=signature, driver=driver, gpu=env.get("gpu"),
                   preset=env.get("fex_preset"), translator="fex" if env.get("fex_version") else ("other" if env.get("box64_version") else None),
                   rung=rung, inferred=not explicit, candidates=guessed, outcome=out,
                   manual_result=bool(result), log=str(path) if path else None, digest=digest,
                   gpu_risk=bool(gpu_risk or (report and report["gpu_events"])),
                   gpu_refs=[event["reference"] for event in (report or {}).get("gpu_events", [])],
                   cause=(report or {}).get("summary", {}).get("likely_cause"))
        if reference and not report:
            for field in ("game", "build", "env_hash", "driver", "preset", "translator", "gpu"):
                row[field] = reference.get(field)
        row["traces"] = report["log_coverage"]["traces"] if report else []
        if not report and result == "crash":
            out["termination"] = "падение"
        row["progress"] = report["progress"] if report else {}
        update_marks(row, marks)
        self.rows.append(row)
        self.save(n, row)
        return row

    def confirm(self, number, result, rung, n=3, marks=None, gpu_risk=False):
        row = next((r for r in self.rows if r["id"] == number), None)
        if not row:
            raise ValueError("Запуск не найден")
        if rung:
            settings(rung)
            row.update(rung=rung, inferred=False)
        if result:
            if result not in OUTCOMES:
                raise ValueError("Неверный результат")
            row["outcome"]["result"] = result
            row["manual_result"] = True
        update_marks(row, marks)
        row["gpu_risk"] |= gpu_risk
        self.save(n, row)
        return row


def series_label(row):
    return " · ".join([row["game"], row["build"], row["preset"] or "—", str(row.get("gpu") or "GPU неизвестен"),
                       row["driver"] or "драйвер неизвестен", row["env_hash"][:10]])


def annotate(path, report):
    """Only mark registered content. A replaced file can have the same name."""
    try:
        if not default_path().is_file():
            return
        rows = Journal().rows
        if any(r["digest"] and (r.get("marks") or r["gpu_risk"] or r.get("unreliable")) for r in rows):
            digest = fingerprint(path)
            for row in rows:
                if row["digest"] == digest:
                    report["unreliable"] = row.get("unreliable", False)
                    annotate_report(report, row)
                    break
    except (OSError, ValueError, KeyError, TypeError):
        report["guidance"]["notes"].append("Не удалось проверить журнал экспериментов.")


def add_commands(sub):
    parser = sub.add_parser("ladder", help="Лестница логирования")
    actions = parser.add_subparsers(dest="action", required=True)
    for name in ("plan", "add", "status", "confirm"):
        command = actions.add_parser(name)
        command.add_argument("-n", "--n", type=int, default=3, help="Запусков на ступень")
        command.add_argument("--journal", type=Path, help="Путь к experiments.json")
        if name in ("status", "plan"):
            command.add_argument("game", **({"nargs": "?"} if name == "status" else {}))
            command.add_argument("--series", help="Первые символы хеша из status")
        else:
            command.add_argument("--result", choices=OUTCOMES)
            command.add_argument("--rung", help="Например R3 или R6.seh")
            command.add_argument("--milestone", choices=MILESTONES, help="Достигнутый этап")
            command.add_argument("--warn", choices=WARN, help="Общий класс WARN")
            command.add_argument("--manual-close", action="store_true", help="Контейнер закрыт вручную")
            command.add_argument("--game-error", help="Код из окна игры")
        if name == "add":
            command.add_argument("log", nargs="?", type=Path)
            command.add_argument("--game")
            command.add_argument("--driver")
            command.add_argument("--gpu", help="Модель GPU, если её нет в журнале")
            command.add_argument("--env-from", type=Path, help="Образец окружения для запуска без записи")
            command.add_argument("--gpu-risk", action="store_true", help="Завис телефон или был сбой GPU")
        if name == "confirm":
            command.add_argument("--gpu-risk", action="store_true")
            command.add_argument("number", type=int)


def execute(args):
    journal = Journal(args.journal)
    if args.n < 1:
        raise ValueError("N должно быть положительным")
    marks = {key: getattr(args, key) for key in ("milestone", "warn", "manual_close", "game_error")
             if getattr(args, key, None)}
    if args.action == "add":
        if args.env_from and args.log:
            raise ValueError("--env-from нужен для ручной записи без файла")
        template = analyze_session(args.env_from, DEFAULT_RULES) if args.env_from else None
        row = journal.add(args.log, game=args.game, rung=args.rung, result=args.result,
                          template=template, marks=marks, driver=args.driver, gpu=args.gpu, gpu_risk=args.gpu_risk, n=args.n)
        print(series_label(row))
        print(describe(row))
        if not row["rung"] or row["inferred"] or row["outcome"]["result"] == "unknown":
            print("Возможные ступени — " + (", ".join(row["candidates"]) or "не определены"))
            print(f"Уточнить — ydc ladder confirm {row['id']} с параметрами --rung (R0–R8) и --result (success, failure или unknown)")
        if row["gpu_risk"]:
            print("Пауза — проверьте сбой GPU перед продолжением.")
    elif args.action == "confirm":
        if not (args.result or args.rung or marks or args.gpu_risk):
            raise ValueError("Укажите --rung или --result")
        print(describe(journal.confirm(args.number, args.result, args.rung, args.n, marks, args.gpu_risk)))
    else:
        series = [runs for (_, _, signature), runs in groups(journal.rows, args.game).items()
                  if not args.series or signature.startswith(args.series)]
        if not series:
            if args.series:
                raise ValueError("Серия не найдена")
            print(args.game or "Журнал пока пуст")
            print("\n".join(plan([], args.n) if args.action == "plan" else status([], args.n)))
        for runs in series:
            print(series_label(runs[-1]))
            print("\n".join(plan(runs, args.n) if args.action == "plan" else status(runs, args.n)))
    return 0
