"""Reconcile the last GPU tiler snapshot with the first pending FS job."""
import argparse
from pathlib import Path
import struct

if __package__:
    from .report19 import analyze as prior, allocations, changes, fields, frames, locate, records, snapshot
else:
    from report19 import analyze as prior, allocations, changes, fields, frames, locate, records, snapshot


def nested(rows, p, base):
    return [(kind-base, va, size, data[:size]) for kind, va, size, src, data in rows
            if src == p and base <= kind < base+8]


def preload(rows, p, fb, live):
    mode = (fb[0] >> 3) & 7
    yield f"pre_frame_1={mode} ({ {0:'never', 1:'always', 2:'intersect', 3:'early_zs_always', 4:'early_zs_intersect'}.get(mode, '?') })"
    if not mode:
        return
    root, sent = (nested(rows, p, b) for b in (30, 40))
    dcd = struct.unpack_from("<Q", fb, 24)[0] + 128
    parts = [d for k, va, n, d in sent if k < 4 and va == dcd + k*32 and n == 32]
    if len(parts) != 4:
        yield "ZS DCD unavailable"
        return
    draw = struct.unpack("<16Q", b"".join(parts))
    yield f"ZS DCD={dcd:#x} root→submit={changes(b''.join(d for k,_,_,d in root if k<4), b''.join(parts))}"
    for label, addr, length in (("depth_stencil", draw[5], 32), ("resources", draw[12] & ~63, 16*(draw[12]&63)),
                                ("shader", draw[13], 32), ("tls", draw[14], 1),
                                ("fau", draw[15] & ((1<<56)-1), (draw[15]>>56)*8)):
        yield f"ZS {label}={addr:#x} {locate(live, addr, length)}"
    for k, va, n, data in sent:
        if k < 4:
            continue
        old = next((d for tag, a, sz, d in root if (tag,a,sz)==(k,va,n)), None)
        yield f"ZS { {4:'SPD',5:'table',6:'descriptor',7:'plane'}[k] }={va:#x} root→submit={changes(old,data)}"
        if k == 4:
            code = struct.unpack_from("<Q", data, 8)[0]
            yield f"ZS binary={code:#x} {locate(live,code,1)}"
        if k == 7 and data[0] & 15 == 10 and data[0] >> 4 in (1,4,5,6,10):
            packed = struct.unpack_from("<Q", data, 8)[0]
            addr = packed & ((1<<48)-1)
            length = (packed >> 48 << 32) | struct.unpack_from("<I", data, 4)[0]
            yield f"ZS image={addr:#x} bytes={length} {locate(live,addr,length)}"
    if not any(k == 7 for k, *_ in sent):
        yield "ZS plane unavailable"


def tiler(words, job, p, va, fb, heap, chunk):
    tag = (p<<32) | (job & 0xffffffff)
    if len(words) != 22 or words[0] != tag or words[-1] != tag or words[2] != va:
        yield "TD20 missing, partial or different job/pass/FBD"
        return
    cpu_td = struct.unpack_from("<Q", fb, 56)[0]
    td, poly, packed = words[1], words[3], words[4]
    gpu = struct.pack("<8Q", *words[11:19])
    yield f"FBD CPU→CS={changes(fb[:64],gpu)} tiler={td:#x} cpu_ptr_match={td==cpu_td}"
    yield (f"TD20 size={1+((packed>>32)&65535)}x{1+(packed>>48)} hierarchy={packed&8191:#x} "
           f"tile_px={1<<((packed>>20)&15)} polygon_list={poly:#x}")
    yield (f"heap TD={words[6]:#x} FS_context={words[19]:#x} "
           f"expected={hex(heap) if heap else '?'} geometry TD={words[7]:#x} FS_context={words[20]:#x}")
    if chunk:
        addr, size = chunk
        state = "inside" if addr <= poly < addr+size else "outside (other chunks possible)"
        yield f"last_renew first_chunk={addr:#x}+{size:#x} polygon_list={state}"
    yield f"completed_top={words[8]:#x} completed_bottom={words[9]:#x}"


def analyze(path):
    yield from prior(path)
    lines = path.read_text().splitlines()
    cfg = next((fields(s) for s in lines if s.startswith("CONFIG20 ")), {})
    if cfg.get("PANVK_YDC_TILER20") != "1":
        yield "TILER20 off"
        return
    yield "TILER20 on ZS20=" + cfg["PANVK_YDC_ZS20"]
    start = next((i for i in reversed(range(len(lines))) if lines[i].startswith("FAULT ")), None)
    if start is None:
        return
    fault = fields(lines[start])
    part = lines[start+1:]
    events = [fields(s) for s in part if s.startswith("BO ")]
    events = [r for r in events if int(r["dev"],0) == int(fault["dev"],0)]
    samples = {int(r["queue"],0): [int(v,16) for v in r["words"].split(",")]
               for r in (fields(s) for s in part if s.startswith("TD20 "))}
    pending = {int(q["queue"],0): int(q["done1"])+1 for q in
               (fields(s) for s in part if s.startswith("QUEUE ")) if int(q["done1"]) < int(q["emitted1"])}
    history = [r for r in records(path.with_suffix(".flight")) if r.tag in ("heap_use","heap_renew","emit")]
    for obj, j, rows, cut in frames(path):
        if pending.get(obj) != j:
            continue
        emit = next(r for r in reversed(history) if r.obj==obj and r.tag=="emit" and r.x==1 and r.y==j)
        live = allocations(events, emit.seq)
        use = next((r for r in reversed(history) if r.obj==obj and r.seq<emit.seq and r.tag=="heap_use" and r.y==j), None)
        renew = next((r for r in reversed(history) if r.obj==obj and r.seq<emit.seq and r.tag=="heap_renew"), None)
        chunk = (renew.gpu, renew.size) if renew and use and renew.y==use.x else None
        for k, va, size, p, info in rows:
            if k != 21 or struct.unpack_from("<II",info) != (974,550):
                continue
            _, fb = snapshot(rows,24,va,size,p)
            if cut or not fb or len(fb)<128:
                yield "Incomplete frame"
                continue
            yield f"FS={j} pass={p}"
            yield from tiler(samples.get(obj,[]), j, p, va, fb, use.gpu if use else None, chunk)
            yield from preload(rows,p,fb,live)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("journal", type=Path)
    print("\n".join(analyze(parser.parse_args().journal)))
