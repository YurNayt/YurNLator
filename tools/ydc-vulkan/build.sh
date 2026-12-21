#!/bin/sh
# Run from the repository root with LLVM, glslang and Python 3.
set -eu
src=tools/ydc-vulkan
out=build/ydcvk
mkdir -p "$out"
tar xf tools/shaders/fossilize-src.tar.gz -C "$out" khronos
glslangValidator -V "$src/check.comp" -o "$out/check.spv"
python3 - "$out" <<'PY'
from pathlib import Path
import struct,sys
d = Path(sys.argv[1])
words = struct.iter_unpack("<I", (d / "check.spv").read_bytes())
(d / "code.inc").write_text(",".join(hex(x) for x, in words))
PY
for lib in kernel32 msvcrt; do
    llvm-dlltool -m i386:x86-64 -d "$src/$lib.def" -l "$out/$lib.lib"
done
clang --target=x86_64-pc-windows-msvc -ffreestanding -fno-stack-protector -O2 -Wall -Werror \
    -I"$out/khronos" -I"$out" -c "$src/probe.c" -o "$out/probe.obj"
lld-link /timestamp:0 /entry:start /subsystem:windows /nodefaultlib /out:"$out/ydc-vulkan.exe" \
    "$out/probe.obj" "$out/kernel32.lib" "$out/msvcrt.lib"
sha256sum "$out/ydc-vulkan.exe"
