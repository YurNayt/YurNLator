import os
from pathlib import Path
import subprocess
import tempfile
import unittest

from tools.panvk.report7 import decode, fault_vas, geometry, lookup, markers, report

SRC = Path(__file__).resolve().parents[1] / "tools/panvk"


class DevSeven(unittest.TestCase):
    def test_marks(self):
        q = dict(queue="0x1", visibility="2", guaranteed="0")
        r = dict(queue="0x1", job="19", point="8", slot="2", **{"pass": "10"})
        self.assertEqual(markers(None, [], 19, "MARKS")["state"], "no_snapshot")
        self.assertEqual(markers(q, [], 19, "CAPTURE")["state"], "disabled")
        for stale in (dict(r, job="18"), dict(r, slot="1"), dict(r, queue="0x2")):
            self.assertEqual(markers(q, [stale], 19, "WAIT_BEFORE")["state"], "no_marker")
        m = markers(q, [r, dict(r, point="9")], 19, "WAIT_BEFORE")
        self.assertEqual(m["passes"], {10: ["A", "B"]})
        self.assertEqual(m["visibility"], "not_guaranteed")
        self.assertEqual(markers(q, [r], 19+2**32, "WAIT_BEFORE")["state"], "no_marker")

    def test_geometry_at_wait(self):
        with tempfile.TemporaryDirectory() as d:
            trace = Path(d) / "run.panvk"
            trace.write_text("EVENT kind=geom_use obj=0xa gpu=0x40000 bytes=4096 x=0x8000 y=0x2a\n"
                             "EVENT kind=cs_regs obj=0xb gpu=0x8010 bytes=0x30e58 x=1 y=42\n"
                             "EVENT kind=cs_regs obj=0xa gpu=0x8010 bytes=0x30e58 x=1 y=41\n"
                             "EVENT kind=cs_regs obj=0xa gpu=0x8040 bytes=0x30e58 x=1 y=42\n"
                             "EVENT kind=cs_regs obj=0xa gpu=0x9000 bytes=0x30e58 x=1 y=42\n"
                             "EVENT kind=cs_regs obj=0xa gpu=0x40000 bytes=0x30e58 x=1 y=42\n")
            hits = geometry(trace, {"queue": "0xa"}, 42)["observations"]
            self.assertEqual([r["in_first_chunk"] for r in hits], [True, False, False])
            self.assertEqual([r["in_geometry"] for r in hits], [False, False, True])
            self.assertEqual(hits[0]["data"], "0x30e")

    def test_fault_source(self):
        for status in (0x7002c1, 0x067002c1, 0x207002c1):
            self.assertEqual(decode(status)["source"], "fsdc")
        self.assertEqual(decode(0x086002c1)["source"], "plr")
        self.assertIsNone(decode(0x007003c1)["source"])

    def test_dmesg(self):
        text = """[ 100.0] mali: MMU page fault at VA 0x1122 pid=88
[ 100.0] mali: fault address = 0x222 pid=89
[ 110.0] mali: fault address = 0x333 pid=88
[ 100.0] mali: status=0xc1 sideband=0x0"""
        self.assertEqual([x["va"] for x in fault_vas(text, 88, 100000000000)], ["0x1122"])
        self.assertFalse(fault_vas("kbase: status=0xc1 sideband=0x0", 11, 0))
        self.assertEqual(fault_vas("mali: MMU fault VA 0x0", 11, 0)[0]["va"], "0x0")

    def test_reuse(self):
        r = dict(dev="0x1", obj="0x2", va="0x1000", bytes="10", flags="0x1",
                 job="9", mono_ns="11", seq="1", op="alloc")
        history = [r, dict(r, seq="2", op="free"), dict(r, seq="3", op="hold"),
                   dict(r, seq="4", op="unmap"), dict(r, seq="5")]
        self.assertFalse(lookup(0x100a, "0x1", history, ""))
        self.assertFalse(lookup(0x1000, "0x2", history, ""))
        a, b = lookup(0x1001, "0x1", history, "")
        self.assertFalse(a["freed"])
        self.assertTrue(b["freed"])
        self.assertEqual(b["quarantine"], "unmap")
        self.assertEqual(b["offset"], "0x1")

    def test_watcher(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            for name, value in (("id", "0"), ("logcat", "android"), ("dmesg", "kernel")):
                script = root/name
                script.write_text("#!/bin/sh\necho " + value + "\n")
                script.chmod(0o700)
            env = dict(os.environ, PATH=tmp + os.pathsep + os.environ["PATH"])
            with subprocess.Popen(["sh", SRC/"capture7.sh", root], env=env,
                                  stdout=subprocess.PIPE, text=True) as proc:
                self.assertIn("armed", proc.stdout.readline())
                journal = root/"vk-errors-7-123.log.panvk.v7"
                journal.write_text("V7 pid=123\nFAULT reason=test\n")
                stamp = next(root.glob(".panvk7-armed-*"))
                os.utime(stamp, (1, 1))
                try:
                    proc.communicate(timeout=5)
                finally:
                    if proc.poll() is None:
                        proc.kill()
                self.assertEqual(proc.returncode, 0)
                out = journal.with_suffix(".crash")
                self.assertEqual((out/"dmesg.txt").read_text(), "kernel\n")
                self.assertEqual((out/"logcat.txt").read_text(), "android\n")

    def test_native(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            exe = root / "probe"
            subprocess.run(["cc", "-pthread", "-Wall", "-Wextra", "-Werror", "-I", SRC,
                            SRC / "ydc_trace.c", "-x", "c", "-", "-o", exe],
                           input=r"""
#include "ydc_trace.h"
#include <assert.h>
#include <sys/mman.h>
#include <errno.h>
#include <unistd.h>
int main(void) {
   int dev=0, queue=0, bo=0;
   uint64_t page[512]={0};
   if (!ydc_option(Y7_ANY)) return 0;
   if (ydc_option(Y8_HEAP)) {
      assert(ydc_option(Y7_GPU) && !ydc_option(Y7_BEFORE | Y7_AFTER));
      uint64_t base = 0x5fff1de000ull, last = base;
      for (unsigned slot = 0; slot < 4; slot++) {
         uint64_t packed = ydc_geometry(base, slot);
         assert((packed & 4095) == 16);
         assert((packed & ~4095ull) == last + 4096);
         last = (packed & ~4095ull) + 65536;
      }
      assert(last + 4096 == base + 4096 + 4 * Y8_GEOM_STRIDE);
   }
   ydc7_queue(&dev, &queue, page, 2);
   ydc_event("emit",&queue,0,0,1,77);
   ydc_range("BO",&dev,&bo,0x1000,64,1,true);
   ydc_range("BO",&dev,&bo,0x1000,64,1,false);
   struct ydc7_hold *h = ydc7_create(&dev);
   if (ydc_option(Y7_BO)) {
      size_t n=1024*1024;
      void *p=mmap(NULL,n,PROT_READ|PROT_WRITE,MAP_PRIVATE|MAP_ANONYMOUS,-1,0);
      assert(p!=MAP_FAILED && ydc7_defer(h,p,n));
      assert(!ydc7_defer(h,p,n));
      assert(!mprotect(p,n,PROT_READ));
      sleep(2);
      assert(mprotect(p,n,PROT_READ)==-1 && errno==ENOMEM);
   } else assert(!h);
   page[0]=77; page[8]=76; page[16]=76;
   page[Y7_BASE/8 + Y7_POINTS + Y7_A]=(1ull<<32)|77;
   ydc7_wait(&queue,1,77);
   if (!ydc_option(Y7_CAPTURE))
      ydc_fault("group",&dev,0,0x007002c1,0);
   ydc7_queue(&dev,&queue,NULL,0);
   ydc7_destroy(h);
}
""", text=True, check=True)
            for mode in ("", "CAPTURE", "WAIT_BEFORE", "WAIT_AFTER", "MARKS",
                         "BO_QUARANTINE", "HEAP_ISOLATE", "WAIT_AFTER,WAIT_BEFORE"):
                env = dict(os.environ, YURN_VK_ERROR_PREFIX=str(root/"vk-errors-7"),
                           YDC_VK_ERRORS="1", YDC_VK_DEEP="1", YDC_MODE=mode,
                           YDC_BO_MIB="1", YDC_BO_SECONDS="1", YDC_LIVE="0")
                with subprocess.Popen([exe], env=env) as proc:
                    self.assertEqual(proc.wait(), 0)
                path = root/f"vk-errors-7-{proc.pid}.log.panvk.v7"
                if not mode:
                    self.assertFalse(path.exists())
                    continue
                a = report(path)
                if "," in mode:
                    self.assertEqual(a["config"]["mode"], "INVALID")
                    continue
                self.assertEqual(a["config"]["mode"], mode)
                self.assertEqual(a["completed_vt_fs_c"], [77, 76, 76])
                if mode == "CAPTURE":
                    self.assertEqual(a["emitted_subqueue_jobs"], 1)
                    self.assertEqual(a["state"], "queue_closed")
                    continue
                if mode == "BO_QUARANTINE":
                    for k in ("limit", "hold", "unmap"):
                        self.assertEqual(a["bo_counts"][k], 1)
                else:
                    self.assertEqual(a["markers"]["passes"], {1: ["A"]})
                self.assertEqual(a["va_state"], "dmesg_unavailable")
                kernel = root/"kernel"
                kernel.write_text("mali: status=0xc1")
                self.assertEqual(report(path, kernel)["va_state"], "no_mmu_va")
                kernel.write_text("mali: GPU page fault @ VA 0x1003")
                bo = report(path, kernel)["mmu"][0]["bo"][0]
                self.assertEqual(bo["context_job"], 77)
                self.assertTrue(bo["freed"])
