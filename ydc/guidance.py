"""Explain the evidence separately from suggested next checks."""
import re
from collections import defaultdict

from .catalog import catalog

LIBRARY = re.compile(r'import_dll Library (.+?\.dll)\b', re.I)
WAIT = re.compile(r'blocked by ([0-9a-f]+)', re.I)
CODES = {
    "c0000135": "Не найдена требуемая DLL (0xc0000135).",
    "c0000005": "Нарушение доступа к памяти (0xc0000005).",
}


def exit_status(code):
    if not code:
        return None
    if code.isdecimal() or code.startswith("-") and code[1:].isdecimal():
        if len(code) > 11:
            return None
        return f"{int(code) & 0xffffffff:08x}"
    return code.lower().removeprefix("0x")


class Evidence:
    def __init__(self):
        self.dlls = defaultdict(dict)
        self.waits = defaultdict(set)

    def observe(self, row, rule_id):
        if rule_id == "missing-dll" and (match := LIBRARY.search(row.message)):
            key = (row.pid or row.tid or "").lower()
            if len(self.dlls[key]) < 8:
                self.dlls[key][match[1]] = row.reference
        if rule_id == "wine-lock-timeout" and (match := WAIT.search(row.message)):
            self.waits[row.pid.lower() if row.pid else None, match[1].lower()].add(row.tid)

    def advise(self, report, fex_output):
        game = report["game"]
        env = report["environment"] or {}
        result = report["summary"]
        cause = result["cause_rule"]
        coverage = report["log_coverage"]
        seen = set(coverage["all"]) | set(coverage["configured"])
        recommended = report["recommended_logs"]
        paths = catalog()
        notes = []
        steps = []
        pid = game["pid"].removeprefix("TID ") if game else None
        if not game and not cause and any(p["exe"].lower() == "wfm.exe" for p in report["processes"]):
            notes.append("В этом журнале найден файловый менеджер wfm.exe. Запуск игры не найден.")
            steps.append("Откройте «Выбрать журнал» и выберите файл игры или launcher по времени запуска.")
            return dict(notes=notes, steps=steps, wrong_log=True)
        if cause:
            issue = next(item for item in report["problems"] if item["rule_id"] == cause)
            if cause == "missing-dll":
                names = self.dlls.get(pid, {}) if pid else {n for group in self.dlls.values() for n in group}
                if names:
                    notes.append("Отсутствуют DLL — " + ", ".join(sorted(names)))
            if cause == "wine-fatal-exit" and game:
                code = exit_status(game.get("exit_code"))
                if code in CODES:
                    result["likely_cause"] = CODES[code]
            steps.append(issue["action"])
        else:
            if game and game["exit_code"] is not None and not report["progress"].get("exit_after_xio"):
                proc = next((p for p in report["processes"] if p["pid"] == game["pid"] and p.get("exit_at")), None)
                if proc:
                    notes.append(f"Игра сама вызвала NtTerminateProcess ({proc['exit_at']}). Вызов не объясняет причину выхода.")
                if exit_status(game["exit_code"]) == "00000000" and report["stages"][5]["status"] == "неизвестно":
                    notes.append("Код 0 не подтверждает, что игра показала первый кадр.")
            elif game and game["incomplete"]:
                notes.append("Без записи о выходе нельзя отличить остановку записи от завершения игры системой.")
            elif not game and not report["session"]:
                notes.append("Не удалось связать записи с игровым EXE.")
            progress = report["progress"]
            if report["gpu_events"]:
                steps.append("Проверьте историю сбоев GPU до повторного запуска.")
            elif progress.get("outdated") or progress.get("error_ref"):
                if not report["panvk"]["enabled"] and not report["panvk"]["processes"] and report["dxvk"].get("driver_hint") == "PanVK":
                    recommended["YDC_PANVK_MEMORY"] = paths["YDC_PANVK_MEMORY"] + " → Включено"
                steps.append("Сверьте время окна ошибки и последнего Present. Уточните версии драйвера и Wrapper, оба режима Present и итоговые переменные окружения.")
            elif report["storms"] and (progress["warn"] == "on" or progress["warn_channels"].get("virtual")):
                steps.append("Сравните с записью без общего WARN. Оставьте точечные каналы process и vulkan. Меняйте только логирование.")
            elif report["storms"]:
                steps.append("Повторите запуск с другим пресетом транслятора, меняя только его. Сравните пики и время до выхода.")
            if game and game["exit_code"] is not None and not progress.get("calls") and report["stages"][5]["status"] != "пройдена":
                steps.append("Проверьте собственный журнал игры или лаунчера за время выхода, если он создаётся.")
            missing_start = report["stages"][5]["status"] != "пройдена"
            if not progress.get("calls") and (missing_start or (game and game["incomplete"])) and (
                    game or env.get("version") or seen.intersection({"module", "process", "seh", "loaddll"})):
                for key in ("pid", "timestamp", "process", "seh", "loaddll", "module"):
                    if key not in seen:
                        recommended.setdefault(key, paths[key])
                if game and game["exit_code"] is not None and "debugstr" not in seen:
                    recommended["debugstr"] = paths["debugstr"]
                if "logcat" not in seen:
                    recommended["logcat"] = paths["logcat"] + " → сохранить за тот же запуск"
                settings = {**env, **(env.get("container_variables") or {}), **(env.get("shortcut_variables") or {})}
                if env.get("fex_version") and not fex_output:
                    if str(settings.get("FEX_SILENTLOG")) != "0":
                        recommended["FEX_SILENTLOG"] = paths["FEX_SILENTLOG"] + " → Включено"
                    if settings.get("FEX_OUTPUTLOG") != "stderr":
                        recommended["FEX_OUTPUTLOG"] = paths["FEX_OUTPUTLOG"] + " → stderr"
        waits = [(len(tids), owner) for (process, owner), tids in self.waits.items()
                 if not pid or not process or pid == process]
        if waits:
            count, owner = max(waits)
            notes.append(f"Возможное зависание. Потоков с тайм-аутом ожидания потока {owner} — {count}.")
            steps.append(f"Проверьте события потока {owner} перед первым тайм-аутом.")
        return dict(notes=notes, steps=steps)


def diagnostic_text(report):
    advice = report["guidance"]
    lines = [*advice["notes"], *advice["steps"]]
    coverage = report["log_coverage"]
    known = set(coverage["all"]) | set(coverage["configured"])
    present = [k for k in ("pid", "timestamp", "process", "module", "loaddll", "seh", "debugstr", "logcat") if k in known]
    if present:
        lines.append("Уже есть или настроены — " + ", ".join(present))
    if report["recommended_logs"]:
        lines.extend(["", "Настройки → Диагностика", "Проверьте недостающие данные. Если канал уже включён, он мог не вывести записей.", ""])
        lines.extend(report["recommended_logs"].values())
        if "logcat" in report["recommended_logs"]:
            lines.append("Для совместного анализа положите копии журнала запуска и Logcat в одну папку под именами wine.log и logcat.log. Выберите её и откройте «Анализ папки сессии».")
    if not lines:
        lines.append("Дополнительных рекомендаций по этому файлу нет.")
    return "\n".join(lines)
