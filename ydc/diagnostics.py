"""Launch metadata and time-based evidence from mixed YurNLator logs."""
import re
from collections import defaultdict, deque

HEADER = re.compile(r'^\[YurNLator(?: ([^\]]+))?\]\s*(.*)', re.I)
NOISE = re.compile(
    r'extension\s+["\'][^"\']+["\'] is not supported|openvr_api_dxvk|wineopenxr|'
    r'winewayland|winebth|\bnsi\b.*bind failed|\bfont(?:s|face)?\b|\.(?:ttf|otf|ttc)\b', re.I)
CRASH = re.compile(r'\bunhandled[ _]exception\b|unhandled page fault|\bSIG(?:SEGV|ILL|ABRT|BUS)\b|segmentation fault|fatal signal', re.I)
INTERRUPTED = "процесс убит или упал без завершения"


def fields(text):
    return dict(re.findall(r'(\w+)=("(?:[^"]*)"|\S*)', text))


def read_header(line, env):
    match = HEADER.match(line)
    if not match:
        return
    version, body = match.groups()
    if version and not version.startswith("+"):
        env["version"] = version
    key, _, value = body.partition(": ")
    key = key.lower()
    if key == "wine / proton":
        env["proton"] = value
    elif key in ("container variables", "shortcut variables"):
        env[key.replace(" ", "_")] = fields(value)
    elif key.endswith("dll overrides"):
        env[key.replace(" ", "_")] = value
    elif body.startswith("x86 emulator"):
        preset = re.search(r', preset (.+?)(?: \((.*)\))?$', body)
        if preset:
            env["fex_preset"] = preset[1]
            env["fex_variables"] = fields(preset[2] or "")


def read_dxvk(text, gpu):
    key, sep, value = text.partition(":")
    if not sep:
        return
    key = key.strip()
    if key.lower() in ("driver", "device", "dxvk", "game", "device name", "driver name"):
        gpu[key.lower().split()[0]] = value.strip()
    elif not value.strip() and re.search(r'Wrapper\(|PanVK|Mali|Adreno|Turnip|GeForce|Radeon', key, re.I):
        gpu["device"] = key


def noise(row):
    return (row.channel in ("font", "fonts", "winewayland", "winebth", "wineopenxr")
            or (row.channel == "nsi" and "bind failed" in row.message.lower())
            or NOISE.search(row.message))


class Storms:
    """Peak sliding one-second window for each Wine channel."""
    def __init__(self):
        self.windows = defaultdict(deque)
        self.peaks = {}

    def observe(self, row):
        if row.source != "wine" or not row.time:
            return
        if "virtual_setup_exception" in row.message or row.channel == "virtual_setup_exception":
            channel = "virtual_setup_exception"
        elif row.channel == "seh":
            channel = "seh"
        else:
            return
        now = float(row.time)
        window = self.windows[channel]
        if window and now < window[-1]:
            window.clear()
        while window and now - window[0] >= 1:
            window.popleft()
        window.append(now)
        count = len(window)
        if count >= 100 and count > self.peaks.get(channel, {}).get("count", 0):
            self.peaks[channel] = dict(channel=channel, count=count, start=round(now - 1, 3),
                                       end=now, window_seconds=1, per_second=count)


def changes(a, b, prefix=""):
    result = {}
    for key in sorted(a.keys() | b.keys()):
        x, y = a.get(key), b.get(key)
        if isinstance(x, dict) or isinstance(y, dict):
            if isinstance(x, (dict, type(None))) and isinstance(y, (dict, type(None))):
                result.update(changes(x or {}, y or {}, prefix + key + "."))
                continue
        if x != y:
            result[prefix + key] = [x, y]
    return result
