"""Wine process evidence. Never infer parentage from adjacent lines or command text."""
import re
from collections import Counter
from .guidance import CODES, exit_status
from .diagnostics import CRASH, INTERRUPTED

EXE_LOAD = re.compile(r'\bloaded\s+(?:module\s+)?L?"([^"]+\.exe)"', re.I)
CHILD = re.compile(r'(?:NtCreateUserProcess L?"[^"]+\.exe"|CreateProcessInternalW started process) pid ([\da-f]+) tid ([\da-f]+)\b', re.I)
EXIT = re.compile(r'NtTerminateProcess handle 0x(?:f{8}|f{16}), exit_code (-?(?:0x)?[\da-f]+)\b', re.I)
CREATED = re.compile(r'NtCreateUserProcess L?"([^"]+\.exe)" pid ([\da-f]+) tid ([\da-f]+)\b', re.I)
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

    @staticmethod
    def identity(row):
        return row.pid.lower() if row.pid else "TID " + row.tid.lower()

    def touch(self, row):
        if row.source == "wine" and row.time and row.tid:
            item = self.active.get(self.identity(row))
            if item and "exit_code" not in item:
                item["last_seen"] = row.time

    def observe(self, row, signature):
        if row.source != "wine" or not (row.pid or row.tid):
            return
        pid = self.identity(row)
        child = child_pid(row)
        if child:
            self.parents[child] = (pid, row.reference)
        if row.channel == "process" and (created := CREATED.match(row.message)):
            path = created[1].replace("\\", "/")
            child_key = created[2].lower() if row.pid else "TID " + created[3].lower()
            child_item = dict(system=bool(re.search(r"c:/+windows/", path, re.I)),
                              exe=path.split("/")[-1], pid=child_key, parent_pid=pid,
                              created_at=row.reference, loaded_at=None, start=row.time, events=[])
            self.active[child_key] = child_item
            self.items.append(child_item)
        name = executable(row)
        item = self.active.get(pid)
        if name and item and item["exe"].casefold() == name.casefold() and not item["loaded_at"]:
            item.update(loaded_at=row.reference, start=row.time or item["start"], exe=name)
            self.parents.pop(pid, None)
        if name and (not item or item["exe"] != name or "exit_code" in item):
            parent, ref = self.parents.pop(pid, (None, None))
            path = EXE_LOAD.search(row.message)[1].replace("\\", "/")
            system = bool(re.search(r"c:/+windows/", path, re.I))
            item = dict(exe=name, system=system, pid=pid, parent_pid=parent, created_at=ref,
                        loaded_at=row.reference, start=row.time, events=[])
            self.active[pid] = item
            self.items.append(item)
        if item and row.level == "err" and CRASH.search(row.message):
            item.setdefault("crash_at", row.reference)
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


def game_summary(items, dxvk):
    candidates = [p for p in items if (p.get("loaded_at") or p.get("created_at")) and not p["system"]
                  and p["exe"].lower() not in ("winhandler.exe", "wineserver.exe", "wineboot.exe")]
    if not candidates:
        return None
    launcher = next((p for p in reversed(candidates) if p["exe"].lower() == "launcher.exe"), None)
    game = next((p for p in reversed(candidates) if p["exe"].lower() == dxvk.get("game", "").lower()), None)
    if not game and launcher:
        game = next((p for p in candidates if p["parent_pid"] == launcher["pid"]), None)
        if not game:
            # Old logs omit PIDs. Do not invent a parent relationship.
            game = next((p for p in candidates if p is not launcher), None)
    game = game or launcher or candidates[0]
    code = game.get("exit_code")
    if game.get("crash_at") or exit_status(code) in CODES or (code and re.fullmatch(r"(?:0x)?c[0-9a-f]{7}", code, re.I)):
        status = "падение" + (f" с кодом {code}" if code else "")
    elif code is not None:
        status = f"самозавершение с кодом {code}"
    else:
        status = "обрыв — " + INTERRUPTED
    elapsed = game.get("elapsed_seconds")
    if elapsed is None and game.get("last_seen") and game["start"]:
        elapsed = round(max(0, float(game["last_seen"]) - float(game["start"])), 3)
    return dict(exe=game["exe"], pid=game["pid"], elapsed_seconds=elapsed,
                incomplete=code is None, finished_as=status, exit_code=code)
