#!/bin/sh
# Build the bundled helper with LLVM without a Windows SDK or C runtime.
set -eu
cd "$(dirname "$0")"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
for dll in kernel32 user32; do
    case "$dll" in
      kernel32) exports="GetModuleFileNameW CreateFileW WriteFile CloseHandle ExitProcess" ;;
      user32) exports="EnumWindows IsWindowVisible GetShellWindow GetDesktopWindow GetWindowTextW GetWindowThreadProcessId" ;;
    esac
    printf '%s\n' "LIBRARY $dll.dll" EXPORTS $exports > "$tmp/$dll.def"
    llvm-dlltool -m i386:x86-64 -d "$tmp/$dll.def" -l "$tmp/$dll.lib"
done
clang --target=x86_64-pc-windows-msvc -Os -Wall -Werror -ffreestanding -c windows.c -o "$tmp/windows.obj"
lld-link /timestamp:0 /entry:entry /subsystem:windows /nodefaultlib "$tmp/windows.obj" "$tmp/"*.lib \
    /out:../../app/src/main/assets/yurnwindows.exe
