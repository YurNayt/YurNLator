#!/system/bin/sh
# Run before the game. Do not clear kernel logs or change the GPU configuration.
set -eu
[ "$(id -u)" = 0 ] || { echo "Run via su -c" >&2; exit 1; }
umask 077
dir=${1:-/sdcard/YurNLator/logs}
cd "$dir"
stamp=".panvk9-armed-$$"
mkdir "$stamp"
trap 'rmdir "$stamp"' EXIT
trap 'exit 1' INT TERM
# Android toybox dmesg does not always have a follow option. Match only
# timestamped exceptions and keep the original line for offline attribution.
faults() {
    # MTK prints the timestamp and process only on the Ctx line, then
    # writes EXCEPTION_TYPE on its own line. Never borrow an older context.
    sed -E '/Ctx [0-9]+_[0-9]+ Group [0-9]+ CSG [0-9]+ CSI: *[0-9]+/ {
        N
        s/[[:space:]]+CS_FAULT[.]EXCEPTION_TYPE/ CS_FAULT.EXCEPTION_TYPE/
        P
        D
    }' |
    grep -iE '(^|[^[:alnum:]_])DATA_INVALID_FAULT([^[:alnum:]_]|$)|((exception|fault|type)[^[:xdigit:]]{0,16}0x0*58([^[:xdigit:]]|$))|cs_fault[^=]*[=: ]+0x0*30e58([^[:xdigit:]]|$)' |
        grep -E '\[[[:space:]]*[0-9]+\.[0-9]+\]' || :
}
dmesg >/dev/null || { echo "dmesg unavailable" >&2; exit 1; }
last=$(dmesg | faults | tail -n 1)
echo "PanVK dev9 armed in $dir"
while :; do
    # No root command or filename is ever derived from kernel message text.
    pending=0
    crash=
    for f in vk-errors-*-*.log.panvk.v7; do
        [ -f "$f" ] && [ ! -L "$f" ] && [ "$f" -nt "$stamp" ] || continue
        case "$f" in *[!a-zA-Z0-9.-]*) continue ;; esac
        base=${f%.v7}
        [ -d "$base.first58" ] || pending=1
        if grep -q '^FAULT ' "$f"; then
            crash=$base
        fi
    done
    if [ "$pending" = 1 ]; then
        lines=$(dmesg | faults)
        current=$(printf '%s\n' "$lines" | tail -n 1)
        if [ -n "$current" ] && [ "$current" != "$last" ]; then
            # There may be several faults in one sample. Select the first new line.
            seen=0
            if [ -z "$last" ] || ! printf '%s\n' "$lines" | grep -Fxq "$last"; then seen=1; fi
            while IFS= read -r first; do
                if [ "$seen" = 0 ]; then
                    if [ "$first" = "$last" ]; then seen=1; fi
                    continue
                fi
                pid=$(printf '%s\n' "$first" | sed -nE '
                    s/.*Ctx ([0-9]+)_[0-9]+ .*/\1/p
                    t end
                    s/.*[^[:alpha:]][Pp][Ii][Dd][ :=]+([0-9]+).*/\1/p
                    :end')
                for f in vk-errors-*-*.log.panvk.v7; do
                    [ -f "$f" ] && [ ! -L "$f" ] && [ "$f" -nt "$stamp" ] || continue
                    case "$f" in *[!a-zA-Z0-9.-]*) continue ;; esac
                    base=${f%.v7}
                    proc=${base%.log.panvk}
                    proc=${proc##*-}
                    case "$proc" in ''|*[!0-9]*) continue ;; esac
                    [ -z "$pid" ] || [ "$pid" = "$proc" ] || continue
                    [ -d "/proc/$proc" ] || continue
                    grep -q '^V7 .*mode=HEAP_ISOLATE ' "$f" || continue
                    out="$base.first58"
                    mkdir "$out" 2>/dev/null || continue
                    printf '%s\n' "$first" >"$out/trigger.txt"
                    dmesg >"$out/dmesg.txt" 2>"$out/dmesg.err" || :
                    echo "$dir/$out (kernel PID ${pid:-unconfirmed})"
                done
            done <<LINES
$lines
LINES
            last=$current
        fi
    fi
    if [ -n "$crash" ]; then
        base=$crash
        out="$base.crash"
        mkdir "$out" || exit 1
        dmesg >"$out/dmesg.txt" 2>"$out/dmesg.err" || echo "dmesg unavailable" >&2
        logcat -b all -d -v threadtime >"$out/logcat.txt" 2>"$out/logcat.err" || :
        echo "$dir/$out"
        exit 0
    fi
    sleep 0.15
done
