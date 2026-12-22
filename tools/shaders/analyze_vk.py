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
    field_stats = collections.Counter()
    unmapped = collections.deque(maxlen=16)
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
    commands = []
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
                    args = fields(line)
                    rec["stages"].append(args.get("shaderStages"))
                    if all(k in args for k in ("begin_ns", "end_ns", "tid")):
                        commands.append(dict(submit=batch, call=command, **{
                            k: args.get(k) for k in ("cmd_seq", "shaderStages", "begin_ns", "end_ns", "tid")
                        }))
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
    return dict(pid=pid, commands=commands[-32:], call=trigger.split()[3], duration_ms=round(int(event["duration_ns"]) / 1e6, 3),
                fault=fault, observed_addresses=len(addresses), address_matches=matches,
                linked_submits=targets, outside_history=[x for x in targets if x not in submits],
                checks=dict(checks), memory_summary=memory_summary, allocations=allocations,
                recent=list(submits.values()), truncated_lines=snapshot.count("truncated=1"))


def driver_context(records, candidate, commands):
    """Correlate CPU recording, queue emission and the mapping snapshot separately."""
    from bisect import bisect_right

    def num(row, key):
        return int(row[key], 0)

    # Prefix maxima give a bounded lookup even for overlapping BO/pool/object ranges.
    def index(rows):
        starts, ends = [], []
        for lo, end in sorted((num(r, "gpu"), num(r, "gpu") + num(r, "bytes")) for r in rows):
            starts.append(lo)
            ends.append(max(end, ends[-1] if ends else 0))
        return starts, ends

    active, retired = index(records["ACTIVE"]), index(records["RETIRED"])

    def mapping(addr, size):
        if not addr:
            return "null"
        for state, (starts, ends) in (("active", active), ("retired", retired)):
            i = bisect_right(starts, addr) - 1
            if i >= 0 and ends[i] > addr:
                return state if ends[i] >= addr + size else state + "_overrun"
        return "unobserved"

    def check(row):
        addr = num(row, "gpu")
        return dict(row, mapping=mapping(addr, num(row, "bytes")),
                    sideband_match=bool(candidate and addr == candidate),
                    float_one_bits=addr == 0x3f800000)

    # The source of a slot may have been overwritten. Keep all versions until
    # the particular stream was enqueued, then resolve the latest known write.
    by_slot = collections.defaultdict(list)
    candidates = []
    field_stats = collections.Counter()
    unmapped = collections.deque(maxlen=16)
    for field in records["FIELD"]:
        slot = num(field, "slot")
        by_slot[slot].append((num(field, "seq"), field))
        if field["tag"] in ("2", "9", "16"):
            checked = check(field)
            field_stats[checked["mapping"]] += 1
            if checked["mapping"] not in ("active", "null"):
                unmapped.append(checked)
        if num(field, "gpu") in (candidate, 0x3f800000) and num(field, "gpu"):
            candidates.append(check(field))
    slots = sorted(by_slot)

    def prior(slot, limit):
        rows = by_slot.get(slot, ())
        i = bisect_right(rows, limit, key=lambda pair: pair[0])
        return rows[i-1][1] if i else None

    def resources(stage, limit):
        encoded = num(stage, "gpu")
        # PanVK stores the resource count in the low bits of an aligned SRT.
        table = encoded & ~63
        groups = []
        for i in range(encoded & 63):
            entry = prior(table + 16*i, num(stage, "seq"))
            if not entry or entry["tag"] != "16" or entry["obj"] != stage["obj"]:
                groups.append(dict(index=i, missing=True))
                continue
            base, size = num(entry, "gpu"), num(entry, "bytes")
            if not size:
                continue
            seen, suspects = 0, []
            start = bisect_right(slots, base - 1)
            for slot in slots[start:bisect_right(slots, base + size - 1)]:
                desc = prior(slot, limit)
                if not desc or desc["tag"] == "16" or (slot - base) % 32:
                    continue
                seen += 1
                if desc["tag"] not in ("2", "9"):
                    continue
                row = check(desc)
                if row["sideband_match"] or row["float_one_bits"] or row["mapping"] not in ("active", "null"):
                    suspects.append(row)
            groups.append(dict(index=i, address=hex(base), size=size, mapping=mapping(base, size),
                               observed=seen, slots=size // 32, suspect_count=len(suspects),
                               suspects=suspects[:8]))
        return groups

    pending = {}
    streams = {}
    shaders = collections.defaultdict(list)
    for row in records["BINARY"]:
        shaders[row["gpu"]].append(row)
    events = records["EVENT"]
    for row in events:
        kind = row["kind"]
        key = (row["obj"], row["x"])
        if kind == "stream":
            streams[(row["gpu"], row["x"])] = row
        elif kind == "emit":
            stream = streams.get((row["gpu"], row["x"]))
            pending[key] = dict(queue=row["obj"], subqueue=num(row, "x"), job=num(row, "y"),
                                stream=row["gpu"], command_buffer=stream["obj"] if stream else None,
                                emitted_ns=num(row, "mono_ns"))
        elif kind in ("done", "completion") and key in pending:
            pending[key]["observed_complete_through"] = num(row, "y")

    joined = []
    for cmd in commands[-32:]:
        begin, end = int(cmd["begin_ns"]), int(cmd["end_ns"])
        calls = [e for e in events if e["tid"] == cmd["tid"] and begin <= num(e, "mono_ns") <= end]
        if not calls:
            continue
        item = dict(command=cmd, stages=[], addresses=[], streams=[])
        for e in calls:
            kind = e["kind"]
            if kind in ("vs_code", "fs_code", "cs_code"):
                binary = next((b for b in reversed(shaders[e["gpu"]]) if num(b, "seq") < num(e, "seq")), None)
                item["stages"].append(dict(stage=kind[:2], code=e["gpu"], size=num(e, "bytes"),
                                           registers=num(e, "x"), tls=num(e, "y"),
                                           binary_id=binary["x"] if binary else None))
            if kind in ("index", "vb", "vs_spd", "fs_spd", "cs_spd", "vs_fau", "fs_fau", "tls"):
                item["addresses"].append(check(e))
            if kind not in ("vs", "fs", "cs"):
                continue
            later = []
            for stream in events:
                if stream["obj"] != e["obj"] or num(stream, "seq") <= num(e, "seq"):
                    continue
                if stream["kind"] == "begin":
                    break
                if stream["kind"] == "stream":
                    later.append(stream)
            item["streams"] = [s["gpu"] for s in later[:6]]
            limit = num(later[0] if later else e, "seq")
            item[kind + "_resources"] = resources(e, limit)
        joined.append(item)
    return dict(field_mappings_at_fault=dict(field_stats), unresolved_history=list(unmapped),
                trace=records["TRACE"][0], candidate_fields=candidates[-32:],
                candidate_field_count=len(candidates), latest_jobs=list(pending.values()),
                progress=[r for r in events if r["kind"] in ("markers", "scoreboard", "progress")][-9:],
                timed_commands=len(commands[-32:]), linked_commands=joined)


