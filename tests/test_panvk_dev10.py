"""Compile the dev10 patch helpers with a simulated compute scoreboard and idle BO list."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

SRC = Path(__file__).resolve().parents[1] / "tools/panvk"


@unittest.skipUnless(shutil.which("clang"), "clang required")
class DevTen(unittest.TestCase):
    def test_wls(self):
        patch = (SRC / "panvk.patch").read_text()
        def helper(name):
            start = patch.index("+" + name + "(")
            return "\n".join(line[1:] for line in patch[start:patch.index("\n+}", start)].splitlines()) + "\n}\n"

        code = """
#include "ydc_trace.h"
#include <assert.h>
#include <stdlib.h>
#define PAN_ARCH 12
#define PANVK_SUBQUEUE_COMPUTE 2
#define VK_COMMAND_BUFFER_LEVEL_PRIMARY 0
#define VK_COMMAND_BUFFER_USAGE_SIMULTANEOUS_USE_BIT 4
struct panvk_device { struct { struct { unsigned all_iters_mask; } sb; } csf; };
struct panvk_cmd_buffer {
   struct { unsigned level; struct { struct panvk_device *device; } base; } vk;
   unsigned flags;
   struct ydc_wls ydc_wls;
};
static unsigned allocs, waits, last_wait, issued[128], sizes[128];
static bool fail;
static uint64_t panvk_cmd_alloc_tls_mem(struct panvk_cmd_buffer *c, unsigned bytes) {
   if (fail) return 0;
   sizes[++allocs] = bytes;
   return allocs;
}
struct cs_builder { int dummy; };
#define to_panvk_device(d) (d)
#define panvk_get_cs_builder(c, q) NULL
static void cs_wait_slots(struct cs_builder *b, unsigned mask) {
   assert(mask == 0xfff8);
   ++waits;
}
struct panvk_priv_bo { unsigned bo; bool freed; };
struct panvk_cmd_pool { struct panvk_priv_bo items[3]; };
#define list_for_each_entry_safe(type, var, list, node) for (type *var = pool->items; var < pool->items + 3; ++var)
#define pan_kmod_bo_size(x) (x)
#define list_del(p) ((void)0)
static void panvk_priv_bo_unref(struct panvk_priv_bo *bo) { bo->freed = true; }
static void
""" + helper("ydc_trim_tls") + """
static uint64_t
""" + helper("ydc_alloc_wls") + """
int main(void) {
   struct panvk_device dev = { .csf.sb.all_iters_mask = 0xfff8 };
   struct panvk_cmd_buffer c = { .vk.base.device = &dev };
   struct panvk_cmd_pool pool = { .items = {{6<<20}, {5<<20}, {2<<20}} };
   ydc_trim_tls(&pool);
   if (ydc_memory21_enabled()) {
      assert(ydc_wls_enabled() && !ydc_tls_idle_limit());
      for (unsigned i = 0; i < 3; i++) assert(pool.items[i].freed);
      for (unsigned i = 0; i < 64; i++) assert(ydc_alloc_wls(&c, 4096, true) == 1);
      assert(allocs == 1 && waits == 63);
      assert(ydc_alloc_wls(&c, 8192, true) == 2);
      assert(ydc_alloc_wls(&c, 4096, true) == 2 && waits == 64);
      c.flags = 4;
      assert(ydc_alloc_wls(&c, 4096, true) == 3);
      c.flags = 0;
      c.vk.level = 1;
      assert(ydc_alloc_wls(&c, 4096, true) == 4);
      c.vk.level = 0;
      assert(ydc_alloc_wls(&c, 4096, false) == 5 && waits == 64);
      return 0;
   }
   if (!ydc_wls_enabled()) {
      assert(!pool.items[1].freed);
      assert(ydc_tls_idle_limit() == SIZE_MAX);
      for (int i = 1; i <= 4; i++) assert(ydc_alloc_wls(&c, 4096, true) == i);
      assert(!waits);
      return 0;
   }
   assert(!pool.items[0].freed && pool.items[1].freed && !pool.items[2].freed);
   for (unsigned i = 0; i < 64; i++) {
      unsigned bytes = 4096u << ((i / 9) % 4);
      unsigned va = ydc_alloc_wls(&c, bytes, true);
      assert(va && sizes[va] >= bytes && issued[va] <= waits);
      issued[va] = waits + 1;
      if (i == 1) assert(allocs == 2 && !waits);
   }
   assert(allocs <= 8 && waits > 0);
   last_wait = waits;
   unsigned before = allocs;
   c.flags = 4;
   assert(ydc_alloc_wls(&c, 4096, true) == before + 1);
   c.flags = 0;
   c.vk.level = 1;
   assert(ydc_alloc_wls(&c, 4096, true) == before + 2);
   c.vk.level = 0;
   assert(ydc_alloc_wls(&c, 4096, false) == before + 3);
   c.ydc_wls = (struct ydc_wls){0};
   fail = true;
   assert(!ydc_alloc_wls(&c, 4096, true));
   fail = false;
   assert(ydc_alloc_wls(&c, 4096, true) == before + 4);
   assert(waits == last_wait);
   ydc_fault("test", &dev, 0, 0, 0);
}
"""
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            exe = root / "probe"
            subprocess.run(["clang", "-std=gnu11", "-I", SRC, "-x", "c", "-", SRC/"ydc_trace.c",
                            "-pthread", "-o", exe], input=code, text=True, check=True)
            env = dict(os.environ, YDC_VK_ERRORS="1", YDC_VK_DEEP="1", YDC_MODE="HEAP_ISOLATE",
                       YURN_VK_ERROR_PREFIX=str(root/"vk"), PANVK_YDC_WLS="1", PANVK_YDC_TLS_CACHE_MB="8")
            subprocess.run([exe], env=env, check=True)
            summary = [line for line in next(root.glob("*.v7")).read_text().splitlines()
                       if line.startswith("WLS ")][-1]
            from tools.shaders.analyze_vk import analyze_driver
            trace = next(root.glob("*.panvk"))
            report = analyze_driver(trace.read_text(), int(trace.name.split("-")[1].split(".")[0]))
            self.assertEqual(report["trace"]["wls_requests"], "69")
            stats = dict(x.split("=") for x in summary.split()[1:])
            self.assertEqual((stats["requests"], stats["failed"], stats["private"]), ("69", "1", "3"))
            self.assertEqual(int(stats["trim_B"]), 5 << 20)
            self.assertGreater(int(stats["avoided_B"]), 0)
            subprocess.run([exe], env=dict(env, PANVK_YDC_WLS="0", PANVK_YDC_TLS_CACHE_MB="off"), check=True)
            subprocess.run([exe], env=dict(env, PANVK_YDC_MEMORY21="1", PANVK_YDC_WLS="0"), check=True)
