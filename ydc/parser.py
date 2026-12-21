"""Line-oriented readers for separate files and mixed launcher captures."""
from __future__ import annotations

import re
from dataclasses import asdict, dataclass
from pathlib import Path
from typing import Iterator

LOG_FILES = {name: name + ".log" for name in ("wine", "box64", "logcat", "dxvk", "vkd3d")}
LOG_FILES["replay"] = "replay.log"
LOG_FILES["shaders"] = "shaders.log"
LOG_FILES["panvk"] = "panvk.log"
PANVK_FILE = re.compile(r"(.+)[.]panvk-(?:(\d+)[.]log|system[.]log(?:[.]1)?)$", re.I)
LOG_FILES["gpu"] = "last-gpu-error.txt"
DXVK_NAME = re.compile(r"(?:^|[_.-])(?:dxvk|dxgi|d3d9|d3d10(?:core)?|d3d11)(?:[_.-].*)?\.log$")
VKD3D_NAME = re.compile(r"(?:^|[_.-])(?:vkd3d|d3d12)(?:[_.-].*)?\.log$")
SHORT_WINE = re.compile(r"([a-f0-9]{4}):(trace|warn|err|fixme):([^:]+): *")
WINE = re.compile(r"\s*(?:(\d+\.\d+):)?(?:([a-f0-9]+):)?([a-f0-9]+):(trace|warn|err|fixme):([^:]+):\s*", re.I)
LOGCAT = re.compile(r"(?:(\d\d-\d\d\s+\S+)\s+)?(?:(\d+)\s+)?(?:(\d+)\s+)?([VDIWEF])\s+([^:]+):\s*")
BOX = re.compile(r"(?:(\d+\.\d+)\s+)?(?:\[BOX64\]\s*|(?=\d+[:|]))(?:(\d+)[:|]\s*)?(?:(warning|error|info|debug|dynarec|trace|warn|err|fatal)\s*:\s*)?", re.I)
SIGNAL = re.compile(r"\b(?:SIG(?:ILL|SEGV)|received signal (?:4|11))\b", re.I)
GRAPHICS = re.compile(r"(?:(\d+\.\d+):)?(?:([a-f0-9]+):)?(?:([a-f0-9]+):)?(err(?:or)?|warn(?:ing)?|fixme|trace|info|debug|fatal)\s*:\s*", re.I)
LEVELS = {"error": "err", "fatal": "err", "warning": "warn", "E": "err", "F": "err",
          "W": "warn", "I": "info", "D": "debug", "V": "trace"}


def companions(path):
    if path.suffix.lower() not in (".txt", ".log") or PANVK_FILE.fullmatch(path.name):
        return
    replay = path.with_suffix(".replay.log")
    if replay.is_file() and not replay.is_symlink():
        yield "replay", replay
    companion = path.with_suffix(".shaders.log")
    if companion.is_file() and not companion.is_symlink():
        yield "shaders", companion
    for other in sorted(path.parent.iterdir(), key=lambda p: (not p.name.endswith(".1"), p.name)):
        match = PANVK_FILE.fullmatch(other.name)
        if match and match[1] == path.stem and not other.is_symlink() and other.is_file():
            yield ("panvk" if match[2] else "logcat"), other


def file_source(path):
    name = path.name.lower()
    if name.endswith(".replay.log"):
        return "replay"
    if name.endswith(".shaders.log"):
        return "shaders"
    if match := PANVK_FILE.fullmatch(name):
        return "panvk" if match[2] else "logcat"
    if name in LOG_FILES.values():
        return "gpu" if name == LOG_FILES["gpu"] else path.stem.lower()
    if VKD3D_NAME.search(name):
        return "vkd3d"
    if DXVK_NAME.search(name):
        return "dxvk"


def session_files(folder):
    for path in sorted(folder.iterdir(), key=lambda p: p.name.lower()):
        if path.name.endswith(".replay.log") and (path.name != "wine.replay.log" or path.is_symlink()):
            continue
        if path.name.endswith(".shaders.log") and (path.name != "wine.shaders.log" or path.is_symlink()):
            continue
        if PANVK_FILE.fullmatch(path.name):
            if path.name.startswith("wine.panvk-") and not path.is_symlink() and path.is_file():
                yield file_source(path), path
            continue
        source = file_source(path)
        if source and path.is_file():
            yield source, path


