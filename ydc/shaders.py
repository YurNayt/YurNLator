"""Bounded stream of native Vulkan events, independent of Wine PID numbering."""
import re

EVENT = re.compile(r"\[YurnShader\] pid=(\d{1,12}) event=(\w{1,16}) id=([0-9a-f]{1,20}) count=(\d{1,10}) result=(-?\d{1,11}) ms=(\d{1,16})")


STAGES = {
    "arguments": "параметры запуска", "archive": "открытие архива",
    "loader": "загрузчик Vulkan", "instance": "vkCreateInstance",
    "enumerate": "число устройств", "adapters": "список устройств",
    "device": "vkCreateDevice", "cache": "создание кеша",
    "compile": "компиляция", "save": "сохранение кеша",
}
PAUSES = {"gpu_pause": "после потери GPU", "legacy_pause": "причина в старой версии не сохранена",
          "replay_pause": "после ошибки подготовки"}


class ShaderEvents:
    def __init__(self):
        self.open = {}
        self.data = dict(instances=0, devices=0, cached=0, submitted=0, completed=0, errors=0,
                         longest_ms=0, lost=False, timeout=False, events=0, outstanding=[], issues=[])

    def replay_line(self, record):
        replay = self.data.setdefault("replay", {"vk": {}, "begun": 0, "finished": 0})
        msg = record.message
        if msg.startswith("YURN stage "):
            replay["stage"] = msg[11:][:48]
        elif msg.startswith("YURN config "):
            replay["attempts"] = replay.get("attempts", 0) + 1
            replay["config"] = msg[12:][:220]
        elif match := re.fullmatch(r"YURN vk (\w+) (-?\d{1,11})", msg):
            replay["vk"][match[1]] = int(match[2])
            if int(match[2]) != 0:
                replay.setdefault("failure_stage", match[1])
        elif msg.startswith("YURN begin "):
            replay["stage"] = "compile"
            replay["begun"] += 1
        elif msg.startswith("YURN end "):
            replay["finished"] += 1
            if not msg.endswith(" 0"):
                replay.setdefault("failure_stage", "compile")
                replay.setdefault("error", msg[:240] + " · " + record.reference)
        elif msg.startswith(("Fossilize ERROR:", "CANNOT LINK EXECUTABLE", "Fatal signal")):
            replay.setdefault("failure_stage", replay.get("stage", "запуск"))
            replay.setdefault("error", msg[:240] + " · " + record.reference)

    def observe(self, record):
        if record.source == "replay":
            return self.replay_line(record)
        match = EVENT.fullmatch(record.message.strip())
        if not match:
            return
        pid, kind, job, count, code, ms = match.groups()
        data = self.data
        data["events"] += 1
        if kind in PAUSES:
            data["pause"] = kind
        if kind == "replay":
            data["exit"] = dict(code=int(code), ms=int(ms))
        key = pid, job
        info = dict(pid=pid, event=kind, id=job, reference=record.reference, result=int(code), ms=int(ms))
        if kind in ("graphics", "compute", "prepare"):
            if len(self.open) >= 4096:
                self.open.pop(next(iter(self.open)))
                data["truncated"] = True
            self.open[key] = info
            if kind != "prepare":
                data["submitted"] += int(count)
        elif kind in ("end", "prepared"):
            self.open.pop(key, None)
            if code == "0" and kind == "end":
                data["completed"] += int(count)
            data["longest_ms"] = max(data["longest_ms"], int(ms))
        elif kind in ("instance", "device", "cache") and code == "0":
            data[{"instance": "instances", "device": "devices", "cache": "cached"}[kind]] += 1
        if int(code) < 0 or kind == "timeout" or (kind == "replay" and code != "0"):
            data["errors"] += 1
            if len(data["issues"]) < 12:
                data["issues"].append(info)
            data["lost"] |= code == "-4"
            data["timeout"] |= kind == "timeout"
            if code == "-4":
                return dict(reference=record.reference, pid=pid, source="shaders", time=None,
                            message="VK_ERROR_DEVICE_LOST")

    def report(self):
        self.data["outstanding"] = list(self.open.values())[-8:]
        return self.data


def lines(data):
    if pause := data.get("pause"):
        yield "Подготовка на паузе · " + PAUSES[pause]
    if replay := data.get("replay"):
        if "config" in replay:
            yield f"Fossilize · запусков {replay['attempts']} · последние параметры · " + replay["config"]
        stage = replay.get("failure_stage", replay.get("stage", "запуск"))
        yield (f"Fossilize · {'этап ошибки' if 'failure_stage' in replay else 'последний этап'} · "
               f"{STAGES.get(stage, stage)} · завершено вызовов {replay['finished']}/{replay['begun']}")
        if replay["vk"]:
            yield "Vulkan · " + " · ".join(f"{STAGES.get(k, k)} = {v}" for k, v in replay["vk"].items())
        if "error" in replay:
            yield replay["error"]
    if result := data.get("exit"):
        yield f"Подготовка · результат {result['code']} · {result['ms']} мс"
        if result["code"] and not data.get("replay"):
            yield "Журнал Fossilize отсутствует. По коду нельзя определить этап сбоя."
    if data["timeout"]:
        yield "Тайм-аут подготовки пайплайнов."
    if not data["events"]:
        return
    if data["instances"] or data["devices"] or data["submitted"]:
        yield (f"Vulkan за сессию · устройств {data['devices']} · кешей загружено {data['cached']} · "
               f"пайплайнов создано {data['completed']}/{data['submitted']} · ошибок {data['errors']}")
    if data["issues"]:
        item = data["issues"][0]
        yield f"Событие {item['event']} · код {item['result']} · {item['reference']}"
    if data["outstanding"]:
        item = data["outstanding"][-1]
        yield (f"Нет конца вызова {item['event']} · Android PID {item['pid']} · "
               f"ID {item['id']} · {item['reference']}. Возможен обрыв записи.")
