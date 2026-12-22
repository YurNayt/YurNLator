#!/system/bin/sh
# Arm before launch. Reads logs without clearing either kernel or Android rings.
set -eu
[ "$(id -u)" = 0 ] || { echo "Run via su -c" >&2; exit 1; }
umask 077
dir=${1:-/sdcard/YurNLator/logs}
cd "$dir"
# Ignore pre-existing sessions. Never follow paths supplied by log contents.
stamp=".panvk7-armed-$$"
mkdir "$stamp"
trap 'rmdir "$stamp"' EXIT
trap 'exit 1' INT TERM
echo "PanVK dev7 armed in $dir"
while :; do
  for f in vk-errors-*-*.log.panvk.v7; do
    [ -f "$f" ] && [ ! -L "$f" ] && [ "$f" -nt "$stamp" ] || continue
    grep -q '^FAULT ' "$f" || continue
    case "$f" in *[!a-zA-Z0-9.-]*) continue ;; esac
    out="${f%.v7}.crash"
    mkdir "$out" || continue
    dmesg >"$out/dmesg.txt" 2>"$out/dmesg.err" || echo "dmesg unavailable" >&2
    logcat -b all -d -v threadtime >"$out/logcat.txt" 2>"$out/logcat.err" ||
      echo "logcat unavailable" >&2
    echo "$dir/$out"
    exit 0
  done
  sleep 0.1
done
