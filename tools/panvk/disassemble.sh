#!/bin/sh
# SPDX-License-Identifier: MIT
# Generate the Mesa Valhall decoder from a trusted Mesa source checkout.
set -eu
v="$1/src/panfrost/compiler/bifrost/valhall"
shift
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
python3 "$v/disasm.py" --xml "$v/ISA.xml" >"$tmp/dis.c"
cat >"$tmp/main.c" <<'C'
#include "disassemble.h"
int main(void) {
   uint64_t word;
   unsigned offset = 0;
   while (fread(&word, 8, 1, stdin) == 1) {
      printf("%04x %016" PRIx64 " ", offset, word);
      va_disasm_instr(stdout, word);
      puts("");
      offset += 8;
   }
   return ferror(stdin);
}
C
cc -DNDEBUG -I"$v" "$tmp/dis.c" "$tmp/main.c" -o "$tmp/dis"
for file in "$@"; do
   "$tmp/dis" <"$file" >"$file.asm"
done
