"""Read the fault section of a PanVK v7 journal (dev11 or dev12)."""
import argparse
from collections import Counter
from pathlib import Path

if __package__:
    from .report7 import fields
else:
    from report7 import fields


def phase(row):
    target = int(row["done"]) + 1
    for name in ("retired", "returned", "pre"):
        if int(row[name]) == target:
            return f"FS={target} last_visible={name}"
    return f"FS={target} last_visible=unknown"


def analyze(path):
    lines = path.read_text().splitlines()
    start = next((i for i in reversed(range(len(lines))) if lines[i].startswith("FAULT ")), None)
    if start is None:
        yield "Нет снимка FAULT"
        return
    config, fault = fields(lines[0]), fields(lines[start])
    yield f"status={fault['status']} phases={config.get('phases','0')} defer={config.get('defer','0')}"
    rows = lines[start+1:]
    if "END7" not in rows:
        yield "Неполный журнал"
    progress = {}
    events = []
    for line in rows:
        if line == "END7":
            break
        if line.startswith("FS_PHASE "):
            r = fields(line)
            if int(r["pre"]) > int(r["done"]):
                yield f"queue={r['queue']} {phase(r)}"
        elif line.startswith("BO_PROGRESS "):
            r = fields(line)
            progress[r["seq"]] = r
        elif line.startswith("BO "):
            r = fields(line)
            if r["dev"] == fault["dev"]:
                events.append(r)
    yield f"BO counts={dict(Counter(r['op'] for r in events))}"
    # Track consecutive generations at the same base only. The driver
    # logs a logical free before it decides whether to delay munmap.
    freed, reused = {}, []
    for r in events:
        va = r["va"]
        if r["op"] == "free":
            freed[va] = r
        elif r["op"] == "alloc" and va in freed:
            old = freed.pop(va)
            delta = (int(r["mono_ns"]) - int(old["mono_ns"])) / 1e6
            shrink = int(old["bytes"]) - int(r["bytes"])
            sample = progress.get(old["seq"])
            ctx = "no_sample"
            if sample:
                ctx = f"queue={old['queue']} sent={sample['sent']} done={sample['done']}"
            reused.append((shrink, f"{va} {old['bytes']} -> {r['bytes']} gap_ms={delta:.2f} {ctx}"))
    yield f"same_base={len(reused)} smaller={sum(n > 0 for n, _ in reused)}"
    for _, text in sorted(reused, key=lambda x: x[0], reverse=True)[:10]:
        yield text


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("journal", type=Path)
    print("\n".join(analyze(parser.parse_args().journal)))
