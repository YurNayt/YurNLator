"""Keyboard interface for small terminals. The analysis core has no UI dependencies."""
from __future__ import annotations

import curses
import json
import textwrap
from datetime import datetime
from pathlib import Path

from .ladder import annotate
from .ladder_menu import Experiments
from .guidance import diagnostic_text
from .catalog import DEFAULT_RULES, catalog
from .cli import pick_file, render_comparison
from .core import analyze_session, compare_reports, render_markdown, summary_lines

DOWNLOAD = Path("/sdcard/Download")
LOGS = Path("/sdcard/YurNLator/logs")
BACK = (curses.KEY_LEFT, curses.KEY_BACKSPACE, 8, 127, 27, ord("q"))
OPEN = (curses.KEY_RIGHT, curses.KEY_ENTER, 10, 13)
ARROWS = {ord(c): k for c, k in zip("ABCD", (curses.KEY_UP, curses.KEY_DOWN,
                                             curses.KEY_RIGHT, curses.KEY_LEFT))}


def read_key(screen):
    key = screen.getch()
    if key != 27:
        return key
    # Some phone keyboards send normal-mode arrows even in keypad mode.
    screen.timeout(40)
    try:
        if screen.getch() in (ord("["), ord("O")):
            return ARROWS.get(screen.getch(), -1)
        return key
    finally:
        screen.timeout(-1)


def files(folder):
    entries = []
    for path in folder.iterdir():
        if path.suffix.lower() not in (".log", ".txt") or not path.is_file():
            continue
        stat = path.stat()
        if stat.st_size:
            entries.append((stat.st_mtime, path, stat.st_size))
    return sorted(entries, reverse=True)


def save_report(directory, content, extension):
    directory.mkdir(parents=True, exist_ok=True)
    name = datetime.now().strftime("YDC-%Y%m%d-%H%M%S-%f")
    path = directory / f"{name}.{extension}"
    with path.open("x", encoding="utf-8") as output:
        output.write(content + "\n")
    return path


def clean(text):
    return "".join(c if c.isprintable() else " " for c in str(text))


