import os
from pathlib import Path
import subprocess
import tempfile
import time
import unittest

from tools.panvk.report9 import generations, kernel, matches, progress, records

SRC = Path(__file__).resolve().parents[1] / "tools/panvk"


class DevNine(unittest.TestCase):
    def test_reuse(self):
        with tempfile.TemporaryDirectory() as d:
            path = Path(d)/"trace.heap"
            path.write_text("""heap_new 1 10 110 0xa 0x6000002000 1048576 0x3 1
heap_term 2 20 120 0xa 0x3 0 0 0
heap_new 3 21 121 0xa 0x6000002000 1048576 0x3 1
heap_gone 4 22 122 0xa 0x3 0 0 0
heap_term 5 23 123 0xa 0x3 0 0 0
heap_failed 6 24 124 0xa 0x3 0 1 0
""")
            h = generations(path)
            info = 0x60000CE500
            self.assertIn("+0xcc500", next(matches(h, info, 12)))
            self.assertEqual(len(list(matches(h, info, 121, 1))), 2)
            self.assertTrue(next(matches(h, info, 22)).startswith("#3 "))
            self.assertFalse(list(matches(h, 0x6000102000, 25)))
            self.assertFalse(list(matches(h, info, 9)))

    def test_watcher(self):
        self.watch(False)

    def test_mtk_watcher(self):
        self.watch(True)

    def watch(self, mtk):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            for name, value in (("id", "echo 0"), ("logcat", "echo android"),
                                ("dmesg", "cat sample")):
                script = root/name
                script.write_text("#!/bin/sh\n" + value + "\n")
                script.chmod(0o700)
            pid = os.getpid()
            env = dict(os.environ, PATH=d + os.pathsep + os.environ["PATH"])
            sample = root/"sample"
            sample.write_text("[1.0] DATA_INVALID_FAULT\n")
            with subprocess.Popen(["sh", SRC/"capture9.sh", root], env=env,
                                  stdout=subprocess.PIPE, text=True) as proc:
                try:
                    self.assertIn("armed", proc.stdout.readline())
                    journal = root/f"vk-errors-7-{pid}.log.panvk.v7"
                    os.utime(next(root.glob(".panvk9-armed-*")), (1, 1))
                    journal.write_text("V7 pid=1 mode=HEAP_ISOLATE seconds=1\n")
                    out = journal.with_suffix(".first58")
                    time.sleep(.35)
                    self.assertFalse(out.exists())
                    with sample.open("a") as f:
                        if mtk:
                            f.write("[2.0] mali: Ctx 0_99 Group 0 CSG 1 CSI: 1\n"
                                    "CS_FAULT.EXCEPTION_TYPE: 0x58 (DATA_INVALID_FAULT)\n"
                                    f"[2.1] mali: Ctx {pid}_99 Group 0 CSG 1 CSI: 2\n"
                                    "CS_FAULT.EXCEPTION_TYPE: 0x61 (NE_DATA_INVALID_FAULT)\n"
                                    f"[2.2] mali: Ctx {pid}_99 Group 0 CSG 2 CSI: 1\n"
                                    "CS_FAULT.EXCEPTION_TYPE: 0x58 (DATA_INVALID_FAULT)\n"
                                    "CS_FAULT.EXCEPTION_DATA: 0x30e\n"
                                    "CS_FAULT_INFO.EXCEPTION_DATA: 0x60000CE500\n")
                        else:
                            f.write("[2.1] pid=0 DATA_INVALID_FAULT\n"
                                    f"[2.2] pid={pid} CS_FAULT.EXCEPTION_TYPE: 0x58\n"
                                    "[2.2] CS_FAULT_INFO: 0x60000CE500\n"
                                    f"[2.3] pid={pid} DATA_INVALID_FAULT\n")
                    for _ in range(50):
                        if (out/"dmesg.txt").exists():
                            break
                        time.sleep(.05)
                    with journal.open("a") as f:
                        f.write("FAULT reason=test\n")
                    proc.communicate(timeout=5)
                    self.assertEqual(proc.returncode, 0)
                    self.assertEqual(kernel(out), (2200000000, 0x60000CE500))
                    self.assertTrue(journal.with_suffix(".crash").exists())
                finally:
                    if proc.poll() is None:
                        proc.kill()

    def test_flight(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            exe = root/"probe"
            subprocess.run(["cc", "-pthread", "-Wall", "-Wextra", "-Werror", "-I", SRC,
                            SRC/"ydc_trace.c", "-x", "c", "-", "-o", exe], input=r"""
#include "ydc_trace.h"
#include <stdlib.h>
#include <stdio.h>
#include <unistd.h>
#include <sys/stat.h>
int main(int argc, char **argv) {
    (void)argc;
    uint64_t page[512]={0}, words[128]={123};
    char path[4096];
    int q=1, d=2;
    ydc7_queue(&d,&q,page,1);
    ydc_event("heap_new",&d,4096,1048576,3,1);
    for(int i=0;i<70000;i++) ydc_root(&q,1,4096,words,128,128);
    ydc_snapshot("vt_heap",&q,4096,words,32,1);
    ydc_snapshot("fs_heap",&q,4096,words,32,1);
    if (*argv[1]=='k') {
        snprintf(path,sizeof(path),"%s-%d.log.panvk.first58",getenv("YURN_VK_ERROR_PREFIX"),getpid());
        if (mkdir(path,0700)) return 1;
    } else if (*argv[1]=='d') ydc_event("cs_regs",&q,8192,0x30e58,1,1);
    ydc_event("emit",&q,0,0,1,1);
    page[8]=1;
    page[Y7_BASE/8+Y7_POINTS+Y7_FINISH]=1ull<<32|1;
    ydc_root(&q,1,4096,words,128,128);
    ydc_fault("test",&d,1,0x88,0);
    return 0;
}
""", text=True, check=True)
            for tag in ("kernel_signal", "driver58", "fatal_only"):
                env = dict(os.environ, YURN_VK_ERROR_PREFIX=str(root/tag), YDC_VK_ERRORS="1",
                           YDC_VK_DEEP="1", YDC_MODE="HEAP_ISOLATE")
                subprocess.run([exe, tag], env=env, check=True)
                path = next(root.glob(tag+"*.flight"))
                rows = list(records(path))
                self.assertGreater(next(r.x for r in rows if r.tag == tag), 0)
                self.assertEqual(rows[-1].tag, "fatal_end")
                self.assertEqual(progress(rows[-2]), ((0, 1, 0), {1:["FINISH_FRAGMENT"]}))
                self.assertEqual(rows[0].tag, "root")
                self.assertEqual(len(generations(path.with_suffix(".heap"))), 1)
                subprocess.run(["python", SRC/"report9.py", path], check=True)
                with path.open("ab") as f:
                    f.write(b"x")
                with self.assertRaises(ValueError):
                    list(records(path))
