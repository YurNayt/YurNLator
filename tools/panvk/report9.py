"""Read dev9 flight data locally. No device or root access required."""
import argparse
from collections import Counter, namedtuple
from pathlib import Path
import re
import struct

HEADER = struct.Struct("<16s8Q")
Record = namedtuple("Record", "tag seq ns obj gpu size x y data")
TRIGGERS = {"driver58", "kernel_signal", "fatal_only"}
POINTS = "IDVS VT_DONE RUN_FRAGMENT FINISH_FRAGMENT QUERIES TS_VT TS_FS TS_C A B".split()


def records(path):
    with path.open("rb") as stream:
        while header := stream.read(HEADER.size):
            if len(header) != HEADER.size:
                raise ValueError("обрыв заголовка")
            tag, *fields, n = HEADER.unpack(header)
            if n > 32768:
                raise ValueError("неверный размер записи")
            data = stream.read(n)
            if len(data) != n:
                raise ValueError("обрыв данных")
            yield Record(tag.rstrip(b"\0").decode("ascii"), *fields, data)


def generations(path):
    history, active, pending = [], {}, {}
    for line in path.read_text().splitlines():
        try:
            kind, seq, mono, boot, dev, gpu, size, x, y = line.split()
            start = (int(mono), int(boot))
            if kind == "heap_new":
                entry = dict(seq=int(seq), base=int(gpu, 0), size=int(size),
                             start=start, end=None, term=None, ctx=x, dev=dev)
                history.append(entry)
                active[dev, x] = entry
            elif kind == "heap_term" and (dev, gpu) in active:
                entry = active[dev, gpu]
                entry["term"] = start
                pending[dev, gpu] = entry
            elif kind in ("heap_gone", "heap_failed") and (dev, gpu) in pending:
                entry = pending.pop((dev, gpu))
                if kind == "heap_gone":
                    entry["end"] = start
                    if active.get((dev, gpu)) is entry:
                        del active[dev, gpu]
                else:
                    entry["term"] = None
        except ValueError:
            print("Повреждённая строка .heap, история неполная")
    return history


def matches(history, info, ns, clock=0):
    for h in history:
        offset = info - h["base"]
        if not 0 <= offset < h["size"]:
            continue
        if ns is not None and (ns < h["start"][clock] or
                               (h["end"] and ns >= h["end"][clock])):
            continue
        state = "время неизвестно" if ns is None else (
            "идёт TERM" if h["term"] and ns >= h["term"][clock] else "между событиями")
        yield f'#{h["seq"]} dev={h["dev"]} ctx={h["ctx"]} {h["base"]:#x}+{offset:#x} ({state})'


def kernel(folder):
    line = (folder / "trigger.txt").read_text(errors="replace").strip()
    print("dmesg", line)
    pid = re.search(r"\b(?:pid[ :=]+|Ctx )(\d+)", line, re.I)
    if not pid:
        print("PID не подтверждён")
    stamp = re.search(r"\[\s*(\d+)\.(\d+)\]", line)
    ns = int(stamp[1] + stamp[2][:9].ljust(9, "0")) if stamp else None
    info = re.compile(r"\bCS_FAULT_INFO(?:\.EXCEPTION_DATA)?\s*[:= ]+\s*(?:0x)?([0-9a-f]+)\b", re.I)
    hit = info.search(line)
    dump = folder / "dmesg.txt"
    if not hit and dump.exists():
        lines = dump.read_text(errors="replace").splitlines()
        # capture9 joins the MTK Ctx and exception type lines for filtering.
        header, sep, kind = line.partition(" CS_FAULT.EXCEPTION_TYPE")
        if line in lines or (sep and header in lines):
            i = lines.index(line) if line in lines else lines.index(header)
            if lines[i] != line:
                i += 1
                if i >= len(lines) or lines[i].strip() != "CS_FAULT.EXCEPTION_TYPE" + kind:
                    return ns, None
            for other in lines[i+1:i+6]:
                if re.search("DATA_INVALID_FAULT|EXCEPTION_TYPE|Ctx [0-9]+_", other, re.I):
                    break
                other_pid = re.search(r"\bpid[ :=]+(\d+)", other, re.I)
                if pid and other_pid and pid[1] != other_pid[1]:
                    break
                hit = info.search(other)
                if hit:
                    print("CS_FAULT_INFO из соседней строки, проверить вручную", other)
                    break
    return ns, int(hit[1], 16) if hit else None


