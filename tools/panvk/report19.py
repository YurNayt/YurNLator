"""Correlate dev19 CPU framebuffer snapshots, BO lifetimes and queue progress."""
import argparse
from pathlib import Path
import struct

if __package__:
    from .report7 import decode, fields
    from .report13 import ITEM, allocations, blocks, locate, records
    from .report18 import analyze as baseline
else:
    from report7 import decode, fields
    from report13 import ITEM, allocations, blocks, locate, records
    from report18 import analyze as baseline


def snapshot(rows, stage, va, size, ordinal):
    meta = [raw for k, addr, n, p, raw in rows
            if (k, addr, n, p) == (stage, va, size, ordinal)]
    if len(meta) != 1 or not 0 < size <= 1024:
        return None, None
    seq, gen, bo, valid = struct.unpack("<4Q", meta[0])
    if not valid:
        return None, None
    data = bytearray()
    for k, addr, n, p, raw in rows:
        if k != stage + 3 or p != ordinal or not va <= addr < va + size:
            continue
        if addr != va + len(data) or n != min(32, size - len(data)):
            return None, None
        data.extend(raw[:n])
    return ((seq, gen, bo), bytes(data)) if len(data) == size else (None, None)


def changes(a, b):
    if a is None or b is None or len(a) != len(b):
        return "unknown"
    diff = [f"{i:#x}" for i in range(0, len(a), 4) if a[i:i+4] != b[i:i+4]]
    return ",".join(diff) or "same"


def pointers(data):
    # Mesa genxml/v12.xml, Framebuffer Parameters and RGB Render Target.
    for name, off in (("samples", 16), ("frame_dcd", 24), ("tiler", 56)):
        yield name, struct.unpack_from("<Q", data, off)[0]
    count = 1 + ((struct.unpack_from("<I", data, 44)[0] >> 19) & 15)
    start = 128 + 64 * ((struct.unpack_from("<I", data, 48)[0] >> 21) & 1)
    if start + 64 * count != len(data):
        return
    for i in range(count):
        off = start + i * 64
        a, b = struct.unpack_from("<II", data, off)
        if not a & 0x100000f and b & 1 and (b >> 8) & 15 in (1, 2, 8):
            yield f"rt{i}", struct.unpack_from("<Q", data, off + 32)[0]


def frames(path):
    roots = {}
    emits = {(r.obj, r.y): r for r in records(path.with_suffix(".flight"))
             if r.tag == "emit" and r.x == 1}
    for tag, seq, gpu, q, x, y, data in blocks(path.with_suffix(".raw")):
        if tag == b"fs13_root" and len(data) == y * 8:
            roots[seq, gpu, q] = len(data)
        if tag != b"fs13_items" or len(data) != x * ITEM.size:
            continue
        rows = list(ITEM.iter_unpack(data))
        for kind, addr, size, job, _ in rows:
            if kind != 19 or addr != gpu or roots.get((seq, gpu, q)) != size:
                continue
            e = emits.get((q, job))
            if e and e.seq > seq and (e.gpu, e.size) == (gpu, size):
                yield q, job, rows, y


def analyze(path):
    yield from baseline(path)
    lines = path.read_text().splitlines()
    cfg = next((fields(s) for s in lines if s.startswith("CONFIG19 ")), {})
    if cfg.get("PANVK_YDC_FBD19") != "1":
        yield "FBD19 off"
        return
    yield f"FBD19 on WAIT19={cfg['PANVK_YDC_WAIT19']}"
    start = next((i for i in reversed(range(len(lines))) if lines[i].startswith("FAULT ")), None)
    if start is None:
        return
    fault = fields(lines[start])
    status = decode(int(fault["status"], 0))
    if status["exception"] == "0xc1":
        yield f"TRANSLATION_FAULT_L1 access={status['access']} source_id={status['source_id']}"
    part = lines[start+1:]
    events = [fields(s) for s in part if s.startswith("BO ")]
    complete = len(events) == int(fault["bo_events"]) and "END7" in part
    events = [r for r in events if int(r["dev"], 0) == int(fault["dev"], 0)]
    if not complete:
        yield "BO history incomplete"
    final = allocations(events, float("inf"))
    jobs = {(q, j): (rows, cut) for q, j, rows, cut in frames(path)}
    for q in (fields(s) for s in part if s.startswith("QUEUE ")):
        obj, job = int(q["queue"], 0), int(q["done1"]) + 1
        if job > int(q["emitted1"]):
            continue
        rows, cut = jobs.get((obj, job), ([], None))
        yield f"queue={obj:#x} FS={job} clipped={cut}"
        sync = next((struct.unpack("<4Q", raw) for k, _, _, j, raw in rows
                     if k == 28 and j == job), None)
        if sync:
            yield "pre_emit VT/FS/C=" + "/".join(map(str, sync[1:]))
        plans = [r for r in rows if r[0] == 21]
        if not plans:
            yield "Нет привязанного снимка FBD"
        for _, va, size, p, info in plans:
            (ma, a), (mb, b), (mc, c) = (snapshot(rows, k, va, size, p) for k in (22, 23, 24))
            yield (f"pass={p} FBD={va:#x} size={size} pack→root={changes(a,b)} "
                   f"root→submit={changes(b,c)} map={mb and mb[1:]}→{mc and mc[1:]}")
            if sync:
                for (other, j), (prev, _) in jobs.items():
                    if other == obj and sync[2] < j < job and any(
                            k == 21 and addr < va + size and va < addr + n for k, addr, n, _, _ in prev):
                        yield f"overlap_at_submit FS={j} (completion page lag possible)"
            stages = [allocations(events, m[0]) if m else None for m in (ma, mb, mc)] + [final]
            def lifetime(addr, n):
                return " → ".join(locate(s, addr, n) if s is not None else "?" for s in stages)
            yield "BO pack/root/submit/fault " + lifetime(va, size)
            if mb and mc and mb[1:] != mc[1:]:
                yield "FBD mapping changed before submit"
            if complete and mc:
                before = locate(stages[2], va, size)
                after = locate(final, va, size)
                if before.startswith("live ") and before != after:
                    yield "FBD BO changed or released after submit"
            if c is None or len(c) < 128:
                yield "FBD unavailable at submit"
                continue
            w, h = struct.unpack_from("<HH", c, 32)
            yield f"FBD dimensions={w+1}x{h+1} plan={struct.unpack_from('<I',info)[0]}x{struct.unpack_from('<I',info,4)[0]}"
            for name, addr in pointers(c):
                yield f"{name}={addr:#x} {lifetime(addr, 1)}"


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("journal", type=Path)
    print("\n".join(analyze(parser.parse_args().journal)))