def analyze_driver(text, pid, commands=()):
    """Sideband is a candidate value, never assume that it is a fault VA."""
    lines = text.splitlines()
    if not lines or not lines[0].startswith("DRIVER ") or lines[-1] != "END_DRIVER":
        return {"error": "incomplete_driver_dump"}
    head = fields(lines[0])
    if head.get("v") not in ("1", "2") or head.get("pid") != str(pid):
        return {"error": "driver_version_or_pid_mismatch"}
    pools = ("misc", "device", "shader", "command_stream", "command_descriptors",
             "command_tls", "device_tls", "descriptor_pool", "bc_raw", "utrace", "other")
    objects = {8: "memory", 9: "buffer", 10: "image", 23: "descriptor_set"}
    events = collections.deque(maxlen=32)
    hits, refs = [], []
    records = collections.defaultdict(list)
    counts = collections.Counter()
    try:
        candidate = int(head["sideband"], 0)
        for line in lines[1:-1]:
            row = fields(line)
            state = line.split()[0]
            if state not in ("ACTIVE", "RETIRED") or row["y"] == head["dev"]:
                records[state].append(row)
            if state in ("FIELD", "TRACE", "BINARY"):
                continue
            base, size = int(row["gpu"], 0), int(row["bytes"])
            x = int(row["x"], 0)
            hit = candidate != 0 and base <= candidate < base + size
            if state == "EVENT":
                counts[row["kind"]] += 1
                events.append(row)
                # Queue counters and fault notifications are not address uses.
                if row["kind"] in ("scoreboard", "markers", "recoverable", "fatal_queue",
                                    "all_queues", "idvs", "idvs_offsets", "cs_regs"):
                    continue
                if hit or (candidate and (candidate == base or
                        (row["kind"] in ("vs", "fs", "descriptor") and candidate == x))):
                    refs.append(row)
            elif state in ("ACTIVE", "RETIRED") and row["y"] == head["dev"] and hit:
                if row["kind"] == "BO" and head["v"] == "2":
                    row["cpu_gpu_coherent"] = bool(x & (1 << 31))
                    row["noncoherent_list"] = bool(x & (1 << 30))
                if row["kind"] == "VK":
                    row["type"] = objects.get(x, str(x))
                if row["kind"] == "POOL" and 0 <= x < len(pools):
                    row["type"] = pools[x]
                hits.append(dict(row, state=state, offset=candidate - base))
        context = driver_context(records, candidate, commands) if head["v"] == "2" else {}
    except (ValueError, KeyError, IndexError, TypeError):
        return {"error": "invalid_driver_dump"}
    return dict(header=head, **context, candidate_ranges=hits, event_counts=dict(counts),
                candidate_events=refs[-16:], recent=list(events))


