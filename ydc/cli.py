from __future__ import annotations
import argparse
import json
from pathlib import Path
import sys
from .core import analyze_file, analyze_session, compare_reports, render_markdown, summary_lines

from . import ladder
from .parser import PANVK_FILE
from .catalog import DEFAULT_RULES, catalog

def _write(data: dict, fmt: str, out: str | None, title: str, full: bool) -> None:
    if fmt == "json":
        rendered = json.dumps(data, ensure_ascii=False, indent=2)
    elif full:
        rendered = render_markdown(data, title)
    else:
        rendered = "\n".join([title, *summary_lines(data)])
    if out:
        Path(out).write_text(rendered + "\n", encoding="utf-8")
    else:
        print(rendered)

def pick_file(folder: Path, query: str, latest=False) -> Path:
    paths = sorted((p for p in folder.iterdir()
                    if p.is_file() and p.suffix.lower() in (".txt", ".log")
                    and (not latest or (p.stat().st_size and not p.name.lower().startswith("logcat")
                                        and not p.name.lower().endswith(("shaders.log", "replay.log")) and not PANVK_FILE.fullmatch(p.name) and p.name.lower() != "panvk.log"))
                    and query.casefold() in p.name.casefold()),
                   key=lambda p: p.stat().st_mtime, reverse=True)
    if not paths:
        raise ValueError(f"В {folder} нет подходящих файлов .txt или .log")
    if latest:
        return paths[0]
    for number, path in enumerate(paths, 1):
        print(f"{number}. {path.name} ({path.stat().st_size / 1048576:.1f} МБ)", file=sys.stderr)
    print("Номер журнала → ", end="", file=sys.stderr, flush=True)
    choice = sys.stdin.readline().strip()
    if not choice.isdecimal() or not 1 <= int(choice) <= len(paths):
        raise ValueError("Нужно выбрать один номер из списка")
    return paths[int(choice) - 1]


def render_comparison(a, b, result, full=False):
    lines = ["# YDC comparison", "", f"- Сессия A: {result['stage_a']}", f"- Сессия B: {result['stage_b']}", f"- Продвинулась дальше: {'да' if result['progressed'] else 'нет'}", f"- Завершение изменилось: {'да' if result['termination_changed'] else 'нет'}", f"- Окружение изменилось: {'да' if result['environment_changed'] else 'нет'}"]
    lines.extend("- " + note for note in result["progress_notes"])
    for side, report in (("A", a), ("B", b)):
        lines.extend(f"- {side} · {line}" for line in summary_lines(report))
    for key, (x, y) in result["environment_diff"].items():
        lines.append(f"- {key} · {x if x is not None else '—'} → {y if y is not None else '—'}")
    if full:
        for side in ("a", "b"):
            for proc in result["exits_" + side]:
                lines.append(f"- {side.upper()} · {proc['exe']} · код {proc.get('exit_code', '—')} · {proc.get('elapsed_seconds', '—')} с")
        lines += ["", "## Совпадения по правилам (A → B)", ""]
        lines += [f"- {key} — {x} → {y}" for key, (x, y) in result["counts"].items()]
        lines += ["", "## Исчезнувшие сигнатуры", ""]
        lines += [f"- {x}" for x in result["disappeared_signatures"]] or ["- нет"]
        lines += ["", "## Новые сигнатуры", ""]
        lines += [f"- {x}" for x in result["new_signatures"]] or ["- нет"]
    return "\n".join(lines)


