"""Compare the target CSF job with earlier completed jobs from the same queue."""
import argparse
import collections
import difflib
import hashlib
import json
from pathlib import Path


def fields(line):
    return dict(item.split("=", 1) for item in line.split()[1:] if "=" in item)


def compare(trace, decoded, subqueue=1):
    def read_lines(path):
        with path.open() as src:
            header = fields(next(src))
            events = [fields(line) for line in src if line.startswith("EVENT ")]
        return header, events

    head, events = read_lines(trace)
    cs, _ = read_lines(Path(f"{trace}.cs{subqueue}"))
    info = json.loads((decoded / "summary.json").read_text())
    if str(info["pid"]) != head["pid"] or cs["pid"] != head["pid"]:
        raise ValueError("mixed PID")
    target, done = int(cs["target"]), int(cs["completed"])
    queue = cs["queue"]
    roots, code, inputs = {}, {}, collections.defaultdict(list)
    with (decoded / "index.jsonl").open() as src:
        for line in src:
            row = json.loads(line)
            kind = row["kind"]
            if kind == "root" and row["obj"] == queue and int(row["x"], 16) == subqueue:
                roots.setdefault(row["gpu"], []).append(row)
            if kind == "shader" and row["verified"]:
                code.setdefault(row["gpu"], []).append(row)
            if kind in ("buffer", "texture", "set_bytes", "fs_uniform", "vs_uniform", "fs_spd",
                        "vs_layout", "fs_layout", "full_set", "full_buffer", "image_bytes",
                        "index_bytes", "vertex_bytes", "indirect_bytes"):
                inputs[row["obj"]].append(row)

    def previous(rows, seq):
        return max((r for r in rows if r["seq"] < seq), key=lambda r: r["seq"], default=None)

    streams, begins, shaders, jobs = {}, {}, {}, {}
    for e in events:
        obj, seq, gpu, kind = e["obj"], int(e["seq"]), e["gpu"], e["kind"]
        if kind == "begin":
            begins[obj], shaders[obj] = seq, []
        if kind in ("vs_code", "fs_code", "cs_code") and obj in begins:
            binary = previous(code.get(gpu, []), seq)
            shaders[obj].append((kind, binary["x"] if binary else None))
        if kind == "stream" and int(e["x"], 16) == subqueue:
            streams[gpu] = (obj, seq, begins.get(obj), shaders.get(obj, [])[:])
        if kind != "emit" or obj != queue or int(e["x"], 16) != subqueue:
            continue
        job = int(e["y"], 16)
        if job != target and job > done:
            continue
        root = previous(roots.get(gpu, []), seq)
        if not root or gpu not in streams:
            continue
        cmd, finish, start, stages = streams[gpu]
        if not start or not start < root["seq"] < finish:
            continue
        words = (decoded / f'root-{root["seq"]}-{int(gpu,16):x}.bin').read_bytes()
        if len(words) != int(e["bytes"]) or len(words) != int(root["y"],16)*8:
            continue
        samples = collections.defaultdict(list)
        for r in sorted(inputs[cmd], key=lambda r: r["seq"]):
            if start < r["seq"] < finish:
                samples[r["kind"]].append(r.get("sha256") or hashlib.sha256(bytes.fromhex(r["hex"])).hexdigest())
        jobs[job] = (words, stages, samples)

    if target not in jobs:
        raise ValueError("target recording incomplete or overwritten")
    words, stages, samples = jobs[target]
    result = dict(target=target, completed=done, pid=info["pid"], complete=info["complete"],
                  commands=len(words)//8, shaders=stages, comparisons=[])
    for job in sorted((j for j in jobs if j < target and j <= done), reverse=True)[:12]:
        prev, old, before = jobs[job]
        changes = [part for part in difflib.SequenceMatcher(None, prev[7::8], words[7::8],
                                                           autojunk=False).get_opcodes()
                   if part[0] != "equal"]
        counts = {}
        for key in samples.keys() | before.keys():
            a, b = before[key], samples[key]
            counts[key] = dict(previous=len(a), target=len(b),
                               equal_by_position=sum(x == y for x, y in zip(a, b)))
        result["comparisons"].append(dict(job=job, opcode_changes=changes,
            same_fragment_sequence=bool([h for k,h in stages if k == "fs_code"]) and
                [h for k,h in stages if k == "fs_code"] == [h for k,h in old if k == "fs_code"] and
                all(h for k,h in stages if k == "fs_code"),
            same_shader_sequence=bool(stages) and stages == old and all(h for _, h in stages),
            inputs=counts))
    return result


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("trace", type=Path)
    parser.add_argument("decoded", type=Path)
    parser.add_argument("--subqueue", type=int, default=1)
    args = parser.parse_args()
    print(json.dumps(compare(args.trace, args.decoded, args.subqueue), indent=2))
