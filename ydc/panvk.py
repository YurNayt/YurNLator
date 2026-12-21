"""Zenithblue PanVK p0223. Driver times are relative to the first report per process."""
import re
from collections import defaultdict, deque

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
SIDEBAND = re.compile(r"\bsideband\s+(0x[0-9a-f]{1,16})\b", re.I)
QUEUE_GROUP = re.compile(r"queue_group_create .*? (\d{1,3}) CS, csi_handlers (0x[0-9a-fA-F]+)")
HEAP_SIZE = re.compile(r"tiler heaps (\d{1,8}) initial / \d+ max chunks of (\d{1,8}) KiB")
# AS_FAULTSTATUS_ACCESS_TYPE, bits 9:8. Only interpret MMU translation faults.
ACCESS = {2: "чтение", 3: "запись"}
TESTS = {"PANVK_KBASE_ASYNC_HEAP_TERM": "0", "PANVK_KBASE_ZERO_ALL": "1",
         "PANVK_TLS_SPARSE": "0", "PANVK_KBASE_TILER_IR": "0"}
SAMPLE = re.compile(r"\bpanvk-mem(-final)?\s+t=(\d{1,10}(?:\.\d+)?)s\s+")
VALUE = re.compile(r"\b(\w+)=(\d{1,12}(?:\.\d+)?)(?:/\d+)?(?=\s|$)")
METRICS = {"devmem": "Vulkan", "priv": "драйвер", "shader": "шейдеры",
           "cmd_cs": "команды", "cmd_desc": "дескрипторы команд", "cmd_tls": "TLS команд",
           "dev_pool": "пул устройства", "dev_tls": "TLS устройства", "desc_pool": "пул дескрипторов",
           "bc_raw": "BC raw", "rss": "RSS", "swap": "swap", "avail": "доступно системе"}


def settings(env):
    # These are recorded settings. A header is not a driver acknowledgement.
    found = defaultdict(list)
    for source in ("container_variables", "shortcut_variables", "environment"):
        values = env if source == "environment" else env.get(source) or {}
        for key in TESTS:
            if key in values:
                value = str(values[key]).strip('"')
                if value not in found[key]:
                    found[key].append(value)
    if len(found) > 1:
        state = "mixed"
    elif not found:
        state = "baseline" if "container_variables" in env or "shortcut_variables" in env else "unknown"
    else:
        key = next(iter(found))
        state = "single" if found[key] == [TESTS[key]] else "unexpected"
    return dict(state=state, values=dict(found))


def compare_tests(left, right):
    a, b = left["test"], right["test"]
    if {a["state"], b["state"]} == {"baseline", "single"}:
        return ["В заголовках отличается одна из четырёх тестовых переменных PanVK."]
    if a["values"] != b["values"] and a["values"] and b["values"]:
        return ["Сравните каждый вариант с одним исходным запуском без тестовых переменных."]
    return []


def heap_delta(start, end, initial_mib):
    seconds = round(end["seconds"] - start["seconds"], 3)
    if seconds <= 0:
        return {}
    a, b = start["heap"], end["heap"]
    result = dict(seconds=seconds)
    for key in ("renew", "term_sync", "init"):
        if key in a and key in b and b[key] >= a[key]:
            result[key] = round(b[key] - a[key], 2)
    if "renew" in result:
        result["renew_per_second"] = round(result["renew"] / seconds, 2)
    # p0223 counts committed initial chunks cumulatively. Each heap creation
    # adds one live context and each destruction removes one. No inference
    # without a fixed initial allocation size for this Android PID.
    if initial_mib and "init" in result and "live" in a and "live" in b:
        created = result["init"] / initial_mib
        freed = round(created) + a["live"] - b["live"]
        if created.is_integer() and freed >= 0:
            result.update(estimated_freed=freed, estimated_freed_per_second=round(freed / seconds, 2))
    return result


