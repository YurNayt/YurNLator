"""Wine process evidence. Never infer parentage from adjacent lines or command text."""
import re
from collections import Counter

EXE_LOAD = re.compile(r'\bloaded\s+(?:module\s+)?L?"([^"]+\.exe)"', re.I)
CHILD = re.compile(r'(?:NtCreateUserProcess L?"[^"]+\.exe"|CreateProcessInternalW started process) pid ([\da-f]+) tid ([\da-f]+)\b', re.I)
EXIT = re.compile(r'NtTerminateProcess handle 0x(?:f{8}|f{16}), exit_code (-?(?:0x)?[\da-f]+)\b', re.I)
QUERY = re.compile(r'NtQueryInformationProcess \(0x(?:f{8}|f{16}),\s*0x0*(7|1e|1f),', re.I)


def executable(row):
    if row.channel in ("loaddll", "module") and ".exe" in row.message.lower():
        match = EXE_LOAD.search(row.message)
        if match:
            return match[1].replace("\\", "/").split("/")[-1]


def child_pid(row):
    if row.channel == "process" and row.pid:
        match = CHILD.match(row.message)
        if match:
            return match[1].lower()


class ProcessHistory:
    def __init__(self):
        self.items = []
        self.active = {}
        self.parents = {}
        self.warnings = Counter()

    def observe(self, row, signature):
        if row.source != "wine" or not row.pid:
            return
        pid = row.pid.lower()
        child = child_pid(row)
        if child:
            self.parents[child] = (pid, row.reference)
        name = executable(row)
        item = self.active.get(pid)
        if name and (not item or item["exe"] != name or "exit_code" in item):
            parent, ref = self.parents.pop(pid, (None, None))
            item = dict(exe=name, pid=pid, parent_pid=parent, created_at=ref,
                        loaded_at=row.reference, start=row.time, events=[])
            self.active[pid] = item
            self.items.append(item)
        if row.level == "warn":
            key = (pid, row.channel, signature)
            if key not in self.warnings and len(self.warnings) >= 8192:
                return
            self.warnings[key] += 1
        if not item and row.channel == "process" and EXIT.match(row.message):
            item = dict(exe=f"PID {pid}", pid=pid, parent_pid=None, created_at=None,
                        loaded_at=None, start=None, events=[])
            self.active[pid] = item
            self.items.append(item)
        if not item:
            return
        if row.level == "warn":
            if self.warnings[key] != 1:
                return
            event = dict(kind="warning", channel=row.channel, signature=signature)
        elif row.channel == "process" and (match := QUERY.match(row.message)):
            event = dict(kind="query", info_class="0x" + match[1].lower())
        elif row.channel == "process" and (match := EXIT.match(row.message)):
            item.update(exit_code=match[1], exit_at=row.reference, end=row.time)
            if row.time and item["start"] and float(row.time) >= float(item["start"]):
                item["elapsed_seconds"] = round(float(row.time) - float(item["start"]), 3)
            return
        else:
            return
        event.update(reference=row.reference, time=row.time)
        item["events"].append(event)
        del item["events"][:-6]

    def repeated(self):
        return [dict(pid=pid, channel=channel, signature=sig, count=count)
                for (pid, channel, sig), count in self.warnings.most_common(20) if count >= 10]


def describe_exit(item):
    return f"{item['exe']} запросил собственное завершение с кодом {item['exit_code']}"