class Menu:
    def __init__(self, screen, folder):
        self.screen = screen
        self.folder = folder
        self.accent = curses.A_BOLD
        if curses.has_colors():
            try:
                curses.use_default_colors()
                curses.init_pair(1, curses.COLOR_CYAN, -1)
                self.accent |= curses.color_pair(1)
            except curses.error:
                pass

    def line(self, y, text, style=0):
        height, width = self.screen.getmaxyx()
        if not 0 <= y < height or width < 3:
            return
        text = clean(text)
        if len(text) > width - 2:
            text = text[:width-3] + "…"
        try:
            self.screen.addstr(y, 1, text, style)
        except curses.error:
            pass  # The user can rotate the screen during a redraw.

    def frame(self, title, caption, keys):
        self.screen.erase()
        height, width = self.screen.getmaxyx()
        self.line(0, "YDC  /  " + title, self.accent)
        self.line(1, caption, curses.A_DIM)
        self.line(height - 1, keys, self.accent)
        return max(1, height - 5), max(8, width - 2)

    def choose(self, title, options, caption="", position=0, details=None):
        if not options:
            raise ValueError("Список пуст")
        while True:
            size, _ = self.frame(title, caption, "↑↓ Выбор  → Открыть  ← Назад")
            top = max(0, min(position - size // 2, len(options) - size))
            for i in range(top, min(top + size, len(options))):
                selected = position == i
                self.line(2 + i - top, ("› " if selected else "  ") + options[i],
                          curses.A_REVERSE | curses.A_BOLD if selected else 0)
            footer = f"{position + 1}/{len(options)}"
            if details:
                footer += "  " + details[position]
            self.line(size + 2, footer)
            key = read_key(self.screen)
            if key in BACK:
                return None
            if key in OPEN:
                return position
            if key in (curses.KEY_UP, curses.KEY_DOWN):
                position = (position + (1 if key == curses.KEY_DOWN else -1)) % len(options)
            if key in (curses.KEY_PPAGE, curses.KEY_NPAGE):
                position = min(len(options)-1, max(0, position + (size if key == curses.KEY_NPAGE else -size)))

    def view(self, title, text, actions=False):
        offset = 0
        width = None
        while True:
            size, current = self.frame(title, "", "↑↓ Строки  ← Назад" + ("  → Меню" if actions else ""))
            if current != width:
                width = current
                lines = [part for line in text.splitlines()
                         for part in (textwrap.wrap(clean(line), width, break_on_hyphens=False) or [""])]
            offset = min(max(0, offset), max(0, len(lines) - size))
            self.line(1, f"{offset + 1}–{min(offset+size, len(lines))} / {len(lines)}", curses.A_DIM)
            for i, line in enumerate(lines[offset:offset+size]):
                self.line(i + 2, line, curses.A_BOLD if line.startswith("#") else 0)
            self.line(size + 2, "PgUp / PgDn · Листать" if len(lines) > size else "", curses.A_DIM)
            key = read_key(self.screen)
            if key in BACK:
                return False
            if key in OPEN:
                return actions
            offset += {curses.KEY_DOWN: 1, curses.KEY_UP: -1,
                       curses.KEY_NPAGE: size, curses.KEY_PPAGE: -size}.get(key, 0)

    def select_log(self, title, exclude=None):
        while True:
            entries = [item for item in files(self.folder) if item[1] != exclude]
            labels = [p.name for _, p, _ in entries]
            details = [f"{datetime.fromtimestamp(t):%d.%m %H:%M} · {n/1048576:.2f} МБ" for t, _, n in entries]
            labels.append("Другая папка…")
            details.append("↑ от первой строки")
            index = self.choose(title, labels, str(self.folder), details=details)
            if index is None:
                return None
            if index < len(entries):
                return entries[index][1]
            self.select_folder()

    def select_folder(self):
        roots = list(dict.fromkeys([LOGS, DOWNLOAD / "Telegram", DOWNLOAD, Path.cwd(), self.folder]))
        index = self.choose("Папка журналов", [str(p) for p in roots], "Быстрый доступ")
        if index is None:
            return
        path = roots[index]
        while True:
            dirs = sorted((p for p in path.iterdir() if p.is_dir() and not p.name.startswith(".")),
                          key=lambda p: p.name.casefold())
            index = self.choose("Выбор папки", ["Выбрать эту папку", ".."] + [p.name for p in dirs], str(path))
            if index is None:
                return
            if index == 0:
                self.folder = path
                return
            path = path.parent if index == 1 else dirs[index-2]

    def report(self, paths):
        reports = []
        for i, path in enumerate(paths, 1):
            self.frame(f"Анализ {i}/{len(paths)}", path.name, "Ctrl+C · Прервать")
            self.line(3, "Читаю журнал…", self.accent)
            self.screen.refresh()
            reports.append(analyze_session(path, DEFAULT_RULES))
            annotate(path, reports[-1])
        if len(paths) == 1:
            data = reports[0]
            title = paths[0].name
            summary = "\n".join(summary_lines(data))
            def full():
                return render_markdown(data, title)
        else:
            data = compare_reports(*reports)
            title = "Сравнение"
            names = f"A · {paths[0].name}\nB · {paths[1].name}\n"
            summary = names + render_comparison(*reports, data)
            def full():
                return names + render_comparison(*reports, data, True)
        while self.view(title, summary, actions=True):
            action = self.choose("Отчёт", ["Подробности", "Сохранить Markdown", "Сохранить JSON", "Что нужно для диагностики"], title)
            if action is None:
                continue
            if action == 0:
                self.view(title, full())
            elif action == 3:
                guidance = "\n\n".join(f"{path.name}\n{diagnostic_text(report)}"
                                       for path, report in zip(paths, reports))
                self.view("Диагностика", guidance)
            else:
                content = full() if action == 1 else json.dumps(data, ensure_ascii=False, indent=2)
                root = DOWNLOAD if DOWNLOAD.is_dir() else Path.cwd()
                saved = save_report(root / "YDC", content, "md" if action == 1 else "json")
                self.view("Сохранено", str(saved))

    def channels(self):
        groups = {}
        for name, path in sorted(catalog().items()):
            group = path.rsplit(" → ", 1)[0].removeprefix("Отладка Wine → Каналы отладки Wine → ")
            groups.setdefault(group, {})[name] = path
        titles = sorted(groups)
        group_index = 0
        while True:
            group_index = self.choose("Каналы", titles, "Группа логирования", group_index)
            if group_index is None:
                return
            group = titles[group_index]
            names = list(groups[group])
            index = 0
            while True:
                index = self.choose("Каналы", names, group, index)
                if index is None:
                    break
                self.view(names[index], groups[group][names[index]])

    def main(self):
        options = ["Последний запуск", "Выбрать журнал", "Сравнить два запуска",
                   "Лестница логирования", "Изменить папку", "Анализ папки сессии", "Каналы логирования", "Выход"]
        position = 0
        while True:
            position = self.choose("Диагностика", options, str(self.folder), position)
            if position in (None, 7):
                return
            try:
                if position == 0:
                    self.report([pick_file(self.folder, "", True)])
                elif position == 1:
                    if log := self.select_log("Журнал запуска"):
                        self.report([log])
                elif position == 2:
                    if first := self.select_log("A · До изменения"):
                        if second := self.select_log("B · После изменения", first):
                            self.report([first, second])
                elif position == 3:
                    Experiments(self).main()
                elif position == 4:
                    self.select_folder()
                elif position == 5:
                    self.report([self.folder])
                else:
                    self.channels()
            except (OSError, ValueError) as exc:
                self.view("Не удалось открыть", str(exc))
            except KeyboardInterrupt:
                continue


def run(folder):
    def start(screen):
        curses.set_escdelay(70)
        try:
            curses.curs_set(0)
        except curses.error:
            pass
        default = next((p for p in (LOGS, DOWNLOAD, Path.cwd()) if p.is_dir()), Path.cwd())
        Menu(screen, folder or default).main()
    try:
        curses.wrapper(start)
    except KeyboardInterrupt:
        pass
    except curses.error as exc:
        raise ValueError(f"Терминал не поддерживает меню ({exc})") from exc
    return 0