def sample(message):
    match = SAMPLE.search(message)
    if not match:
        return
    sections = message[match.end():].split("|")
    # 'peaks' repeats field names. Keep the current sizes, never the counts after '/'.
    current = sections[0] + " " + " ".join(s for s in sections[1:] if s.lstrip().startswith("rss="))
    values = {k: float(v) for k, v in VALUE.findall(current) if k in METRICS}
    if "devmem" in values and "priv" in values:
        data = dict(seconds=float(match[2]), final=bool(match[1]), mib=values)
        for section in sections[1:]:
            if section.strip().startswith("heap "):
                data["heap"] = {k: (float(v) if k == "init" else int(v))
                                for k, v in VALUE.findall(section)
                                if k in ("live", "peak", "init", "renew", "term_sync", "termq_max")
                                and (k == "init" or v.isdigit())}
        return data


class Panvk:
    def __init__(self):
        self.processes = defaultdict(lambda: dict(samples=0, peak_mib={}))
        self.faults = []
        self.groups = defaultdict(set)
        self.sizes = defaultdict(set)
        self.recent = defaultdict(lambda: deque(maxlen=128))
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
        if row.source == "logcat" and row.pid and (group := QUEUE_GROUP.search(msg)):
            self.groups[row.pid].add((int(group[1]), int(group[2], 16)))
        if row.source == "logcat" and row.pid and (size := HEAP_SIZE.search(msg)):
            self.sizes[row.pid].add(int(size[1]) * int(size[2]) / 1024)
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
            if data.get("heap"):
                recent = self.recent[row.filename, pid]
                if recent and (data["seconds"] < recent[-1]["seconds"] or any(
                        data["heap"][k] < recent[-1]["heap"][k] for k in ("renew", "init", "term_sync")
                        if k in data["heap"] and k in recent[-1]["heap"])):
                    recent.clear()
                    proc.pop("heap_start", None)
                proc.setdefault("heap_start", data)
                recent.append(data)
                while len(recent) > 1 and recent[1]["seconds"] <= data["seconds"] - 5:
                    recent.popleft()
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
            if side := SIDEBAND.search(msg):
                fault["sideband"] = side[1]
            if 0xc0 <= code <= 0xc4:
                access = (int(match[2], 16) >> 8) & 3
                fault["access"] = ACCESS.get(access, "не определён")
            if pid:
                # A line in a different file has no reliably comparable clock.
                prior = self.processes.get((row.filename, pid), {}).get("last")
                if prior:
                    fault["before"] = prior
            self.faults.append(fault)

    def report(self, env=None):
        rows = []
        for (file, pid), proc in self.processes.items():
            if "last" in proc:
                start, end = proc["first"]["mib"], proc["last"]["mib"]
                proc["delta_mib"] = {k: round(end[k] - start[k], 2) for k in start.keys() & end.keys()}
            recent = self.recent.get((file, pid))
            if recent:
                sizes = self.sizes.get(pid, set())
                initial = next(iter(sizes)) if len(sizes) == 1 else None
                proc["tiler"] = dict(last=recent[-1]["heap"], initial_mib=initial,
                                     total=heap_delta(proc["heap_start"], recent[-1], initial),
                                     recent=heap_delta(recent[0], recent[-1], initial))
            if pid in self.groups:
                proc["queue_groups"] = sorted(self.groups[pid])
            affected = pid is not None and any(f["pid"] == pid for f in self.faults)
            rows.append(dict(file=file, pid=pid, csf_fault=affected, **proc))
        return dict(test=settings(env or {}), enabled=self.enabled, configuration=self.configuration, unavailable=self.failed, partial=self.partial,
                    processes=rows, faults=self.faults)


