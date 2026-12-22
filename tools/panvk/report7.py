"""Read one dev7/dev8 journal and its sibling driver dump and root capture offline."""
import argparse
import collections
import json
from pathlib import Path
import re

POINTS = ("IDVS", "VT_DONE", "RUN_FRAGMENT", "FINISH_FRAGMENT", "QUERIES",
          "TS_VT", "TS_FS", "TS_C", "A", "B")
FLAGS = ("exec", "growable", "no_mmap", "exported", "imported", "gpu_uncached",
         "wb", "io_coherent", "csf_event", "no_zero")


def fields(line):
    return dict(x.split("=", 1) for x in line.split()[1:] if "=" in x)


def decode(status):
    # Reference KBase pre-v14 source encoding, arch 12 shader read LUT.
    src = status >> 16
    core, access, requester = src >> 9, (status >> 8) & 3, (src >> 4) & 15
    label = None
    if (status & 255) == 0xc1 and access == 2 and core < 32 and not src & 256:
        label = {6: "plr", 7: "fsdc"}.get(requester)
    return dict(status=f"0x{status:08x}", exception=hex(status & 255),
                access=("atomic", "execute", "read", "write")[access],
                source_id=hex(src), core_id=core, requester=requester, source=label)


def fault_vas(text, pid, ns):
    """Keep temporally adjacent Mali faults. Never substitute sideband or status."""
    result = []
    context = 0
    for line in text.splitlines():
        context = max(0, context - 1)
        if re.search(r'\b(?:mali\w*|kbase\w*|gpu|mmu)\b', line, re.I):
            context = 4
        if not context or re.search(r'ignoring|gpu page table update', line, re.I):
            continue
        m = re.search(r'\b(?:pid|tgid)\s*[:= ]\s*(\d+)', line, re.I)
        if m and int(m[1]) != pid:
            continue
        ts = re.search(r'\[\s*(\d+\.\d+)\]', line)
        if ts and abs(float(ts[1]) - ns/1e9) > 5:
            continue
        va = re.search(r'(?:\bfault(?:ing)?[ _-]*(?:(?:gpu |virtual )?addr(?:ess)?|va)|'
                       r'\bfault\b.{0,80}?(?:@|\bat\b|\bva\b)\s*(?:va\b|(?:virtual )?address\b)?|'
                       r'\bAS_FAULTADDRESS)\s*[:= ]*\s*(0x[0-9a-f]+)\b', line, re.I)
        if va:
            result.append(dict(va=hex(int(va[1], 16)), pid_match=bool(m),
                               time_match=bool(ts)))
    return result


def resource_name(r):
    pools = ("misc", "device", "shader", "command_stream", "command_descriptors",
             "command_tls", "device_tls", "descriptor_pool", "bc_raw", "utrace", "other")
    x = int(r["x"], 0)
    if r["kind"] == "POOL" and 0 <= x < len(pools):
        return pools[x]
    if r["kind"] == "VK":
        return {8: "memory", 9: "buffer", 10: "image", 23: "descriptor_set"}.get(x)


def lookup(va, dev, history, driver):
    matches = {}
    ranges = []
    for line in driver.splitlines():
        if not line.startswith(("ACTIVE ", "RETIRED ")):
            continue
        r = fields(line)
        if not {"y", "gpu", "bytes", "kind", "obj", "x", "seq"} <= r.keys():
            continue
        if int(r["y"], 0) != int(dev, 0):
            continue
        if int(r["gpu"], 0) <= va < int(r["gpu"], 0) + int(r["bytes"]):
            ranges.append((line.startswith("RETIRED"), r))
    for freed, r in ranges:
        if r["kind"] == "BO":
            matches[r["obj"], int(r["gpu"], 0)] = dict(
                freed=freed, flags=r["x"], seq=int(r["seq"]), size=int(r["bytes"]))
    for r in history:
        base = int(r["va"], 0)
        if r["dev"] != dev or not base <= va < base + int(r["bytes"]):
            continue
        key = r["obj"], base
        if r["op"] in ("alloc", "free"):
            # Retain generation boundaries even if the native pointer is reused.
            if r["op"] == "alloc" and key in matches and matches[key]["freed"] and matches[key]["seq"] < int(r["seq"]):
                matches[(r["obj"] + "-" + str(matches[key]["seq"]), base)] = matches[key]
            matches[key] = dict(freed=r["op"] == "free", flags=r["flags"],
                                seq=int(r["seq"]), size=int(r["bytes"]),
                                context_job=int(r["job"]), mono_ns=int(r["mono_ns"]))
        elif r["op"] in ("hold", "unmap", "unmap_error", "limit"):
            choices = [x for (_, b), x in matches.items() if b == base and x["freed"]]
            if choices:
                max(choices, key=lambda x: x["seq"])["quarantine"] = r["op"]
    hits = []
    for (obj, base), r in matches.items():
        flags = int(r["flags"], 0)
        kinds = [s for i, s in enumerate(FLAGS) if flags & (1 << i)]
        hits.append(dict(r, obj=obj, base=hex(base), offset=hex(va-base),
                         type=kinds or ["native"], associated=[
                             dict(kind=x["kind"], name=resource_name(x), type=x["x"], freed=freed)
                             for freed, x in ranges if x["kind"] != "BO"]))
    return sorted(hits, key=lambda x: -x["seq"])


