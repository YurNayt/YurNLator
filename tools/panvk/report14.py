"""Compare two submissions using dev14–dev17 FS metadata, without reading resource data."""
import argparse
from collections import Counter
from pathlib import Path
import struct

if __package__:
    from .report13 import ITEM, allocations, blocks, fields, locate, records
else:
    from report13 import ITEM, allocations, blocks, fields, locate, records

OPS = {0: "unobserved", 1: "user", 2: "ioctl_ok", 3: "ioctl_error"}


POLICY = {0: "unknown", 1: "coherent", 2: "uncached", 3: "cached", 4: "dma"}
CLEAN = {0: "none", 1: "ok", 2: "error", 3: "repeat", 4: "limit"}


def cpu_status(sample):
    if not sample or not sample[1]:
        return "unmapped"
    mode = sample[3]
    return POLICY.get(mode >> 8 & 255, "?") + "/" + CLEAN.get(mode >> 16, "?")


def passes15(part, queue, job):
    # A and B have this meaning only with the dev15 FS wait enabled.
    passes = {}
    for line in part:
        if not line.startswith("MARK "):
            continue
        r = fields(line)
        if int(r["queue"], 0) != queue or int(r["job"]) != (job & 0xffffffff):
            continue
        ordinal = int(r["pass"])
        if ordinal % 8 == int(r["slot"]):
            passes.setdefault(ordinal, set()).add(int(r["point"]))
    labels = [(1, "tiling"), (8, "before_run"), (2, "issued"), (9, "iterators_done"),
              (3, "finish"), (4, "queries")]
    for ordinal, points in sorted(passes.items()):
        visible = [name for i, name in labels if i in points]
        if visible:
            yield f"FS={job} pass={ordinal} visible={','.join(visible)}"


def signature(code, rows):
    # Ignore addresses but keep registers, opcodes and scalar constants.
    commands = tuple(w & ~((1 << 48) - 1) if w >> 56 == 1 and w & ((1 << 48) - 1) >= 4096
                     else w for w, in struct.iter_unpack("<Q", code))
    layout = tuple((k, n, raw[:16] + raw[24:] if k == 2 else raw[:8] + raw[16:])
                   for k, _, n, _, raw in rows if k in (2, 9))
    return commands, layout


def samples(rows, kind):
    return {src: struct.unpack("<4Q", data)
            for k, _, _, src, data in rows if k == kind}


def compare(rows, previous, live, flags):
    textures = {src: struct.unpack_from("<HH", raw, 4)
                for k, _, _, src, raw in rows if k == 2}
    planes = Counter()
    for k, va, length, src, raw in rows:
        if k not in (14, 17, 18) or src not in textures:
            continue
        w, h = textures[src]
        state = {17: "unreadable", 18: "unsupported"}.get(k, locate(live, va, length))
        planes[f"texture {w+1}x{h+1} plane={raw[0] >> 4} data={va:#x} bytes={length} {state}"] += 1
    for desc, count in planes.items():
        yield f"{desc} refs={count}"
    before, after = samples(rows, 15), samples(rows, 16)
    prev = samples(previous, 16)
    old_slots = [src for k, _, _, src, _ in previous if k == 9]
    buffers = [(va, length, src) for k, va, length, src, _ in rows if k == 9]
    for i, (va, length, src) in enumerate(buffers):
        a, b = before.get(src), after.get(src)
        old = prev.get(old_slots[i]) if i < len(old_slots) else None
        stage = frame = "unknown"
        if a and b and a[1] and b[1]:
            stage = ("remapped" if a[1] != b[1] else
                     "same" if a[0] == b[0] else "changed")
        if old and b and old[1] and b[1]:
            frame = "same" if old[0] == b[0] else "changed"
        op = OPS.get(b[3] & 255, "?") if b and b[1] else "unknown"
        bo = next((seq for base, size, seq in live if base <= va < base + size), None)
        yield (f"buffer[{i}] va={va:#x} sampled={min(length,512)}/{length} "
               f"previous={frame} before_submit={stage} clean={op} flags={flags.get(bo,'?')} "
               f"cpu={cpu_status(a)} range={locate(live, va, length)}")


