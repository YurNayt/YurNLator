"""Per-process graphics evidence, independent of the final result."""
import re
from collections import Counter, defaultdict

MILESTONES = {"process": "Процесс игры", "device": "Устройство Vulkan",
              "present": "Вызов Present", "frame": "Кадр на экране", "menu": "Меню игры"}
WARN = {"on": "вкл", "off": "выкл", "unknown": "неизвестно"}
OUTDATED = "VK_ERROR_OUT_OF_DATE_KHR"
MANUAL = "Контейнер закрыт вручную"
GRAPHICS_KEYS = ("WRAPPER_MAX_IMAGE_COUNT", "MESA_VK_WSI_PRESENT_MODE",
                 "rendererPresentMode", "driver", "wrapper", "gpu")


def global_warn(value):
    state = "unknown"
    for token in str(value).lower().split(","):
        if token.strip() in ("warn+all", "+all"):
            state = "on"
        elif token.strip() in ("warn-all", "-all"):
            state = "off"
    return state


class Graphics:
    def __init__(self):
        self.by_pid = defaultdict(dict)
        self.outdated = {}
        self.shutdown = {}
        self.temp = None
        self.errors = {}
        self.args = {}
        self.warn_channels = Counter()

    def observe(self, row, channel, pid):
        msg = row.message
        if row.source == "wine" and row.level == "warn" and row.tid:
            self.warn_channels[channel] += 1
        if channel == "tempwatchdog" and "force-reverting" in msg:
            self.temp = row.reference
        if "ERR_GFX_STATE" in msg and re.search(r'\bERR_GFX_STATE\b', msg):
            self.errors[pid] = row.reference
        if channel == "process" and " cmdline " in msg:
            image, _, args = msg.partition(" cmdline ")
            for exe in ("Launcher.exe", "RDR2.exe"):
                if image.lower().endswith(exe.lower() + '"'):
                    self.args[exe] = re.findall(r"(?<!\w)-(?:vulkan|dx12|ignorepipelinecache)\b", args, re.I)
        if OUTDATED in msg and re.search(r"\bVK_ERROR_OUT_OF_DATE_KHR\b", msg):
            self.outdated[row.filename, pid] = (row.line, row.reference)
        if msg.startswith(("XIO:", "X connection to :0 broken")):
            self.shutdown.setdefault(row.filename, row.reference)
        if row.source != "wine" or not pid or channel != "vulkan":
            return
        data = self.by_pid[pid]
        if msg.startswith("win32u_vkCreateDevice Created device") or ("vkCreateDevice" in msg and "VK_SUCCESS" in msg):
            data.setdefault("device", row.reference)
        if msg.startswith("win32u_vkCreateSwapchainKHR Created swapchain") or ("vkCreateSwapchainKHR" in msg and "VK_SUCCESS" in msg):
            data["swapchain"] = (row.filename, row.line, row.reference)
        # Wine can print both the thunk and its implementation. Use just the
        # thunk for frees and the same Present stream as the existing counter.
        if msg.startswith(("thunk64_vkFreeMemory ", "thunk32_vkFreeMemory ")):
            data["free_calls"] = data.get("free_calls", 0) + 1
            data["last_free"] = row.reference
            data["free_time"] = row.time
            data["after_free"] = 0
        # Count the Wine implementation only. Thunks and logcat echo the same call.
        if msg.startswith("win32u_vkQueuePresentKHR queue "):
            data["calls"] = data.get("calls", 0) + 1
            data["present_time"] = row.time
            if "last_free" in data:
                data["after_free"] += 1
            data.setdefault("first", row.reference)
            data["last"] = (row.filename, row.line, row.reference)

    def report(self, game, env, debug):
        pid = game and game["pid"]
        data = self.by_pid.get(pid, {})
        flags = {"process": bool(game) or None, "device": True if data.get("device") else None,
                 "present": True if data.get("calls") else None}
        state = global_warn(debug)
        result = dict(milestones=flags, warn=state, warn_source="WINEDEBUG" if state != "unknown" else None,
                      warn_channels=dict(self.warn_channels), calls=data.get("calls"),
                      device=data.get("device"), first=data.get("first"), temperature=self.temp,
                      arguments=self.args, error_ref=self.errors.get(pid) or self.errors.get(None),
                      shutdown=list(self.shutdown.values()))
        if data.get("last"):
            result["last"] = data["last"][2]
        if "last_free" in data:
            free = result["vk_free"] = dict(calls=data["free_calls"], last=data["last_free"],
                                            presents_after=data["after_free"])
            if data["after_free"] and data.get("present_time") and data.get("free_time"):
                elapsed = float(data["present_time"]) - float(data["free_time"])
                if elapsed >= 0:
                    free["to_last_present_s"] = round(elapsed, 3)
        # Compare line numbers only in the same file. Prefer the actual game trace over logcat echoes.
        source = data["last"][0] if data.get("last") else None
        candidates = [(file, owner, line, ref) for (file, owner), (line, ref) in self.outdated.items()
                      if not owner or owner == pid]
        if candidates:
            selected = next((f for f, *_ in candidates if f == source), candidates[0][0])
            file, owner, line, ref = max((e for e in candidates if e[0] == selected), key=lambda e: e[2])
            event = dict(reference=ref, scoped=bool(owner))
            for key in ("last", "swapchain"):
                if key in data and data[key][0] == file and data[key][1] > line:
                    event[key] = data[key][2]
            result["outdated"] = event
        result["settings"] = {name: {k: values[k] for k in GRAPHICS_KEYS if k in values}
                              for name, values in (("container", env.get("container_variables") or {}),
                                                   ("shortcut", env.get("shortcut_variables") or {}),
                                                   ("environment", env))}
        return result