def geometry(path, queue, job):
    """Match the observed wait, without equating a wait target with a faulting draw."""
    if not path.is_file() or not queue or not job:
        return None
    result = None
    with path.open(errors="replace") as src:
        for line in src:
            if not line.startswith(("EVENT kind=geom_use ", "EVENT kind=cs_regs ")):
                continue
            row = fields(line)
            try:
                if row["obj"] != queue["queue"] or int(row["y"], 0) != job:
                    continue
                addr, x, size = (int(row[k], 0) for k in ("gpu", "x", "bytes"))
            except (KeyError, ValueError):
                continue
            if row["kind"] == "geom_use":
                result = dict(job=job, geometry=hex(addr), first_chunk=hex(x),
                              chunk_size=size, observations=[])
            elif result and x == 1 and size & 255 == 0x58:
                offset = addr - int(result["first_chunk"], 0)
                hit = dict(info=hex(addr), data=hex(size >> 8),
                           in_first_chunk=0 <= offset < result["chunk_size"],
                           in_geometry=0 <= addr - int(result["geometry"], 0) < 65536)
                if hit not in result["observations"]:
                    result["observations"].append(hit)
    return result


def markers(queue, rows, job, mode):
    if mode not in ("MARKS", "WAIT_BEFORE", "WAIT_AFTER", "HEAP_ISOLATE"):
        return dict(state="disabled")
    if not queue:
        return dict(state="no_snapshot")
    visible = queue.get("guaranteed") == "1"
    by_pass = collections.defaultdict(list)
    for r in rows:
        stage, p = int(r["point"]), int(r["pass"])
        if (r["queue"] == queue["queue"] and job is not None and 0 < job < 2**32
                and int(r["job"]) == job and int(r["slot"]) == p % 8
                and 0 <= stage < len(POINTS)):
            by_pass[p].append(POINTS[stage])
    return dict(state="present" if by_pass else "no_marker",
                visibility="confirmed" if visible else "not_guaranteed",
                mapping={"1": "cpu_uncached", "2": "coherent"}.get(queue["visibility"], "unknown"),
                passes=dict(sorted(by_pass.items())))


def report(path, dmesg=None):
    text = path.read_text()
    lines = text.splitlines()
    if not lines or not lines[0].startswith("V7 "):
        raise ValueError("missing V7 header")
    header = fields(lines[0])
    pid = int(header["pid"])
    base = path.with_suffix("")
    if not base.name.endswith(f"-{pid}.log.panvk"):
        raise ValueError("PID mismatch")
    result = dict(config=header, state="no_snapshot")
    starts = [i for i, line in enumerate(lines) if line.startswith(("FAULT ", "CLOSE "))]
    if not starts:
        return result
    part = lines[starts[-1]:]
    rec = fields(part[0])
    crash = part[0].startswith("FAULT")
    complete = part[-1] == "END7"
    result.update(state="fault" if crash else "queue_closed", complete=complete,
                  event=rec, emitted_subqueue_jobs=int(rec["emitted"]))
    qs = [fields(l) for l in part if l.startswith("QUEUE ") and "pre2=" in l]
    q = next((q for q in qs if q["queue"] == rec["wait_queue"]), None)
    if not q and len(qs) == 1:
        q = qs[0]
    job = int(rec["target"]) or None
    if q:
        result["completed_vt_fs_c"] = [int(q[f"done{i}"]) for i in range(3)]
        result["pre_call"] = [int(q[f"pre{i}"]) for i in range(3)]
    if header["mode"] == "HEAP_ISOLATE":
        result["geometry_at_wait"] = geometry(base, q, job)
    result["wait_target"] = job
    result["queues"] = qs
    rows = [fields(l) for l in part if l.startswith("MARK ") and " job=" in l and l.split("=")[-1].isdigit()]
    result["markers"] = markers(q if complete else None, rows, job, header["mode"])
    if complete and rows:
        result["observed_marks"] = rows
    if not crash:
        return result
    result["fault"] = decode(int(rec["status"], 0)) if int(rec["status"], 0) else None
    history = [fields(l) for l in part if l.startswith("BO ") and " job=" in l]
    result["bo_counts"] = dict(collections.Counter(r["op"] for r in history))
    result["bo_ring_overwritten"] = max(0, int(rec["bo_events"]) - 32768)
    dmesg = dmesg or Path(str(base)+".crash") / "dmesg.txt"
    result["mmu"] = []
    if not dmesg.is_file() or not dmesg.stat().st_size:
        result["va_state"] = "dmesg_unavailable"
    else:
        matches = fault_vas(dmesg.read_text(errors="replace"), pid, int(rec["mono_ns"]))
        result["va_state"] = "candidates" if matches else "no_mmu_va"
        driver = base.read_text(errors="replace") if base.exists() else ""
        for m in matches:
            result["mmu"].append(dict(m, bo=lookup(int(m["va"], 0), rec["dev"], history, driver)))
    return result


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("journal", type=Path)
    parser.add_argument("--dmesg", type=Path)
    args = parser.parse_args()
    print(json.dumps(report(args.journal, args.dmesg), indent=2, ensure_ascii=False))
