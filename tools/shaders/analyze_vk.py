"""Offline Vulkan/KBase correlation. Reads only local numeric diagnostic records."""
import argparse
import collections
import datetime as dt
import json
from pathlib import Path
import re


FAULT = re.compile(
    r"^(\d\d-\d\d \d\d:\d\d:\d\d\.\d+)\s+(\d+)\s+\d+\s+.*?CSF group (\d+) fatal error:"
    r" status (0x[\da-fA-F]+).*?sideband (0x[\da-fA-F]+)"
)


def fields(line):
    return dict(re.findall(r"(\w+)=([^\s]+)", line))


def read_faults(paths):
    rows = collections.defaultdict(set)
    for path in paths:
        with path.open(errors="replace") as stream:
            for line in stream:
                match = FAULT.match(line)
                if match:
                    stamp, pid, group, status, addr = match.groups()
                    rows[int(pid)].add((stamp, int(group), status, int(addr, 16)))
    return rows


def nearest_fault(rows, wall):
    # Android logcat omits the year. Use the same time zone as the device.
    candidates = []
    for stamp, group, status, addr in rows:
        for year in (wall.year - 1, wall.year, wall.year + 1):
            try:
                local = dt.datetime.strptime(f"{year}-{stamp}", "%Y-%m-%d %H:%M:%S.%f")
            except ValueError:
                continue
            lag = (wall - local).total_seconds()
            if -0.25 <= lag <= 15:
                candidates.append((lag, group, status, addr))
    if not candidates:
        return None
    lag, _, status, addr = min(candidates, key=lambda x: (abs(x[0]), x[1]))
    groups = sorted({g for t, g, s, a in candidates
                     if s == status and a == addr and abs(t - lag) < 0.02})
    return dict(status=status, sideband=hex(addr), groups=groups, before_dump_ms=round(lag * 1000, 3))


def match_address(records, address):
    matches = []
    for row in records:
        base = int(row["gpu"], 0)
        if base and base <= address < base + int(row["bytes"]):
            matches.append(dict(buffer_seq=int(row["buffer_seq"]), memory_seq=int(row["memory_seq"]),
                                offset=address - base, retired_seq=int(row["retired_seq"])))
    return matches


def analyze(text, faults, utc_offset=None):
    # Use only a complete device-loss snapshot. Earlier pool errors can have
    # completely different resource lifetimes and must not be joined to it.
    blocks = re.findall(r"^BEGIN .*?^END$", text, re.M | re.S)
    snapshot = next((b for b in reversed(blocks) if "\ntrigger code=-4 " in b), None)
    if not snapshot:
        return {"error": "no_complete_device_loss", "snapshots": len(blocks)}
    lines = snapshot.splitlines()
    head = fields(lines[0])
    pid = int(head["pid"])
    wall = float(fields(lines[1])["CLOCK_REALTIME"])
    local = (dt.datetime.fromtimestamp(wall) if utc_offset is None else
             dt.datetime.fromtimestamp(wall + 3600 * utc_offset, dt.timezone.utc).replace(tzinfo=None))
    fault = nearest_fault(faults.get(pid, ()), local)
    trigger = next(l for l in lines if l.startswith("seq=" + head["seq"] + " "))
    event = fields(trigger)
    targets = sorted({int(x) for x in re.findall(r"\b(?:submit_seq|signal_submit)=(\d+)", trigger)} - {0})
    checks = collections.Counter()
    memory, types, addresses, submits = {}, {}, [], {}
    memory_summary = {}
    batch = None
    for line in lines:
        if line.startswith("TYPE "):
            row = fields(line)
            types[row["index"]] = {k: int(row[k]) for k in ("visible", "cached", "coherent")}
        elif line.startswith("MEMORY "):
            memory_summary = fields(line)
        elif line.startswith("ALLOC "):
            row = fields(line)
            memory[int(row["memory_seq"])] = row
        elif line.startswith("BDA "):
            addresses.append(fields(line))
        elif line.startswith("CHECK "):
            checks[line.split()[1]] += 1
        elif line.startswith("SUBMIT "):
            batch = int(fields(line)["submit_seq"])
            submits[batch] = dict(seq=batch, draws=0, dispatches=0, stages=[], allocations=set(),
                                  buffers=set(), gaps=0, truncated="truncated=1" in line)
        elif line.startswith("END_SUBMIT") and batch is not None:
            submits[batch]["gaps"] = sum(int(x) for x in fields(line).values())
            batch = None
        elif batch is not None and line.startswith(("CMD ", "UPDATE ")):
            rec = submits[batch]
            rec["truncated"] |= "truncated=1" in line
            rec["allocations"].update(map(int, re.findall(r"\bmemory_seq=(\d+)", line)))
            rec["buffers"].update(map(int, re.findall(r"\bbuffer_seq=(\d+)", line)))
            if line.startswith("CMD "):
                command = line.split()[2]
                if command.startswith(("vkCmdDraw", "vkCmdDispatch")):
                    rec["dispatches" if command.startswith("vkCmdDispatch") else "draws"] += 1
                    rec["stages"].append(fields(line).get("shaderStages"))
    relevant = [submits[x] for x in targets if x in submits]
    if not targets:
        relevant = list(submits.values())  # context only, no attribution
    used = set()
    for rec in submits.values():
        if rec in relevant:
            used.update(rec["allocations"])
        rec["allocations"] = sorted(rec["allocations"])
        rec["buffers"] = sorted(rec["buffers"])
        rec["stages"] = dict(collections.Counter(v or "unknown" for v in rec["stages"]))
    allocations = []
    for generation in sorted(used):
        a = memory.get(generation)
        if not a:
            allocations.append({"seq": generation, "live_record": False})
            continue
        row = dict(seq=generation, bytes=int(a["bytes"]), properties=types.get(a["type"]),
                   mapped=int(a["map_seq"]) > int(a["unmap_seq"]),
                   last_flush=int(a["flush_seq"]), last_invalidate=int(a["invalidate_seq"]))
        allocations.append(row)
    matches = match_address(addresses, int(fault["sideband"], 0)) if fault else []
    for match in matches:
        match["referenced_in"] = [s for s, rec in submits.items() if match["buffer_seq"] in rec["buffers"]]
    return dict(pid=pid, call=trigger.split()[3], duration_ms=round(int(event["duration_ns"]) / 1e6, 3),
                fault=fault, observed_addresses=len(addresses), address_matches=matches,
                linked_submits=targets, outside_history=[x for x in targets if x not in submits],
                checks=dict(checks), memory_summary=memory_summary, allocations=allocations,
                recent=list(submits.values()), truncated_lines=snapshot.count("truncated=1"))


