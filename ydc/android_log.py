"""Time-scoped GPU evidence from YurNLator's rotating app logcat."""
import re
from datetime import datetime, timedelta

from .parser import parse_file

DATE = "%Y-%m-%d_%H-%M-%S"
NAME = re.compile(r".+_(\d{4}-\d\d-\d\d_\d\d-\d\d-\d\d)\.txt$")
LOG = re.compile(r"logcat-([\w.]+)\.txt(?:\.[12])?$")


def start_time(path):
    if match := NAME.fullmatch(path.name):
        try:
            return datetime.strptime(match[1], DATE)
        except ValueError:
            pass


def gpu_rows(path, package, scope):
    start = start_time(path)
    if start is None:
        return
    # A copied file with a new mtime cannot reliably bound the session.
    end = datetime.fromtimestamp(path.stat().st_mtime)
    if not start <= end <= start + timedelta(hours=24):
        return
    files = {}
    for other in path.parent.iterdir():
        if other.is_symlink() or not other.is_file():
            continue
        if match := LOG.fullmatch(other.name):
            files.setdefault(match[1], []).append(other)
        elif (stamp := start_time(other)) and start < stamp <= end:
            end = stamp - timedelta(microseconds=1)
    if not package and len(files) == 1:
        package = next(iter(files))
    if package not in files:
        return
    for log in sorted(files[package], key=lambda f: f.name, reverse=True):
        try:
            for row in parse_file(log, "logcat"):
                # Do not replay System.out Wine traces into the game history.
                if row.channel not in ("MESA", "GED") or not row.time:
                    continue
                msg = row.message.lower()
                if not any(key in msg for key in ("csf group", "queuebuffer:", "panvk-mem",
                                                  "vk_error_device_lost", "to_ahardware_buffer_format")):
                    continue
                year = end.year if row.time.startswith("01-") else start.year
                try:
                    when = datetime.strptime(f"{year}-{row.time}", "%Y-%m-%d %H:%M:%S.%f")
                except ValueError:
                    continue
                if start <= when <= end:
                    scope["logcat_window"] = f"{package} · {start} — {end}"
                    yield row
        except OSError:
            continue  # Android may rotate the file during analysis.