def progress(r):
    if len(r.data) != 832:
        raise ValueError("неполная страница меток")
    counters = tuple(struct.unpack_from("<Q", r.data, i)[0] for i in (0, 64, 128))
    marks = {}
    for i, (job, p) in enumerate(struct.iter_unpack("<II", r.data[192:])):
        if job and job == r.y and p % 8 == i // 10:
            marks.setdefault(p, []).append(POINTS[i % 10])
    return counters, marks


def report(base, info=None, at=None, extract=None):
    path = Path(str(base) + ".flight")
    folder = Path(str(base) + ".first58")
    kns = None
    if (folder / "trigger.txt").exists():
        kns, raw = kernel(folder)
        if info is None:
            info = raw
    counts = [Counter(), Counter()]
    phase = 0
    pages, pairs, desc = {}, Counter(), {}
    examples = {}
    trigger = fault = last = first = None
    if extract:
        extract.mkdir()
    if path.exists():
        try:
            for i, r in enumerate(records(path)):
                if first is None:
                    first = r.ns
                last = r
                if r.tag in TRIGGERS:
                    trigger, phase = r, 1
                    print(r.tag, "mono_ns", r.ns, "boot_ns", r.y, "вытеснено", r.x)
                counts[phase][r.tag] += 1
                if r.tag == "root":
                    counts[phase][f"sq{r.x}_words"] += len(r.data)//8
                    counts[phase]["truncated"] += r.size > len(r.data)
                elif r.tag == "marks9":
                    pages[phase, r.obj] = (r.y, *progress(r))
                elif r.tag in ("vt_heap", "fs_heap", "vt_ctx", "fs_ctx"):
                    key = (r.obj, r.y, r.tag[3:])
                    if key in desc and desc[key].tag != r.tag:
                        previous = desc.pop(key)
                        pairs[key[2], previous.data == r.data] += 1
                        if previous.data != r.data:
                            examples.setdefault(key[2], (hex(r.obj), r.y, previous.tag,
                                                         previous.data.hex(), r.tag, r.data.hex()))
                    else:
                        desc[key] = r
                elif r.tag == "finish_plan":
                    counts[phase][f"finish_flags_{r.y}"] += 1
                elif (r.tag == "cs_regs" and r.size & 255 == 0x58 or
                      r.tag == "recoverable" and r.y & 255 == 0x58) and fault is None:
                    fault = r
                    print("0x58", r.tag, "sq", r.x, "info", hex(r.gpu))
                if extract and r.data:
                    tag = re.sub("[^a-z0-9_]", "_", r.tag)
                    (extract / f"{i}-{tag}-{r.seq}-{r.gpu:x}.bin").write_bytes(r.data)
        except ValueError as exc:
            print("Неполный .flight", exc)
    if last:
        print("Окно mono_ns", first, last.ns, "конец", last.tag)
        for label, counter in zip(("До сигнала", "После сигнала"), counts):
            print(label, dict(counter))
        print("Пары VT/FS по очереди и номеру задания (вид, совпадают)", dict(pairs))
        for kind, pair in examples.items():
            print("Первое различие", kind, pair)
        for (part, queue), (job, counters, marks) in pages.items():
            print("После" if part else "До", hex(queue), "FS job", job,
                  "VT/FS/C", counters, "метки", marks)
    if not trigger or trigger.tag == "fatal_only":
        print("Раннее окно не подтверждено")
    if info is None and fault:
        info, kns = fault.gpu, None
        if at is None:
            at = fault.ns
    heap = Path(str(base) + ".heap")
    if info is None or not heap.exists():
        print("Недостаточно данных для сопоставления CS_FAULT_INFO с кучами")
        return
    print("Численное совпадение CS_FAULT_INFO", hex(info), "с первым блоком кучи")
    history = generations(heap)
    for clock, name in enumerate(("MONOTONIC", "BOOTTIME")):
        if clock and (at is not None or kns is None):
            break
        t = at if at is not None else kns
        print(name, t, list(matches(history, info, t, clock)))
        if t is not None and trigger:
            print("Сигнал минус событие, мс", ((trigger.y if clock else trigger.ns)-t)/1e6)
            if not clock and not first <= t <= last.ns:
                print("Время за пределами окна MONOTONIC")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("trace", type=Path)
    parser.add_argument("--info", type=lambda s: int(s, 0))
    parser.add_argument("--at-ns", type=int, help="CLOCK_MONOTONIC ns")
    parser.add_argument("--extract", type=Path)
    args = parser.parse_args()
    base = args.trace
    if base.suffix in (".flight", ".heap", ".first58"):
        base = base.with_suffix("")
    report(base, args.info, args.at_ns, args.extract)
