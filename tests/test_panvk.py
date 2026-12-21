import tempfile
import unittest
from pathlib import Path

from ydc.cli import pick_file
from ydc.core import analyze_file, analyze_session, compare_reports, summary_lines
from ydc.ladder import infer

RULES = Path(__file__).resolve().parents[1] / "rules"
FAULT = "CSF group 1 fatal error: status 0x20c00488 (exception 0x88)"
HEADER = "[YurNLator] PanVK memory: enabled interval_ms=1000 events=true"


def memory(t, size, free=500, suffix=""):
    return (f"panvk-mem{suffix} t={t}.0s devmem={size}.0 priv=12.1 dev_pool=2.3 shader=1.0 "
            "cmd_cs=1.5/8 cmd_desc=2.5/9 cmd_tls=1.1 dev_tls=2.2 desc_pool=3.0/5 "
            "bc_raw=6.6/10 utrace=0.0 other_pool=0.0 misc=0.0 prerast=0.0 "
            "| peaks cmd=10.1 desc_pool=99.0 bc_raw=70.0 dev_tls=3.3 | heap live=9 "
            f"| rss=500.0 anon=400.0 file=100.0 swap=0.0 avail={free}.0")


def android(pid, msg):
    return f"12-21 13:00:34.513 {pid} 12345 E MESA    : {msg}"


class PanvkTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)

    def write(self, name, *rows):
        path = self.root / name
        path.write_text("\n".join(rows), encoding="utf-8")
        return path

    def test_companions(self):
        log = self.write("launcher.txt", HEADER)
        self.write("launcher.panvk-12345.log", memory(0, 100), memory(1, 200, 300),
                   memory(2, 150), memory(3, 0, 20, "-final"))
        self.write("launcher.panvk-23456.log", memory(0, 700))
        self.write("launcher2.panvk-12345.log", memory(0, 900))
        self.write("launcher.panvk-system.log.1", android(12345, FAULT))
        self.write("launcher.panvk-system.log", android(12345, "queueBuffer: fence 4 didn't signal in 3000 ms"))
        self.assertEqual(pick_file(self.root, "", True), log)
        report = analyze_file(log, RULES)
        data = report["panvk"]
        self.assertTrue(data["enabled"])
        first, second = data["processes"]
        self.assertTrue(first["csf_fault"])
        self.assertFalse(second["csf_fault"])
        self.assertEqual(first["samples"], 4)
        self.assertEqual(first["peak_mib"]["devmem"], 200)
        self.assertEqual(first["delta_mib"]["devmem"], 50)
        self.assertEqual(first["min_available_mib"], 300)
        self.assertEqual(first["last"]["mib"]["desc_pool"], 3)
        self.assertEqual(first["last"]["mib"]["cmd_cs"], 1.5)
        self.assertNotIn("before", data["faults"][0])
        self.assertTrue(report["gpu_events"])
        self.assertIn("mali-fence-timeout", [p["rule_id"] for p in report["problems"]])
        self.assertEqual(infer(report), [])
        self.assertIn("GPU_SHAREABILITY_FAULT", "\n".join(summary_lines(report)))
        self.assertEqual(compare_reports(report, report)["panvk_b"], data)

    def test_order_within_logcat(self):
        log = self.write("logcat.log", android(12345, memory(0, 100)), android(23456, memory(1, 200)),
                         android(12345, FAULT), android(12345, memory(2, 300)),
                         android(23456, "CSF group 2 fatal error: status 0xc3"),
                         android(34567, "CSF group 3 fatal error: status 0xfe"))
        a, b, c = analyze_file(log, RULES)["panvk"]["faults"]
        self.assertEqual(a["before"]["mib"]["devmem"], 100)
        self.assertIn("TRANSLATION_FAULT_3", b["name"])
        self.assertEqual(c["code"], "0xfe")
        self.assertNotIn("before", c)

    def test_incomplete(self):
        self.write("wine.log", HEADER)
        self.write("panvk.log", "panvk-mem t=0.0s devmem=1.0")
        report = analyze_session(self.root, RULES)
        self.assertEqual(report["panvk"]["partial"], 1)
        self.assertIn("замеров нет", "\n".join(summary_lines(report)))
        self.write("panvk.log", memory(0, 50))
        self.assertIsNone(analyze_session(self.root, RULES)["panvk"]["processes"][0]["pid"])

    def test_format_assertion(self):
        log = self.write("wine.log", "to_ahardware_buffer_format: unsupported format")
        self.assertIsNone(analyze_file(log, RULES)["summary"]["cause_rule"])
        self.write("wine.log", "to_ahardware_buffer_format(VkFormat): assertion 'unsupported format' failed")
        report = analyze_file(log, RULES)
        self.assertEqual(report["summary"]["cause_rule"], "ahb-unsupported-format")
        self.assertFalse(report["stages"][1]["evidence"])

    def test_tiler_recent_and_mmu(self):
        def sample(t, renew, init):
            return memory(t, 900).replace("heap live=9",
                f"heap live=6 peak=7 init={init}.0 renew={renew} term_sync=0 termq_max=1")
        log = self.write("game.txt", HEADER)
        self.write("game.panvk-17.log", sample(0, 0, 24), sample(24, 5, 44),
                   sample(25, 11, 68), sample(30, 33, 156), memory(31, 0, 10, "-final"))
        self.write("game.panvk-system.log",
                   android(17, "kbase: tiler heaps 4 initial / 400 max chunks of 1024 KiB"),
                   android(17, "CSF group 0 fatal error: status 0x027002c1 (exception 0xc1), sideband 0x0000"),
                   android(17, "CSF group 1 fatal error: status 0x001003c1, sideband 0x1234"),
                   android(17, FAULT))
        report = analyze_file(log, RULES)
        a, b, c = report["panvk"]["faults"]
        self.assertEqual((a["access"], a["sideband"]), ("чтение", "0x0000"))
        self.assertEqual((b["access"], b["sideband"]), ("запись", "0x1234"))
        self.assertNotIn("access", c)
        heap = report["panvk"]["processes"][0]["tiler"]
        self.assertEqual(heap["total"]["renew"], 33)
        self.assertEqual(heap["recent"]["renew"], 22)
        self.assertEqual(heap["recent"]["estimated_freed"], 22)
        self.assertEqual(heap["recent"]["estimated_freed_per_second"], 4.4)
        self.assertIn("Tiler Heap", "\n".join(summary_lines(report)))

    def test_reset_without_chunk_size(self):
        def sample(t, n):
            return memory(t, 250).replace("heap live=9", f"heap live=6 init={n * 4}.0 renew={n}")
        log = self.write("panvk.log", sample(0, 7), sample(1, 0), sample(3, 5))
        stats = analyze_file(log, RULES)["panvk"]["processes"][0]["tiler"]["recent"]
        self.assertEqual(stats["renew_per_second"], 2.5)
        self.assertNotIn("estimated_freed", stats)

    def test_variable_isolation(self):
        def analyze(container, shortcut):
            return analyze_file(self.write("game.txt", "[YurNLator] container variables: " + container,
                                          "[YurNLator] shortcut variables: " + shortcut, HEADER), RULES)
        base = analyze("WINEESYNC=1", "")
        self.assertEqual(base["panvk"]["test"]["state"], "baseline")
        for variable in ("PANVK_KBASE_ASYNC_HEAP_TERM=0", "PANVK_KBASE_ZERO_ALL=1",
                         "PANVK_TLS_SPARSE=0", "PANVK_KBASE_TILER_IR=0"):
            with self.subTest(variable=variable):
                report = analyze("WINEESYNC=1", variable)
                self.assertEqual(report["panvk"]["test"]["state"], "single")
                self.assertIn(variable, "\n".join(summary_lines(report)))
                self.assertIn("четырёх", "\n".join(compare_reports(base, report)["progress_notes"]))
        self.assertEqual(analyze("PANVK_TLS_SPARSE=1", "PANVK_TLS_SPARSE=0")["panvk"]["test"]["state"], "unexpected")
        mixed = analyze("PANVK_KBASE_ZERO_ALL=1", "PANVK_TLS_SPARSE=0")
        self.assertIn("Смешаны", "\n".join(summary_lines(mixed)))

    def test_game_free_thunks(self):
        from ydc.parser import Record
        from ydc.progress import Graphics
        graphics = Graphics()
        for i, (pid, msg) in enumerate([("01", "thunk64_vkFreeMemory "), ("02", "thunk64_vkFreeMemory "),
                                         ("01", "win32u_vkFreeMemory "), ("01", "win32u_vkQueuePresentKHR queue 0")]):
            graphics.observe(Record("wine", i+1, msg, str(i), pid), "vulkan", pid)
        data = graphics.report({"pid": "01"}, {}, "")["vk_free"]
        self.assertEqual((data["calls"], data["presents_after"], data["to_last_present_s"]), (1, 1, 3))

    def test_driver_markers(self):
        def read(option, streams, flags, sync, queued):
            log = self.write("game.txt", "[YurNLator] shortcut variables: " + option, HEADER)
            self.write("game.panvk-system.log",
                       android(85, f"kbase: queue_group_create layout=112 bytes, {streams} CS, csi_handlers {flags}"))
            self.write("game.panvk-85.log", memory(0, 900).replace("heap live=9",
                       f"heap live=6 term_sync={sync} termq_max={queued}"))
            return "\n".join(summary_lines(analyze_file(log, RULES)))
        self.assertIn("без очереди", read("PANVK_KBASE_ASYNC_HEAP_TERM=0", 3, "0x1", 10, 0))
        self.assertIn("Проверьте применение", read("PANVK_KBASE_ASYNC_HEAP_TERM=0", 3, "0x1", 0, 1))
        self.assertIn("соответствует", read("PANVK_KBASE_TILER_IR=0", 1, "0x0", 0, 1))
        self.assertIn("Проверьте применение", read("PANVK_KBASE_TILER_IR=0", 3, "0x1", 0, 1))
