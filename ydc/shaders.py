"""Bounded stream of native Vulkan events, independent of Wine PID numbering."""
import re

EVENT = re.compile(r"\[YurnShader\] pid=(\d{1,12}) event=(\w{1,16}) id=([0-9a-f]{1,20}) count=(\d{1,10}) result=(-?\d{1,11}) ms=(\d{1,16})")


class ShaderEvents:
    def __init__(self):
        self.open = {}
        self.data = dict(instances=0, devices=0, cached=0, submitted=0, completed=0, errors=0,
                         longest_ms=0, lost=False, timeout=False, events=0, outstanding=[], issues=[])

    def observe(self, record):
        match = EVENT.fullmatch(record.message.strip())
        if not match:
            return
        pid, kind, job, count, code, ms = match.groups()
        data = self.data
        data["events"] += 1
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
            if kind == "timeout" or code == "-4":
                return dict(reference=record.reference, pid=pid, source="shaders", time=None,
                            message="VK_ERROR_DEVICE_LOST" if code == "-4" else "Тайм-аут подготовки пайплайнов")

    def report(self):
        self.data["outstanding"] = list(self.open.values())[-8:]
        return self.data


def lines(data):
    if not data["events"]:
        return
    yield (f"Vulkan за сессию · устройств {data['devices']} · кешей загружено {data['cached']} · "
           f"пайплайнов создано {data['completed']}/{data['submitted']} · ошибок {data['errors']}")
    if data["issues"]:
        item = data["issues"][0]
        yield f"Событие {item['event']} · код {item['result']} · {item['reference']}"
    if data["outstanding"]:
        item = data["outstanding"][-1]
        yield (f"Нет конца вызова {item['event']} · Android PID {item['pid']} · "
               f"ID {item['id']} · {item['reference']}. Возможен обрыв записи.")
