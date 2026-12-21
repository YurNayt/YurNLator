"""Contract between the APK and the separately published Wine probe."""
import hashlib
from pathlib import Path
import re
import struct
import unittest


class VulkanModuleTests(unittest.TestCase):
    def test_pinned_x64_guest(self):
        root = Path(__file__).resolve().parents[1]
        source = (root / "app/src/main/java/com/winlator/cmod/ydc/YdcVulkan.kt").read_text()
        name = re.search(r'YurNLator/main/ydc/modules/(vulkan-\d+.exe)"', source)[1]
        payload = (root / "ydc/modules" / name).read_bytes()
        self.assertIn(f'SHA = "{hashlib.sha256(payload).hexdigest()}"', source)
        self.assertIn(f"SIZE = {len(payload)}L", source)
        self.assertEqual(payload[:2], b"MZ")
        pe, = struct.unpack_from("<I", payload, 0x3c)
        self.assertEqual(struct.unpack_from("<4sH", payload, pe), (b"PE\0\0", 0x8664))
        for symbol in (b"vulkan-1.dll", b"vkCreateComputePipelines", b"vkCmdDispatch",
                       b"vkCmdPipelineBarrier", b"vkWaitForFences", b"vkCmdCopyBufferToImage",
                       b"vkCmdCopyImageToBuffer", b"vkResetDescriptorPool", b"vkCmdDraw",
                       b"vkCreateGraphicsPipelines", b"ydc-permit.txt"):
            self.assertIn(symbol, payload)
