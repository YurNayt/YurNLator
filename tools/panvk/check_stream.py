"""Static check of CS builder calls with all YDC switches off against p0175."""
from pathlib import Path
import difflib
import re
import subprocess
import sys
import tempfile


def end(s, i):
    left = s[i]
    right = {"(": ")", "{": "}"}[left]
    depth = 1
    while depth:
        i += 1
        depth += (s[i] == left) - (s[i] == right)
    return i + 1


def calls(s):
    s = re.sub(r'/\*.*?\*/|//[^\n]*', '', s, flags=re.S)
    start = s.find("void\npanvk_per_arch(ydc7_mark)")
    if start >= 0:
        body = s.index("{", start)
        assert re.match(r'\{\s*if \(!panvk_per_arch\(ydc7_enabled\)\(cmdbuf\)\)\s*return;', s[body:])
        assert 'return PAN_ARCH == 12 && ydc_option(Y7_GPU) &&' in s
        s = s[:start] + s[end(s, body):]
    for m in reversed(list(re.finditer(r'\bif\s*\(', s))):
        i = end(s, m.end()-1)
        cond = ' '.join(s[m.end():i-1].split())
        if (cond in ('PAN_ARCH == 12 && ydc_option(Y8_HEAP)', 'ydc_option(YDC_MAX)', 'panvk_per_arch(ydc7_enabled)(cmd)',
                     'probe && ydc_option(Y7_BEFORE)', 'probe && ydc_option(Y7_AFTER)',
                     'PAN_ARCH == 12 && ydc_option(Y7_GPU) && !PANVK_DEBUG(KBASE_DIAG)')
                or cond.startswith('ydc_option(YDC_MAX) && subqueue ==')):
            while s[i].isspace():
                i += 1
            s = s[:m.start()] + s[end(s, i) if s[i] == '{' else s.index(';', i)+1:]
    for m in re.finditer(r'\b(cs_\w+|panvk_instr_\w+|panvk_per_arch\(kbase_mark_progress\))\s*\(', s):
        if m[1] not in ('cs_root_chunk_gpu_addr', 'cs_root_chunk_size'):
            yield re.sub(r'\s+', '', s[m.start():end(s, m.end()-1)]) + '\n'


def check(base, out):
    patch = Path(__file__).resolve().with_name('panvk.patch')
    files = re.findall(r'^--- a/(.*)$', patch.read_text(), re.M)
    for f in files:
        (out/f).parent.mkdir(parents=True, exist_ok=True)
        (out/f).write_bytes((base/f).read_bytes())
    subprocess.run(['git', 'apply', str(patch)], cwd=out, check=True)
    total = 0
    for f in files:
        if '/csf/' not in f:
            continue
        a, b = [list(calls((root/f).read_text())) for root in (base, out)]
        if a != b:
            sys.exit(''.join(difflib.unified_diff(a, b, f, f)))
        total += len(a)
    assert total > 0
    print(total, 'CS call sites match with YDC off')


if __name__ == '__main__':
    with tempfile.TemporaryDirectory() as tmp:
        check(Path(sys.argv[1]), Path(tmp))