def analyze_driver(text, pid):
    """Sideband is a candidate value, never assume that it is a fault VA."""
    lines = text.splitlines()
    if not lines or not lines[0].startswith("DRIVER ") or lines[-1] != "END_DRIVER":
        return {"error": "incomplete_driver_dump"}
    head = fields(lines[0])
    if head.get("v") != "1" or head.get("pid") != str(pid):
        return {"error": "driver_version_or_pid_mismatch"}
    pools = ("misc", "device", "shader", "command_stream", "command_descriptors",
             "command_tls", "device_tls", "descriptor_pool", "bc_raw", "utrace", "other")
    objects = {8: "memory", 9: "buffer", 10: "image", 23: "descriptor_set"}
    events = collections.deque(maxlen=32)
    hits, refs = [], []
    counts = collections.Counter()
    try:
        candidate = int(head["sideband"], 0)
        for line in lines[1:-1]:
            row = fields(line)
            state = line.split()[0]
            base, size = int(row["gpu"], 0), int(row["bytes"])
            x = int(row["x"], 0)
            hit = candidate != 0 and base <= candidate < base + size
            if state == "EVENT":
                counts[row["kind"]] += 1
                events.append(row)
                if hit or (candidate and (candidate == base or
                        (row["kind"] in ("vs", "fs", "descriptor") and candidate == x))):
                    refs.append(row)
            elif state in ("ACTIVE", "RETIRED") and row["y"] == head["dev"] and hit:
                if row["kind"] == "VK":
                    row["type"] = objects.get(x, str(x))
                if row["kind"] == "POOL" and 0 <= x < len(pools):
                    row["type"] = pools[x]
                hits.append(dict(row, state=state, offset=candidate - base))
    except (ValueError, KeyError, IndexError):
        return {"error": "invalid_driver_dump"}
    return dict(header=head, candidate_ranges=hits, event_counts=dict(counts),
                candidate_events=refs[-16:], recent=list(events))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path)
    parser.add_argument("-n", type=int, default=1, help="number of latest dumps")
    parser.add_argument("--utc-offset", type=float, help="device UTC offset in hours if different from host")
    args = parser.parse_args()
    if args.n < 1:
        parser.error("-n must be positive")
    root = args.directory
    sessions = {}
    for pattern in ("vk-errors-*.log", "vk-errors-*.log.panvk"):
        for path in root.glob(pattern):
            key = path.with_suffix("") if path.suffix == ".panvk" else path
            sessions[key] = max(sessions.get(key, 0), path.stat().st_mtime_ns)
    dumps = sorted(sessions, key=sessions.get, reverse=True)
    if not dumps:
        parser.error("no vk-errors files")
    paths = list(root.glob("launcher_*.panvk*.log")) + list(root.glob("logcat*.txt*"))
    faults = read_faults(p for p in paths if p.is_file())
    for path in dumps[:args.n]:
        report = {"file": path.name}
        if path.is_file():
            report.update(analyze(path.read_text(errors="replace"), faults, args.utc_offset))
        else:
            report["error"] = "missing_layer_snapshot"
        driver = Path(str(path) + ".panvk")
        if driver.is_file():
            pid = report.get("pid", path.stem.rsplit("-", 1)[-1])
            report["driver"] = analyze_driver(driver.read_text(errors="replace"), pid)
        wrapper = path.with_name(path.stem.rsplit("-", 1)[0] + ".wrapper.txt")
        if wrapper.is_file():
            report["wrapper_session_file"] = wrapper.name
        print(json.dumps(report))


if __name__ == "__main__":
    main()
