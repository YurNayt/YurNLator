"""Arrow-key experiment workflow, sharing the CLI journal."""
import curses
from pathlib import Path

from . import ladder
from .catalog import DEFAULT_RULES
from .core import analyze_session


class Experiments:
    def __init__(self, menu):
        self.menu = menu
        self.n = 3

    def choose_series(self, journal):
        series = list(ladder.groups(journal.rows).values())
        if not series:
            return []
        labels = [r[-1]["game"] + " · " + (r[-1]["preset"] or "—") for r in series]
        details = [r[-1]["build"] + " · " + r[-1]["env_hash"][:10] for r in series]
        index = self.menu.choose("Серия", labels, "Игра и окружение", details=details)
        return series[index] if index is not None else None

    def choose_rung(self, candidates=(), manual=False):
        names = list(ladder.RUNGS)
        if not manual:
            names.remove("R0")
        for key in ladder.RUNGS:
            names.extend(ladder.splits(key))
        labels = [key + " · " + ladder.RUNGS[key.split(".")[0]]["name"] for key in names]
        suggested = candidates[0] if len(candidates) == 1 else None
        caption = "Видны " + ", ".join(candidates) if candidates else "Укажите реальные настройки"
        pos = names.index(suggested) if suggested in names else 0
        if not manual:
            labels.insert(0, "Оставить автоопределение")
            names.insert(0, "")
            pos = 0
        index = self.menu.choose("Ступень", labels, caption, pos)
        return names[index] if index is not None else None

    def choose_outcome(self, result):
        names = list(ladder.OUTCOMES)
        options = list(ladder.OUTCOMES.values()) + ["Завис телефон / сбой GPU"]
        index = self.menu.choose("Результат", options, "Появилось игровое меню или кадр?", names.index(result))
        if index is None:
            return None, False
        return ("hang", True) if index == len(names) else (names[index], False)

    def add(self, journal, manual):
        path = report = reference = None
        mode = 0
        if manual:
            options = ["По образцу журнала", "Ввести имя игры без окружения"]
            if journal.rows:
                options.append("Из существующей серии")
            mode = self.menu.choose("Без записи", options, "Окружение должно совпадать")
            if mode is None:
                return
        if mode == 2:
            series = self.choose_series(journal)
            if not series:
                return
            reference = series[-1]
            game = reference["game"]
        elif mode == 1:
            self.menu.frame("Имя игры", "Без окружения — отдельная серия", "Enter · Принять")
            curses.echo()
            try:
                game = self.menu.screen.getstr(4, 1, self.menu.screen.getmaxyx()[1] - 3).decode().strip()
            finally:
                curses.noecho()
            if not game:
                return
        else:
            path = self.menu.select_log("Образец той же игры и настроек" if manual else "Журнал запуска")
            if not path:
                return
            self.menu.frame("Чтение", path.name, "Ctrl+C · Прервать")
            self.menu.screen.refresh()
            report = analyze_session(path, DEFAULT_RULES)
            game = (report["game"] or {}).get("exe") or report["dxvk"].get("game")
            if not game:
                game = Path(path).stem.split("_20")[0]
        rung = self.choose_rung([] if manual else ladder.infer(report), manual)
        if rung is None:
            return
        result, risk = self.choose_outcome("unknown" if manual else ladder.outcome(report)["result"])
        if result is None:
            return
        action = "Записать без лога" if manual else "Зарегистрировать"
        if self.menu.choose("Проверка", [action, "Отмена"], f"{game} · {rung or 'авто'} · {ladder.OUTCOMES[result]}") != 0:
            return
        row = journal.add(None if manual else path, game=game, report=None if manual else report,
                          template=report if manual else None, reference=reference,
                          rung=rung, result=result, gpu_risk=risk, n=self.n)
        series = next(group for group in ladder.groups(journal.rows).values() if row in group)
        self.menu.view("Записано", "\n".join([ladder.series_label(row), ladder.describe(row), "",
                                              *ladder.plan(series, self.n)]))

    def edit_marks(self, journal, row):
        marks = dict(row.get("marks", {}))
        while True:
            options = ["Этап", "Общий WARN", "Код ошибки", "Закрытие вручную", "Сохранить"]
            details = [ladder.MILESTONES.get(marks.get("milestone"), "По журналу"),
                       ladder.WARN.get(marks.get("warn"), "По журналу"),
                       marks.get("game_error") or "Нет", "Да" if marks.get("manual_close") else "Нет", ""]
            choice = self.menu.choose("Сведения о запуске", options, row["game"], details=details)
            if choice is None:
                return
            if choice == 4:
                journal.confirm(row["id"], None, None, self.n, marks)
                return
            if choice == 3:
                marks["manual_close"] = not marks.get("manual_close")
            elif choice == 2:
                self.menu.frame("Код из окна игры", "Например ERR_GFX_STATE", "Enter · Принять")
                curses.echo()
                try:
                    self.menu.screen.refresh()
                    width = self.menu.screen.getmaxyx()[1]
                    marks["game_error"] = self.menu.screen.getstr(4, 1, min(64, max(1, width - 3))).decode().strip()
                finally:
                    curses.noecho()
            else:
                key, values = (("milestone", ladder.MILESTONES) if choice == 0 else ("warn", ladder.WARN))
                index = self.menu.choose(options[choice], ["По журналу", *values.values()], row["game"])
                if index is not None:
                    marks[key] = list(values)[index-1] if index else None

    def main(self):
        position = 0
        while True:
            journal = ladder.Journal()
            options = ["Следующий шаг", "Добавить журнал", "Запуск без записи (R0)",
                       "Статистика", "История и уточнение", "Все ступени", "Запусков на ступень"]
            position = self.menu.choose("Лестница", options, f"N = {self.n} · запусков {len(journal.rows)}", position)
            if position is None:
                return
            if position in (1, 2):
                self.add(journal, position == 2)
            elif position == 5:
                rung = self.choose_rung(manual=True)
                if rung:
                    self.menu.view(rung, "\n".join(ladder.instructions(rung)))
            elif position == 6:
                number = self.menu.choose("Повторы", [str(i) for i in range(1, 21)], "Для текущего меню", self.n - 1)
                if number is not None:
                    self.n = number + 1
            else:
                series = self.choose_series(journal)
                if series is None:
                    continue
                title = ladder.series_label(series[-1]) if series else "Новая серия"
                if position == 0:
                    self.menu.view("План", "\n".join([title, *ladder.plan(series, self.n)]))
                elif position == 3:
                    self.menu.view("Статистика", "\n".join([title, *ladder.status(series, self.n)]))
                elif series:
                    idx = self.menu.choose("Запуски", [ladder.describe(r) for r in series], title)
                    if idx is None:
                        continue
                    row = series[idx]
                    self.menu.view("Запуск", "\n".join([ladder.describe(row), row["log"] or "Без файла",
                                                        row["cause"] or "Явной причины нет."]))
                    action = self.menu.choose("Запись", ["Назад", "Уточнить результат", "Этап, WARN и ошибка"])
                    if action == 2:
                        self.edit_marks(journal, row)
                    elif action == 1:
                        rung = self.choose_rung([row["rung"]] if row["rung"] else row["candidates"], manual=True)
                        if rung is None:
                            continue
                        result, risk = self.choose_outcome(row["outcome"]["result"])
                        if result:
                            row["gpu_risk"] |= risk
                            journal.confirm(row["id"], result, rung, self.n)
                else:
                    self.menu.view("История", "Сначала добавьте запуск.")
