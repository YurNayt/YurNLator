"""Offline dev18 report. The .v7 journal alone also covers normal queue teardown."""
import argparse
from collections import defaultdict, Counter
from pathlib import Path

if __package__:
    from .report7 import fields, POINTS
else:
    from report7 import fields, POINTS


def analyze(path, all_passes=False):
    config, shaders, recs = {}, {}, defaultdict(dict)
    ids = defaultdict(set)
    queues, active = [], {}
    fault = None
    status = "INCOMPLETE"
    truncated = False

    def open_queue(q):
        state = dict(q=q, bound={}, jobs={}, sent=0, done=0, marks=[], snapshot=None)
        active[q] = state
        queues.append(state)
        return state

    with Path(path).open(errors="replace") as stream:
        for line in stream:
            if not line.endswith("\n") or "\0" in line:
                truncated = True
                break
            kind = line.partition(" ")[0].strip()
            if kind not in {"V7", "CONFIG18", "SHADER18", "OPEN18", "IDS18", "PASS18",
                            "BIND18", "EMIT18", "PUB18", "QUEUE", "MARK", "FAULT",
                            "CLOSE", "END7"}:
                continue
            r = fields(line)
            if kind in ("V7", "CONFIG18"):
                config.update(r)
            elif kind == "SHADER18":
                shaders[int(r["id"])] = r
            elif kind == "IDS18":
                ids[r["rec"], r["pass"]].update(map(int, r["ids"].split(",")))
            elif kind == "PASS18":
                recs[r["rec"]][r["pass"]] = r
            elif kind == "OPEN18":
                open_queue(r["q"])
                status = "INCOMPLETE"
            elif kind in ("BIND18", "EMIT18", "PUB18", "QUEUE", "MARK"):
                q = r.get("q", r.get("queue"))
                s = active.get(q) or open_queue(q)
                if kind == "BIND18":
                    s["bound"][r["gpu"]] = r["rec"]
                elif kind == "EMIT18":
                    # Consume the binding. A reused GPU address needs a fresh bind.
                    s["jobs"][int(r["job"])] = s["bound"].pop(r["gpu"], None)
                elif kind == "PUB18":
                    s.update(sent=int(r["job"]), done=int(r["done"]))
                    status = "INCOMPLETE"
                elif kind == "QUEUE":
                    s.update(snapshot=r, done=int(r["done1"]), marks=[])
                else:
                    s["marks"].append((int(r["job"]), int(r["pass"]), int(r["point"])))
            elif kind == "FAULT":
                fault = r
                status = "FAULT"
            elif kind == "CLOSE":
                status = "CLOSE"
            elif kind == "END7" and fault:
                break

    if "YDC_MODE" not in config:
        raise ValueError("Нужен журнал dev18 с CONFIG18")
    yield f"profile={config['YDC_MODE']} pid={config['pid']} status={status}" + (
        f" reason={fault['reason']} code={fault['status']} sideband={fault['sideband']}" if fault else "")
    if truncated or status == "INCOMPLETE":
        yield "Неполный журнал. Показаны последние записанные значения."
    requested = config["PANVK_YDC_FS_STUB"].lower()
    if config["stub_invalid"] == "1":
        yield "Неверный список FS_STUB. Подмена отключена."
    replaced = {x["hash"] for x in shaders.values() if x["stub"] == "1"}
    yield "replaced=" + (",".join(sorted(replaced)) or "none")
    if requested != "off":
        for h in sorted(set(requested.split(",")) - replaced):
            yield f"requested_not_replaced={h}"
    for x in shaders.values():
        if x["unsupported"] == "1":
            yield f"unsupported={x['hash']} id={x['id']}"

    counts, focus, last = defaultdict(Counter), set(), set()
    for s in queues:
        r = s["snapshot"]
        done = s["done"]
        # A completion is also proof of publication, even if logging was interrupted.
        sent = max(s["sent"], done)
        yield f"queue={s['q']} last_FS={sent} done_FS={done}"
        if r:
            yield "VT/FS/C done=" + "/".join(r[f"done{i}"] for i in range(3)) + (
                " emitted=" + "/".join(r[f"emitted{i}"] for i in range(3)))
        if s["marks"]:
            newest = max(j for j, _, _ in s["marks"])
            for job in sorted({newest, done + 1, done}):
                marks = [f"{p}:{POINTS[k]}" for j, p, k in sorted(s["marks"])
                         if j == (job & 0xffffffff) and k < len(POINTS)]
                if marks:
                    yield f"FS={job} marks=" + ",".join(marks)
        if max(s["jobs"], default=0) > sent:
            yield "Есть команды без подтверждения публикации. В счётчики не включены."
        for job, rec in s["jobs"].items():
            if job > sent or rec is None:
                continue
            for ordinal, row in recs[rec].items():
                used = ids[rec, ordinal]
                hashes = tuple(sorted({shaders.get(i, {}).get("hash", f"unknown-{i}")
                                       for i in used if i}))
                sig = (row["size"], int(row["rt"]), hashes, int(row["draws"]))
                counts[sig]["sent"] += 1
                counts[sig]["done"] += int(job <= done)
                last = {sig}
                if job == done + 1:
                    focus.add(sig)
                    yield f"first_pending_FS={job} pass={ordinal} ids=" + ",".join(map(str, sorted(used)))
                    for i in sorted(used):
                        if i in shaders:
                            yield "  " + " ".join(f"{k}={v}" for k, v in shaders[i].items())
    selected = set(counts) if all_passes else focus or last
    for sig in sorted(selected):
        size, rt, hashes, draws = sig
        yield (f"size={size} rt={rt} shaders={len(hashes)} draws={draws} "
               f"sent={counts[sig]['sent']} completed={counts[sig]['done']} "
               f"hashes={','.join(hashes) or '-'}")
    if not counts:
        yield "Нет привязанных опубликованных проходов."


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("journal", type=Path)
    parser.add_argument("--all", action="store_true", help="все сигнатуры")
    args = parser.parse_args()
    print("\n".join(analyze(args.journal, args.all)))