def details17(code, rows, live):
    # v12 CS RUN_FRAGMENT, opcode 7, tile order in bits 4..7.
    orders = {0: "Z", 1: "horizontal", 2: "vertical", 5: "reverse-H", 6: "reverse-V"}
    runs = [(w >> 4) & 15 for w, in struct.iter_unpack("<Q", code) if w >> 56 == 7]
    yield "RUN_FRAGMENT orders=" + ",".join(orders.get(n, str(n)) for n in runs)
    for k, va, length, ordinal, data in rows:
        if k == 21:
            width, height, tile, alloc, samples, targets, layers, order = struct.unpack("<8I", data)
            yield (f"pass={ordinal} fb={width}x{height} tile_px={tile} tile_rt_B={alloc} "
                   f"samples={samples} rt={targets} layers={layers} plan={orders.get(order, order)} "
                   f"fbd={va:#x} bytes={length} range={locate(live, va, length)}")
        elif k == 20:
            regs, tls, draws = struct.unpack_from("<3I", data)
            yield (f"pass={ordinal} shader={va:#x} bytes={length} regs={regs} tls={tls} "
                   f"draws={draws} range={locate(live, va, length)}")


def analyze(path):
    lines = path.read_text().splitlines()
    start = next((i for i in reversed(range(len(lines))) if lines[i].startswith("FAULT ")), None)
    if start is None:
        yield "Нет снимка FAULT"
        return
    fault = fields(lines[start])
    part = lines[start+1:]
    events = [fields(line) for line in part if line.startswith("BO ")]
    if len(events) < int(fault["bo_events"]) or "END7" not in part:
        yield "История BO неполная"
    events = [r for r in events if int(r["dev"], 0) == int(fault["dev"], 0)]
    flags = {int(r["seq"]): r["flags"] for r in events if r["op"] == "alloc"}
    by_job, code = {}, {}
    for tag, seq, gpu, obj, x, y, data in blocks(path.with_suffix(".raw")):
        if tag == b"fs13_root" and len(data) == y * 8:
            code[seq] = (gpu, obj, data)
        if tag != b"fs13_items" or seq not in code or code[seq][:2] != (gpu, obj):
            continue
        if len(data) != x * ITEM.size:
            raise ValueError("Повреждены данные FS")
        rows = list(ITEM.iter_unpack(data))
        for kind, addr, size, job, _ in rows:
            if kind == 19 and addr == gpu and size == len(code[seq][2]):
                by_job[obj, job] = (seq, rows, y)
    emits = {}
    flushes = drains = 0
    for r in records(path.with_suffix(".flight")):
        if r.tag == "emit" and r.x == 1:
            emits[r.obj, r.y] = r
        elif r.tag == "fs_flush14":
            flushes += 1
        elif r.tag == "fs_drain16":
            drains += 1
    yield f"extra_flush={fields(lines[0]).get('extra_flush')} recorded_flushes={flushes}"

    config = fields(lines[0])
    if "fs_wait" in config:
        yield f"fs_wait={config['fs_wait']} cpu_sync={config.get('cpu_sync')}"

    if "fs_drain" in config:
        yield f"fs_drain={config['fs_drain']} recorded_drains={drains}"

    def match(key):
        if key not in by_job or key not in emits:
            return False
        seq = by_job[key][0]
        gpu, _, data = code[seq]
        e = emits[key]
        return e.seq > seq and e.gpu == gpu and e.size == len(data)

    for line in part:
        if not line.startswith("QUEUE "):
            continue
        q = fields(line)
        obj = int(q["queue"], 0)
        job = int(q["done1"]) + 1
        if job > int(q["emitted1"]):
            continue
        key = (obj, job)
        if config.get("fs_wait") == "1":
            yield from passes15(part, obj, job)
        if not match(key):
            yield f"FS={job} нет связанного снимка dev14"
            continue
        seq, rows, clipped = by_job[key]
        target = signature(code[seq][2], rows)
        previous, prev_job = [], None
        for other in sorted((k for k in by_job if k[0] == obj and k[1] < job), reverse=True):
            s, candidate, cut = by_job[other]
            if not clipped and not cut and match(other) and signature(code[s][2], candidate) == target:
                previous, prev_job = candidate, other[1]
                break
        yield f"queue={obj:#x} FS={job} previous_FS={prev_job} clipped={clipped}"
        if "fs_wait" in config:
            counts = Counter(cpu_status(sample) for sample in samples(rows, 15).values())
            yield f"records={len(rows)} CPU={dict(counts)}"
        live = allocations(events, emits[key].seq)
        if "fs_horizontal" in config:
            yield f"fs_horizontal={config['fs_horizontal']}"
            yield from details17(code[seq][2], rows, live)
        yield from compare(rows, previous, live, flags)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("journal", type=Path)
    print("\n".join(analyze(parser.parse_args().journal)))
