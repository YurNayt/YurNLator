import tempfile
from pathlib import Path
import unittest

from tools.shaders.analyze_vk import analyze, read_faults

DUMP = """BEGIN pid=42 seq=51 CLOCK_MONOTONIC=18.100
CLOCK_REALTIME=1797935698.383084009
trigger code=-4 VK_ERROR_DEVICE_LOST calls=1 repeats=0
MEMORY live=1 types=1 address_queries=1
TYPE index=0 heap=0 flags=0x6 visible=1 coherent=1 cached=0
ALLOC memory=0x123 memory_seq=10 bytes=128 type=0 map_seq=13 unmap_seq=0 flush_seq=0 invalidate_seq=0
BDA buffer=0xab buffer_seq=11 gpu=0x2100000000 bytes=128 memory_seq=10 retired_seq=0
SUBMIT submit_seq=50 VkResult=0 queue=0x42
CMD cmd_seq=17 vkCmdBindVertexBuffers buffer_seq=11 memory_seq=10
CMD cmd_seq=18 vkCmdDraw shaderStages=0x1234
END_SUBMIT missing_commands=0 missing_updates=0
seq=51 mono_ns=100 tid=2 vkQueuePresentKHR VkResult=-4 VK_ERROR_DEVICE_LOST duration_ns=10000000000 signal_submit=50
END
"""


class DossierTest(unittest.TestCase):
    def test_pid_clock_and_match(self):
        with tempfile.TemporaryDirectory() as root:
            path = Path(root) / "launcher.panvk-system.log"
            path.write_text("".join(
                f"12-22 13:34:49.027 42 100 E MESA    : kbase: CSF group {i} fatal error: "
                "status 0x2b0002c1 (exception 0xc1), sideband 0x210000007f\n" for i in [0, 1]))
            faults = read_faults([path, path])
        report = analyze(DUMP, faults, 3)
        self.assertEqual(report["linked_submits"], [50])
        self.assertEqual(report["fault"]["groups"], [0, 1])
        self.assertEqual(report["address_matches"][0]["offset"], 127)
        self.assertEqual(report["address_matches"][0]["referenced_in"], [50])
        self.assertTrue(report["allocations"][0]["mapped"])
        self.assertEqual(report["recent"][0]["stages"], {"0x1234": 1})
        self.assertIsNone(analyze(DUMP, faults, 4)["fault"])
        self.assertIsNone(analyze(DUMP.replace("pid=42", "pid=45"), faults, 3)["fault"])
        self.assertFalse(analyze(DUMP.replace("gpu=0x2100000000", "gpu=0x20ffffffff"), faults, 3)["address_matches"])

    def test_missing_data_is_not_a_match(self):
        self.assertIn("error", analyze(DUMP[:-5], {}, 3))
        self.assertIn("error", analyze(DUMP.replace("code=-4 ", "code=-1 "), {}, 3))
        report = analyze(DUMP.replace("signal_submit=50", "submit_seq=40"), {}, 3)
        self.assertEqual(report["outside_history"], [40])
        self.assertFalse(report["address_matches"])
        self.assertFalse(report["allocations"])