def lines(data):
    test = data["test"]
    if test["values"]:
        yield "PanVK · в настройках " + " ".join(f"{k}={','.join(v)}" for k, v in test["values"].items())
        yield "Запись в настройках сама по себе не подтверждает применение драйвером."
        if test["state"] == "mixed":
            yield "Смешаны тесты PanVK. Оставьте одну переменную в контейнере и ярлыке в сумме."
        elif test["state"] == "unexpected":
            key = next(iter(test["values"]))
            yield f"Проверьте значение и конфликт настроек. Для теста нужно {key}={TESTS[key]}."
    elif test["state"] == "baseline" and (data["enabled"] or data["processes"]):
        yield "PanVK · тестовые переменные в заголовке не указаны."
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
        if "access" in fault:
            yield (f"  {fault['time'] or ''} · статус {fault['status']} · доступ — {fault['access']} · "
                   f"адрес (sideband) — {fault.get('sideband', 'нет данных')}")
        if "before" in fault:
            prior = fault["before"]
            yield f"Перед ошибкой · Vulkan {prior['mib']['devmem']:g} МиБ ({prior['reference']})"
    for proc in data["processes"]:
        pid = proc["pid"] or "?"
        last = proc.get("last")
        label = " · сбой CSF в этом процессе" if proc["csf_fault"] else ""
        yield f"PanVK · Android PID {pid} · записей {proc['samples']} · {proc['file']}{label}"
        for streams, handlers in proc.get("queue_groups", []):
            yield f"  Группа CSF · {streams} CS · csi_handlers {handlers:#x}"
            if test["state"] == "single" and "PANVK_KBASE_TILER_IR" in test["values"]:
                if streams == 1 and handlers == 0:
                    yield "  Конфигурация соответствует TILER_IR=0."
                elif streams == 3 and handlers == 1:
                    yield "  Обнаружена объединённая группа. Проверьте применение TILER_IR=0."
        if not last:
            yield "Есть только итоговый замер при закрытии очереди."
            continue
        yield f"Последний замер под нагрузкой +{last['seconds']:g} с · МиБ (последнее / пик / изменение с начала)"
        for key, label in METRICS.items():
            if key in last["mib"]:
                change = proc["delta_mib"].get(key)
                delta = f"{change:+g}" if change is not None else "?"
                yield f"  {label} · {last['mib'][key]:g} / {proc['peak_mib'][key]:g} / {delta}"
        if tiler := proc.get("tiler"):
            h = tiler["last"]
            yield (f"Tiler Heap · активных {h.get('live', '?')} · пик {h.get('peak', '?')} · "
                   f"обновлений {h.get('renew', '?')} · синхронных освобождений {h.get('term_sync', '?')} · "
                   f"пик очереди освобождения {h.get('termq_max', '?')}")
            if test["state"] == "single" and "PANVK_KBASE_ASYNC_HEAP_TERM" in test["values"]:
                if h.get("termq_max", 0) > 0:
                    yield "  Очередь освобождения использовалась. Проверьте применение ASYNC_HEAP_TERM=0."
                elif h.get("termq_max") == 0 and h.get("term_sync", 0) > 0:
                    yield "  Синхронные освобождения без очереди согласуются с ASYNC_HEAP_TERM=0."
            recent = tiler["recent"]
            if "renew" in recent:
                yield (f"  За последние {recent['seconds']:g} с замеров · обновлений {recent['renew']} "
                       f"({recent['renew_per_second']:g}/с)")
            if "estimated_freed" in recent:
                yield (f"  Оценка освобождений Tiler Heap за этот интервал · {recent['estimated_freed']} "
                       f"({recent['estimated_freed_per_second']:g}/с)")
        if "min_available_mib" in proc:
            yield f"Минимум доступной системной памяти — {proc['min_available_mib']:g} МиБ."
    if data["processes"]:
        yield "Время отсчитывается от первого замера процесса. Рост расхода сам по себе не доказывает нехватку памяти."
        if data["faults"]:
            yield "Порядок замеров и ошибок из разных файлов по относительному времени не определяется."
