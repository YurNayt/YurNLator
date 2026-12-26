"""Correlate the oldest outstanding fragment with queue and heap observations."""
import argparse
from collections import Counter, defaultdict
from pathlib import Path
import struct

if __package__:
    from .report9 import records, progress
else:
    from report9 import records, progress

NAMES = ("VT", "FS", "C")


def pending(rows):
    queues = defaultdict(list)
    for r in rows:
        if r.tag == "queue_close":
            queues.pop(r.obj, None)
        elif r.tag in ("marks9", "emit", "dependency", "geom_use", "fs_heap"):
            queues[r.obj].append(r)
    for queue, events in queues.items():
        pages = [r for r in events if r.tag == "marks9"]
        if not pages:
            continue
        last = pages[-1]
        done, _ = progress(last)
        if done[1] >= last.y:
            continue
        job = done[1] + 1
        since = last.ns
        for page in reversed(pages):
            if page.y < job or progress(page)[0][1] != done[1]:
                break
            since = page.ns
        pre = struct.unpack_from("<Q", last.data, 64 + 24)[0] & ((1 << 44) - 1)
        _, marks = progress(last._replace(y=job & 0xffffffff))
        yield (f"queue={queue:#x} FS={job} done={done} preFS={pre} emittedFS={last.y} "
               f"unchanged_samples_ms={(last.ns-since)/1e6:.1f} marks={marks}")
        batch = [r for r in events if r.y == job and r.seq <= last.seq]
        emit = next((r for r in batch if r.tag == "emit" and r.x == 1), None)
        if not emit:
            yield "  emit отсутствует, зависимости неизвестны"
            continue
        yield f"  stream={emit.gpu:#x} bytes={emit.size}"
        deps = [r for r in batch if r.tag == "dependency" and r.x >> 32 == 1]
        if not deps:
            yield "  в журнале нет зависимостей FS"
        for dep in deps:
            sq = dep.x & 0xffffffff
            if sq < len(done):
                state = "достигнуто" if done[sq] >= dep.size else "не подтверждено"
                yield f"  FS ждёт {NAMES[sq]} >= {dep.size}, видно {done[sq]} ({state})"
        for r in batch:
            if r.tag in ("fs_heap", "geom_use"):
                addr = r.gpu if r.tag == "fs_heap" else r.x
                yield f"  {r.tag}={addr:#x}"


def reuse(path):
    # A limit at switch N belongs to the allocation active before that switch.
    active, limits, previous = {}, {}, {}
    counts = Counter()
    for line in path.read_text().splitlines():
        tag, seq, _, _, q, gpu, _, x, y = line.split()
        if tag == "queue_close":
            for table in (active, limits, previous):
                table.pop(q, None)
        elif tag == "geom_slot":
            previous[q] = active.get(q, ())
            active[q] = (("desc", gpu), ("chunk", y))
            counts["assignments"] += 1
        elif tag == "slot_limit":
            history = limits.setdefault(q, {})
            for key in previous.pop(q, ()):
                history[key] = (int(x, 0), int(y, 0))
        elif tag == "slot_seen":
            done = (int(x, 0), int(y, 0))
            for key in active.get(q, ()):
                bound = limits.get(q, {}).get(key)
                if bound is None:
                    continue
                counts[key[0]] += 1
                if any(a < b for a, b in zip(done, bound)):
                    counts["unconfirmed"] += 1
                    yield f"  #{seq} queue={q} {key} VT/FS={done} нужно={bound}"
    yield (f"назначений={counts['assignments']} повторов с проверкой "
           f"desc={counts['desc']} chunk={counts['chunk']} "
           f"завершение не подтверждено={counts['unconfirmed']}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("flight", type=Path)
    path = parser.parse_args().flight
    print("Снимки CPU не гарантируют видимость всех записей GPU.")
    print("\n".join(pending(records(path))) or "Нет видимой очереди с незавершённым FS")
    heap = path.with_suffix(".heap")
    if heap.exists():
        print("\n".join(reuse(heap)))


if __name__ == "__main__":
    main()
