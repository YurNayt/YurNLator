from __future__ import annotations
import argparse
import json
from pathlib import Path
import sys
from .core import analyze_session, compare_reports, render_markdown

from .catalog import DEFAULT_RULES, catalog

def _write(data: dict, fmt: str, out: str | None, title: str) -> None:
    rendered = json.dumps(data, ensure_ascii=False, indent=2) if fmt == "json" else render_markdown(data, title)
    if out:
        Path(out).write_text(rendered + "\n", encoding="utf-8")
    else:
        print(rendered)

def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="ydc", description="Offline diagnostics for Wine + Box64 game launch sessions")
    sub = parser.add_subparsers(dest="command", required=True)
    channels = sub.add_parser("channels", help="find a logging option in YurNLator")
    channels.add_argument("query", nargs="?", default="")
    channels.add_argument("--format", choices=("md", "json"), default="md")
    channels.add_argument("--out")
    analyze = sub.add_parser("analyze", help="analyze one log session directory")
    analyze.add_argument("session", type=Path)
    analyze.add_argument("--format", choices=("md", "json"), default="md")
    analyze.add_argument("--out")
    analyze.add_argument("--rules", type=Path, default=DEFAULT_RULES)
    compare = sub.add_parser("compare", help="compare two analyzed sessions")
    compare.add_argument("session_a", type=Path)
    compare.add_argument("session_b", type=Path)
    compare.add_argument("--format", choices=("md", "json"), default="md")
    compare.add_argument("--out")
    compare.add_argument("--rules", type=Path, default=DEFAULT_RULES)
    args = parser.parse_args(argv)
    try:
        if args.command == "channels":
            result = {k: v for k, v in catalog().items()
                      if args.query.casefold() in f"{k} {v}".casefold()}
            rendered = (json.dumps(result, ensure_ascii=False, indent=2) if args.format == "json"
                        else "\n".join(f"- {k} — {v}" for k, v in result.items()))
            if args.out:
                Path(args.out).write_text(rendered + "\n", encoding="utf-8")
            else:
                print(rendered or "Канал не найден")
        elif args.command == "analyze":
            a = analyze_session(args.session, args.rules)
            _write(a, args.format, args.out, f"YDC report — {args.session.name}")
        else:
            a = analyze_session(args.session_a, args.rules)
            b = analyze_session(args.session_b, args.rules)
            result = compare_reports(a, b)
            if args.format == "json":
                rendered = json.dumps(result, ensure_ascii=False, indent=2)
            else:
                lines = ["# YDC comparison", "", f"- Сессия A: {result['stage_a']}", f"- Сессия B: {result['stage_b']}", f"- Продвинулась дальше: {'да' if result['progressed'] else 'нет'}", f"- Завершение изменилось: {'да' if result['termination_changed'] else 'нет'}", f"- Окружение изменилось: {'да' if result['environment_changed'] else 'нет'}", "", "## Исчезнувшие сигнатуры", ""]
                lines += [f"- {x}" for x in result["disappeared_signatures"]] or ["- нет"]
                lines += ["", "## Новые сигнатуры", ""]
                lines += [f"- {x}" for x in result["new_signatures"]] or ["- нет"]
                rendered = "\n".join(lines)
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
