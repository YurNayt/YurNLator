"""Extract PanVK dev4 machine code and snapshots, retaining the valid prefix after a crash."""
import argparse
import hashlib
import collections
import json
from pathlib import Path
import struct
import sys

EXTENDED = {"full_buffer", "image_bytes", "vertex_bytes", "index_bytes", "indirect_bytes",
            "full_set", "full_snapshot", "full_root"}
HEADER = struct.Struct("<16s6Q")


def fnv(data):
    value = 14695981039346656037
    for byte in data:
        value = ((value ^ byte) * 1099511628211) & 0xffffffffffffffff
    return value


def extract(path, out):
    counts = collections.Counter()
    out.mkdir(parents=True, exist_ok=False)
    info = {"complete": False, "counts": counts, "bad_code": []}
    with path.open("rb") as stream, (out / "index.jsonl").open("w") as index:
        while True:
            offset = stream.tell()
            header = stream.read(HEADER.size)
            if len(header) != HEADER.size:
                break
            name, seq, gpu, obj, x, y, size = HEADER.unpack(header)
            kind = name.rstrip(b"\0").decode("ascii")
            if offset == 0:
                if kind != "PANVK4" or size:
                    raise ValueError("not a PanVK dev4 snapshot")
                info.update(pid=obj, sideband=hex(gpu), fields=x, binaries=y)
                continue
            if kind == "END" and not size:
                info.update(complete=True, missing_code=gpu, oversize_code=obj, snapshots=x, roots=y)
                break
            if not size or size > 32 * 1024 * 1024:
                break
            data = stream.read(size)
            if len(data) != size:
                break
            counts[kind] += 1
            row = dict(kind=kind, seq=seq, gpu=hex(gpu), obj=hex(obj), x=hex(x), y=hex(y),
                       offset=offset + HEADER.size, size=size)
            if kind == "shader":
                row["stage"] = y
                row["verified"] = fnv(data) == x
                if not row["verified"]:
                    info["bad_code"].append(seq)
            if kind in EXTENDED:
                row["sha256"] = hashlib.sha256(data).hexdigest()
                row["clipped"] = size < x
                if row["clipped"]:
                    info["clipped_retained"] = info.get("clipped_retained", 0) + 1
                info["extra_bytes"] = info.get("extra_bytes", 0) + size
            if kind in EXTENDED or kind in ("shader", "root"):
                row["file"] = f"{kind}-{seq}-{gpu:x}.bin"
                (out / row["file"]).write_bytes(data)
            else:
                row["hex"] = data.hex()
            index.write(json.dumps(row) + "\n")
    (out / "summary.json").write_text(json.dumps(info, indent=2) + "\n")
    return info


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("raw", type=Path)
    parser.add_argument("output", type=Path, help="new directory")
    args = parser.parse_args()
    result = extract(args.raw, args.output)
    print(json.dumps(result, indent=2))
    sys.exit(0 if result["complete"] and not result["bad_code"] else 1)
