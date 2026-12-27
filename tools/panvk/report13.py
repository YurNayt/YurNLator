"""Correlate the first outstanding FS submission with allocations and descriptors."""
import argparse
from collections import Counter
from pathlib import Path
import struct

if __package__:
    from .report7 import fields
    from .report9 import records
    from .unpack import HEADER
else:
    from report7 import fields
    from report9 import records
    from unpack import HEADER

ITEM = struct.Struct("<4Q32s")
KINDS = {2: "texture", 3: "table", 4: "table_unreadable", 5: "set",
         6: "set_unreadable", 9: "buffer"}


def blocks(path):
    with path.open("rb") as f:
        while header := f.read(HEADER.size):
            if len(header) != HEADER.size:
                raise ValueError("обрыв заголовка raw")
            tag, seq, gpu, obj, x, y, size = HEADER.unpack(header)
            tag = tag.rstrip(b"\0")
            if tag not in (b"root", b"fs13_root", b"fs13_items"):
                f.seek(size, 1)
                continue
            if size > (13312 * ITEM.size if tag == b"fs13_items" else 32768):
                raise ValueError("неверный размер блока")
            data = f.read(size)
            if len(data) != size:
                raise ValueError("обрыв данных raw")
            yield tag, seq, gpu, obj, x, y, data


def allocations(events, seq):
    live = {}
    for r in events:
        if int(r["seq"]) > seq:
            break
        if r["op"] == "alloc":
            live[r["obj"]] = (int(r["va"], 0), int(r["bytes"]), int(r["seq"]))
        elif r["op"] == "free":
            live.pop(r["obj"], None)
    return list(live.values())


def locate(live, va, size):
    if not va or not size:
        return "null/empty"
    for base, length, seq in live:
        if base <= va < base + length:
            state = "live" if size <= length - (va - base) else "overrun"
            return f"{state} BO#{seq} {base:#x}+{va-base:#x}/{length}"
    return "unknown"


def describe(path, events, emit):
    roots, items = {}, {}
    for tag, seq, gpu, obj, x, y, data in blocks(path):
        if gpu != emit.gpu or obj != emit.obj or seq >= emit.seq:
            continue
        if tag == b"fs13_items":
            if len(data) != x * ITEM.size:
                raise ValueError("повреждены записи fs13")
            items[seq] = (y, list(ITEM.iter_unpack(data)))
        elif (tag == b"fs13_root" or x == 1) and len(data) == emit.size == y * 8:
            roots[seq] = data
    if not roots:
        yield "Нет сохранённого полного потока"
        return
    seq = max(roots)
    clipped, rows = items.get(seq, (None, []))
    snap = allocations(events, seq)
    sent = allocations(events, emit.seq)
    final = allocations(events, float("inf"))

    def check(va, size):
        first, mid, last = (locate(a, va, size) for a in (snap, sent, final))
        return first if first == mid == last else f"{first} -> {mid} -> {last}"

    yield f"FS={emit.y} queue={emit.obj:#x} root={emit.gpu:#x} seq={seq} bytes={emit.size}"
    mappings = {idx: int.from_bytes(raw[:8], 'little') for k, _, _, idx, raw in rows if k == 1}
    for i, (word,) in enumerate(struct.iter_unpack("<Q", roots[seq])):
        reg, imm = word >> 48 & 255, word & ((1 << 48) - 1)
        if word >> 56 != 1 or imm < 4096:
            continue
        va = imm & ~63 if reg == 40 else imm
        yield f"  MOVE48[{i}] r{reg} raw={imm:#x} va={va:#x} {check(va, 1)} map={mappings.get(i,'?')}"
    if clipped is None:
        yield "Нет снимка дескрипторов dev13"
        return
    counts = Counter(KINDS[k] for k, *_ in rows if k in KINDS)
    yield f"clipped={clipped} counts={dict(counts)}"
    for kind, va, length, source, raw in rows:
        if kind in KINDS:
            yield (f"  {KINDS[kind]} source={source:#x} va={va:#x} bytes={length} "
                   f"{check(va, length)} raw={raw.hex()}")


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
    emits = {(r.obj, r.y): r for r in records(path.with_suffix(".flight"))
             if r.tag == "emit" and r.x == 1}
    for line in part:
        if line.startswith("QUEUE "):
            q = fields(line)
            job = int(q["done1"]) + 1
            if job > int(q["emitted1"]):
                continue
            emit = emits.get((int(q["queue"], 0), job))
            if emit is None:
                yield f"FS={job} нет события отправки"
            else:
                yield from describe(path.with_suffix(".raw"), events, emit)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("journal", type=Path)
    print("\n".join(analyze(parser.parse_args().journal)))