def main(argv: list[str] | None = None) -> int:
    if argv is None:
        argv = sys.argv[1:]
    if not argv:
        argv = ["menu"] if sys.stdin.isatty() and sys.stdout.isatty() else ["--help"]
    parser = argparse.ArgumentParser(prog="ydc", description="Offline diagnostics for Wine + Box64 game launch sessions")
    sub = parser.add_subparsers(dest="command", required=True)
    ladder.add_commands(sub)
    menu = sub.add_parser("menu", help="Интерактивное меню со стрелками")
    menu.add_argument("folder", type=Path, nargs="?", help="Начальная папка журналов")
    channels = sub.add_parser("channels", help="find a logging option in YurNLator")
    channels.add_argument("query", nargs="?", default="")
    channels.add_argument("--format", choices=("md", "json"), default="md")
    channels.add_argument("--out")
    analyze = sub.add_parser("analyze", help="Один файл или папка сессии")
    analyze.add_argument("session", type=Path)
    pick = sub.add_parser("pick", help="Выбор одного файла по номеру")
    last = sub.add_parser("last", help="Последний журнал запуска")
    for command in (pick, last):
        command.add_argument("folder", type=Path, nargs="?", default=Path("/sdcard/YurNLator/logs"))
        command.add_argument("--name", default="", help="Часть имени файла")
    for command in (analyze, pick, last):
        command.add_argument("--full", action="store_true", help="Подробный отчёт")
        command.add_argument("--format", choices=("md", "json"), default="md")
        command.add_argument("--out")
        command.add_argument("--rules", type=Path, default=DEFAULT_RULES)
        command.add_argument("--source", choices=("auto", "wine", "box64", "logcat", "dxvk", "vkd3d", "panvk", "shaders", "replay"), default="auto")
        filters = command.add_mutually_exclusive_group()
        filters.add_argument("--exe", help="Имя программы Wine, например Launcher.exe")
        command.add_argument("--only-exe", action="store_true", help="Исключить дочерние процессы при --exe")
        filters.add_argument("--pid", help="PID как в журнале, по умолчанию Wine")
    compare = sub.add_parser("compare", help="compare two analyzed sessions")
    compare.add_argument("--full", action="store_true")
    compare.add_argument("session_a", type=Path)
    compare.add_argument("session_b", type=Path)
    compare.add_argument("--format", choices=("md", "json"), default="md")
    compare.add_argument("--exe", help="Одна программа Wine в двух файлах")
    compare.add_argument("--only-exe", action="store_true")
    compare.add_argument("--out")
    compare.add_argument("--rules", type=Path, default=DEFAULT_RULES)
    args = parser.parse_args(argv)
    try:
        if args.command == "ladder":
            return ladder.execute(args)
        if args.command == "menu":
            if not (sys.stdin.isatty() and sys.stdout.isatty()):
                raise ValueError("Для меню нужен интерактивный терминал")
            try:
                from .menu import run
            except ImportError as exc:
                raise ValueError(f"Для меню нужен модуль curses ({exc})") from exc
            return run(args.folder)
        if args.command == "channels":
            result = {k: v for k, v in catalog().items()
                      if args.query.casefold() in f"{k} {v}".casefold()}
            rendered = (json.dumps(result, ensure_ascii=False, indent=2) if args.format == "json"
                        else "\n".join(f"- {k} — {v}" for k, v in result.items()))
            if args.out:
                Path(args.out).write_text(rendered + "\n", encoding="utf-8")
            else:
                print(rendered or "Канал не найден")
        elif args.command in ("analyze", "pick", "last"):
            path = args.session if args.command == "analyze" else pick_file(args.folder, args.name, args.command == "last")
            if path.is_file():
                if args.out and Path(args.out).exists() and path.samefile(args.out):
                    raise ValueError("Отчёт не может заменить исходный файл")
                a = analyze_file(path, args.rules, source=args.source, exe=args.exe, pid=args.pid, only_exe=args.only_exe)
            elif args.only_exe or args.exe or args.pid or args.source != "auto":
                raise ValueError("Для фильтра нужен отдельный файл")
            else:
                a = analyze_session(path, args.rules)
            ladder.annotate(path, a)
            _write(a, args.format, args.out, f"YDC report — {path.name}", args.full)
        else:
            if args.out and Path(args.out).resolve() in (args.session_a.resolve(), args.session_b.resolve()):
                raise ValueError("Отчёт не может заменить исходный файл")
            def analyze(path):
                if args.exe or args.only_exe:
                    return analyze_file(path, args.rules, exe=args.exe, only_exe=args.only_exe)
                return analyze_session(path, args.rules)
            a, b = analyze(args.session_a), analyze(args.session_b)
            ladder.annotate(args.session_a, a)
            ladder.annotate(args.session_b, b)
            result = compare_reports(a, b)
            if args.format == "json":
                rendered = json.dumps(result, ensure_ascii=False, indent=2)
            else:
                rendered = render_comparison(a, b, result, args.full)
            if args.out:
                Path(args.out).write_text(rendered + "\n", encoding="utf-8")
            else:
                print(rendered)
        return 0
    except (OSError, ValueError, json.JSONDecodeError) as exc:
        print(f"ydc: {exc}", file=sys.stderr)
        return 2

if __name__ == "__main__":
    raise SystemExit(main())