@dataclass(slots=True)
class Record:
    source: str
    line: int
    message: str
    time: str | None = None
    pid: str | None = None
    tid: str | None = None
    level: str | None = None
    channel: str | None = None
    filename: str | None = None

    @property
    def reference(self) -> str:
        return f"{self.filename or LOG_FILES[self.source]}:{self.line}"

    def to_dict(self) -> dict:
        return dict(asdict(self), reference=self.reference)


def parse_other(line, source, number, name):
    text = line.lstrip()
    if text.lower().startswith("warning: panvk "):
        return Record("wine", number, text, level="warn", channel="panvk", filename=name)
    if source == "replay":
        return Record(source, number, text, channel="replay", filename=name)
    if source == "shaders" or text.startswith("[YurnShader]"):
        return Record("shaders", number, text, channel="pipeline", filename=name)
    if source == "panvk":
        match = PANVK_FILE.fullmatch(name)
        return Record(source, number, text, pid=match[2] if match else None, channel="panvk-mem", filename=name)
    if source == "gpu":
        stamp, _, message = text.partition(" ")
        if stamp.isdigit() and len(stamp) == 13:
            return Record("gpu", number, message, stamp, channel="watchdog", filename=name)
        return Record("gpu", number, text, channel="watchdog", filename=name)
    if source in ("box64", "auto", "wine") and (match := BOX.match(text)):
        time, pid, level = match.groups()
        message = text[match.end():]
        tagged = "[BOX64]" in match[0].upper()
        if tagged or level or (pid and "|" in match[0]):
            level = (level or "info").lower()
            if SIGNAL.search(message) or message.lower().startswith(("error ", "fatal ")):
                level = "err"
            return Record("box64", number, message, time, pid, None, LEVELS.get(level, level), "box64", name)
    if source in ("logcat", "auto") and (match := LOGCAT.match(text)):
        time, pid, tid, level, tag = match.groups()
        return Record("logcat", number, text[match.end():], time, pid, tid, LEVELS[level], tag.strip(), name)
    if match := GRAPHICS.match(text):
        time, pid, tid, level = match.groups()
        if tid is None:
            pid, tid = None, pid
        level = level.lower()
        message = text[match.end():]
        if source in ("wine", "auto"):
            if message.lower().startswith(("dxvk", "d3d11:", "dxgi:")):
                source = "dxvk"
            elif "vkd3d" in message.lower() or message.startswith("d3d12_"):
                source = "vkd3d"
            elif not tid and level in ("info", "warn", "warning", "error", "err") and ": " in match[0]:
                source = "dxvk"
            else:
                channel, sep, body = message.partition(":")
                if sep and channel.isidentifier():
                    return Record("wine", number, body.lstrip(), time, pid, tid, LEVELS.get(level, level), channel, name)
        kind = "wine" if source == "auto" else source
        return Record(kind, number, message, time, pid, tid, LEVELS.get(level, level), kind, name)
    lower = text.lower()
    if source == "auto":
        source = "box64" if "box64" in lower else "wine"
    level = None
    if lower.startswith(("unhandled exception", "unhandled page fault")) or (
            lower.startswith(("wine:", "wine64:")) and any(
                word in lower for word in ("unhandled", "error", "failed", "could not", "cannot", "c000", "out of memory"))):
        level = "err"
    elif source == "box64" and SIGNAL.search(text):
        level = "err"
    return Record(source, number, line, level=level, channel="unparsed", filename=name)


def parse_file(path: Path, source: str) -> Iterator[Record]:
    name = path.name
    wine = source in ("wine", "auto")
    with path.open(encoding="utf-8-sig", errors="replace", newline="\n", buffering=262144) as stream:
        for number, line in enumerate(stream, 1):
            line = line.rstrip("\r\n\x00")
            if not line:
                continue
            if wine and line.startswith(":", 4) and (match := SHORT_WINE.match(line)):
                tid, level, channel = match.groups()
                yield Record("wine", number, line[match.end():], None, None, tid, level, channel, name)
            elif wine and (match := WINE.match(line)):
                time, pid, tid, level, channel = match.groups()
                yield Record("wine", number, line[match.end():], time, pid, tid, level.lower(), channel, name)
            else:
                yield parse_other(line, source, number, name)