def detail_lines(p):
    lines = []
    if p.get("warn_source") or p.get("warn_channels"):
        lines.append("Общий WARN — " + WARN[p["warn"]] + " · " + (p["warn_source"] or "нет настройки")
                     + ". Предупреждений отдельных каналов — " + str(sum(p["warn_channels"].values())))
    for exe, args in p.get("arguments", {}).items():
        lines.append(exe + " · параметры графики — " + (" ".join(args) or "в команде не видны"))
    if p.get("calls"):
        lines.append(f"Вызовы Present игры — {p['calls']} ({p['first']} → {p['last']}).")
        if not p["milestones"].get("frame"):
            lines.append("Показ кадра требует подтверждения.")
    if free := p.get("vk_free"):
        lines.append(f"Вызовов vkFreeMemory игры в трассировке · {free['calls']} · последний {free['last']}")
        if free["presents_after"]:
            gap = f" за {free['to_last_present_s']:g} с" if "to_last_present_s" in free else ""
            lines.append(f"После него вызовов Present · {free['presents_after']}{gap}")
    if event := p.get("outdated"):
        lines.append(f"{OUTDATED} ({event['reference']}) · " +
                     ("процесс известен" if event["scoped"] else "без PID") + ". Потеря GPU не установлена этим кодом.")
        if event.get("swapchain"):
            lines.append("Далее создана цепочка вывода · " + event["swapchain"])
        lines.append("Вызовы Present возобновились · " + event["last"] if event.get("last")
                     else "До конца записи возобновление Present не подтверждено.")
    if p.get("user_error"):
        lines.append("Код со слов пользователя — " + p["user_error"])
    if p.get("error_ref"):
        lines.append("ERR_GFX_STATE · " + p["error_ref"])
    if p.get("temperature"):
        lines.append("TempWatchdog отменил режим производительности · " + p["temperature"] +
                     ". Причинная связь со сбоем не установлена.")
    if p.get("shutdown"):
        lines.append("Разрыв соединения с X-сервером · " + ", ".join(p["shutdown"]))
    if p.get("exit_after_xio") and not p.get("manual_close"):
        lines.append("Завершение процесса записано после разрыва X11. Уточните, закрывался ли контейнер вручную.")
    if p.get("manual_close"):
        lines.append(MANUAL + ". Учитывайте XIO и последующие SEH при завершении отдельно.")
    if p.get("manual_stage"):
        lines.append("Этап со слов пользователя — " + MILESTONES[p["manual_stage"]])
    for key, label in (("container", "Контейнер"), ("shortcut", "Ярлык"), ("environment", "Окружение")):
        values = p.get("settings", {}).get(key)
        if values:
            lines.append(label + " · " + " ".join(f"{k}={v}" for k, v in values.items()))
    if any("WRAPPER_MAX_IMAGE_COUNT" in values for values in p.get("settings", {}).values()):
        lines.append("Значение Wrapper в настройках не подтверждает, что драйвер его применил.")
    return lines


def comparison(a, b):
    lines = []
    left, right = a["progress"], b["progress"]
    for key, title in MILESTONES.items():
        def label(p):
            return {True: "да", False: "нет", None: "нет данных"}[p["milestones"].get(key)]
        if label(left) != label(right):
            lines.append(f"{title} · {label(left)} → {label(right)}")
    if left["warn"] != right["warn"] or set(left["warn_channels"]) != set(right["warn_channels"]):
        lines.append("Состав предупреждений различается. Исчезновение строк при смене фильтра не доказывает исправления.")
    if any(r.get("gpu_events") or r["progress"].get("gpu_risk") for r in (a, b)):
        lines.append("При риске зависания устройства не повторяйте запуск для сравнения.")
    elif {left["warn"], right["warn"]} == {"on", "off"}:
        lines.append("Изменился общий WARN. Проверьте влияние записи отдельно от настроек игры.")
    if any(a["dxvk"].get(k) and b["dxvk"].get(k) and a["dxvk"][k] != b["dxvk"][k]
           for k in ("device", "driver", "driver_hint")):
        lines.append("Разные GPU или драйверы. Одинаковое значение Wrapper может применяться по-разному.")
    return lines


def apply_marks(progress, marks):
    if stage := marks.get("milestone"):
        progress["manual_stage"] = stage
        flags = progress.setdefault("milestones", {})
        flags[stage] = True
        flags["process"] = True
        if stage == "menu":
            flags["frame"] = True
    if marks.get("warn"):
        progress.update(warn=marks["warn"], warn_source="пользователь")
    if marks.get("manual_close"):
        progress["manual_close"] = True
    if marks.get("game_error"):
        progress["user_error"] = marks["game_error"]


def annotate_report(report, row):
    p = report["progress"]
    apply_marks(p, row.get("marks", {}))
    if p.get("manual_close"):
        report["summary"]["finished_as"] = MANUAL
        if report["game"]:
            report["game"]["finished_as"] = MANUAL
        advice = report["guidance"]
        advice["notes"] = [s for s in advice["notes"] if not s.startswith(
            ("Игра сама вызвала", "Без записи о выходе", "Код 0"))]
    if row["gpu_risk"]:
        p["gpu_risk"] = True
        report["guidance"]["steps"] = ["Пауза. Проверьте историю сбоев GPU без повторного запуска."]
        report["recommended_logs"] = {}