def analyze_csf(text, pid, subqueue):
    lines = text.splitlines()
    if not lines or not lines[0].startswith("CSF ") or lines[-1] != "END_CSF":
        return {"error": "incomplete_csf_dump"}
    head = fields(lines[0])
    if head.get("pid") != str(pid) or head.get("subqueue") != str(subqueue):
        return {"error": "csf_pid_or_subqueue_mismatch"}
    markers = {"0": "not_observed", "2": "enter", "4": "before_tiling_wait",
               "8": "after_tiling_wait", "16": "before_run", "32": "after_run",
               "64": "after_finish", "128": "before_finish", "256": "sync_issued"}
    ring = [fields(line)["gpu"] for line in lines if line.startswith("RING gpu=")]
    root = next((fields(line) for line in lines if line.startswith("ROOT job=")), {})
    ops = [line.split()[-1] for line in lines if line.startswith("OP index=")]
    return dict(header=head, fragment_stage=markers.get(head.get("fragment"), "unknown"),
                ring_available="RING unavailable" not in lines, ring_words=len(ring),
                first_gpu=ring[0] if ring else None, last_gpu=ring[-1] if ring else None,
                root=root, opcode_counts=dict(collections.Counter(ops)),
                fragment_indices=[i for i, op in enumerate(ops) if op.startswith("RUN_FRAGMENT")])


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
            report["driver"] = analyze_driver(driver.read_text(errors="replace"), pid, report.get("commands", []))
            for subqueue in range(3):
                csf = Path(f"{driver}.cs{subqueue}")
                if csf.is_file():
                    report.setdefault("csf", []).append(analyze_csf(
                        csf.read_text(errors="replace"), pid, subqueue))
        wrapper = path.with_name(path.stem.rsplit("-", 1)[0] + ".wrapper.txt")
        if wrapper.is_file():
            report["wrapper_session_file"] = wrapper.name
        print(json.dumps(report))


if __name__ == "__main__":
    main()
