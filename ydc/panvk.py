"""Zenithblue PanVK p0223. Driver times are relative to the first report per process."""
import re
from collections import defaultdict

# Linux panthor_device.h, enum panthor_exception. A translation fault is not an OOM.
EXCEPTIONS = {
    0x60: "OOM · нехватка памяти GPU",
    0x88: "GPU_SHAREABILITY_FAULT · атрибуты совместного доступа к памяти GPU",
    0x89: "SYS_SHAREABILITY_FAULT · системные атрибуты совместного доступа",
    **{0xc0 + level: f"TRANSLATION_FAULT_{level} · преобразование адреса GPU, уровень {level}"
       for level in range(5)},
}
CSF = re.compile(r"CSF group (\d+) fatal error:\s*status (0x[0-9a-f]{1,8})"
                 r"(?:\s*\(exception (0x[0-9a-f]{1,2})\))?", re.I)
SAMPLE = re.compile(r"\bpanvk-mem(-final)?\s+t=(\d{1,10}(?:\.\d+)?)s\s+")
VALUE = re.compile(r"\b(\w+)=(\d{1,12}(?:\.\d+)?)(?:/\d+)?(?=\s|$)")
METRICS = {"devmem": "Vulkan", "priv": "драйвер", "shader": "шейдеры",
           "cmd_cs": "команды", "cmd_desc": "дескрипторы команд", "cmd_tls": "TLS команд",
           "dev_pool": "пул устройства", "dev_tls": "TLS устройства", "desc_pool": "пул дескрипторов",
           "bc_raw": "BC raw", "rss": "RSS", "swap": "swap", "avail": "доступно системе"}


def sample(message):
    match = SAMPLE.search(message)
    if not match:
        return
    sections = message[match.end():].split("|")
    # 'peaks' repeats field names. Keep the current sizes, never the counts after '/'.
    current = sections[0] + " " + " ".join(s for s in sections[1:] if s.lstrip().startswith("rss="))
    values = {k: float(v) for k, v in VALUE.findall(current) if k in METRICS}
    if "devmem" in values and "priv" in values:
        return dict(seconds=float(match[2]), final=bool(match[1]), mib=values)


class Panvk:
    def __init__(self):
        self.processes = defaultdict(lambda: dict(samples=0, peak_mib={}))
        self.faults = []
        self.enabled = False
        self.failed = False
        self.partial = 0
        self.configuration = None

    def observe(self, row):
        msg = row.message
        if msg.startswith("[YurNLator] PanVK memory:"):
            self.enabled = True
            self.configuration = msg.partition("memory: ")[2][:240]
            self.failed |= "file unavailable" in msg
        if "panvk-mem" in msg:
            data = sample(msg)
            if not data:
                self.partial += 1
                return
            pid = row.pid if row.source in ("panvk", "logcat") else None
            proc = self.processes[(row.filename, pid)]
            data["reference"] = row.reference
            proc["samples"] += 1
            if data["final"]:
                proc["final"] = data
                return
            proc.setdefault("first", data)
            proc["last"] = data
            for key, value in data["mib"].items():
                proc["peak_mib"][key] = max(proc["peak_mib"].get(key, 0), value)
            if "avail" in data["mib"]:
                proc["min_available_mib"] = min(proc.get("min_available_mib", float("inf")), data["mib"]["avail"])
        if "csf group" in msg.lower() and len(self.faults) < 24 and (match := CSF.search(msg)):
            code = int(match[3] or match[2], 16) & 255
            pid = row.pid if row.source == "logcat" else None
            fault = dict(group=match[1], status=match[2], code=hex(code), pid=pid,
                         name=EXCEPTIONS.get(code, "неизвестный код CSF"),
                         time=row.time, reference=row.reference)
            if pid:
                # A line in a different file has no reliably comparable clock.
                prior = self.processes.get((row.filename, pid), {}).get("last")
                if prior:
                    fault["before"] = prior
            self.faults.append(fault)

    def report(self):
        rows = []
        for (file, pid), proc in self.processes.items():
            if "last" in proc:
                start, end = proc["first"]["mib"], proc["last"]["mib"]
                proc["delta_mib"] = {k: round(end[k] - start[k], 2) for k in start.keys() & end.keys()}
            affected = pid is not None and any(f["pid"] == pid for f in self.faults)
            rows.append(dict(file=file, pid=pid, csf_fault=affected, **proc))
        return dict(enabled=self.enabled, configuration=self.configuration, unavailable=self.failed, partial=self.partial,
                    processes=rows, faults=self.faults)


def lines(data):
    if data["configuration"]:
        yield "PanVK · " + data["configuration"]
    if data["unavailable"]:
        yield "PanVK · не удалось задать путь для журнала памяти."
    elif data["enabled"] and not data["processes"]:
        yield "PanVK · замеров нет. Проверьте поддержку PANVK_MEM_LOG и файлы рядом с журналом."
    if data["partial"]:
        yield f"PanVK · пропущено неполных строк — {data['partial']}."
    for fault in data["faults"]:
        pid = fault["pid"] or "?"
        yield (f"PanVK · CSF {fault['group']} · Android PID {pid} · {fault['code']} "
               f"{fault['name']} ({fault['reference']})")
        if "before" in fault:
            prior = fault["before"]
            yield f"Перед ошибкой · Vulkan {prior['mib']['devmem']:g} МиБ ({prior['reference']})"
    for proc in data["processes"]:
        pid = proc["pid"] or "?"
        last = proc.get("last")
        label = " · сбой CSF в этом процессе" if proc["csf_fault"] else ""
        yield f"PanVK · Android PID {pid} · записей {proc['samples']} · {proc['file']}{label}"
        if not last:
            yield "Есть только итоговый замер при закрытии очереди."
            continue
        yield f"Последний замер под нагрузкой +{last['seconds']:g} с · МиБ (последнее / пик / изменение с начала)"
        for key, label in METRICS.items():
            if key in last["mib"]:
                change = proc["delta_mib"].get(key)
                delta = f"{change:+g}" if change is not None else "?"
                yield f"  {label} · {last['mib'][key]:g} / {proc['peak_mib'][key]:g} / {delta}"
        if "min_available_mib" in proc:
            yield f"Минимум доступной системной памяти — {proc['min_available_mib']:g} МиБ."
    if data["processes"]:
        yield "Время отсчитывается от первого замера процесса. Рост расхода сам по себе не доказывает нехватку памяти."
        if data["faults"]:
            yield "Порядок замеров и ошибок из разных файлов по относительному времени не определяется."
