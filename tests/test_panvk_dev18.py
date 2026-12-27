import os
from pathlib import Path
import subprocess
import tempfile
import unittest

from tools.panvk.report18 import analyze

SRC = Path(__file__).resolve().parents[1] / "tools/panvk"


class Dev18(unittest.TestCase):
    def test_profile_hashes_submission_and_retirement(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            exe = root / "probe"
            subprocess.run(["cc", "-pthread", "-Wall", "-Wextra", "-Werror", "-I", SRC,
                            SRC/"ydc_trace.c", "-x", "c", "-", "-o", exe], input=r"""
#include "ydc_trace.h"
#include <assert.h>
#include <string.h>
int main(int argc, char **argv) {
    (void)argc;
    if (!strcmp(argv[1],"legacy")) {
        assert(!ydc_option(Y18_BASE | Y18_FS));
        assert(ydc_option(Y8_HEAP) && ydc_option(Y15_WAIT) && ydc_option(Y17_HORIZONTAL));
        assert(ydc_wls_enabled() && !ydc18_session());
        return 0;
    }
    assert(ydc_option(Y18_BASE) && ydc_option(Y13_FS) && ydc_option(Y12_PHASES));
    assert(!ydc_option(Y8_HEAP | Y14_SYNC | Y15_WAIT | Y15_CPU | Y16_DRAIN |
                      Y17_HORIZONTAL | Y12_DEFER | YDC_SYNC | YDC_HOLD | Y7_BO));
    assert(!ydc_wls_enabled() && ydc_tls_idle_limit()==SIZE_MAX && ydc18_session());
    int q=1,dev=2;
    uint64_t page[512]={0};
    ydc7_queue(&dev,&q,page,2);
    struct ydc18_info a={.discard=true, .dynamic=1, .loops=1}, b={.depth=true};
    memset(a.hash,0xab,32);
    memset(b.hash,0xcd,32);
    a.stub=ydc18_selected(a.hash);
    assert(a.stub==(!strcmp(argv[1],"stub")));
    assert(!ydc18_selected(b.hash));
    unsigned id=ydc18_shader(&a,0x1000,512,32,8);
    unsigned id2=ydc18_shader(&b,0x2000,128,64,16);
    struct ydc18_pass state;
    for (unsigned j=1;j<=4;j++) {
        ydc18_begin(&state);
        ydc18_draw(&state,1,j==2?id2:id);
        ydc18_draw(&state,1,j==2?id:id2);
        ydc18_draw(&state,1,id);
        ydc18_pass_end(&state,1,974,550,5);
        ydc18_bind(&q,0x5555,state.recording);
        ydc_event("emit",&q,0x5555,128,1,j);
        if (j<4) ydc18_publish(&q,j);
    }
    page[8]=2; page[0]=3; page[16]=3;
    page[Y7_BASE/8+Y7_POINTS+Y7_FRAGMENT]=(1ull<<32)|3;
    if (!strcmp(argv[1],"close")) {
       page[8]=3;
       ydc7_queue(&dev,&q,NULL,0);
    } else ydc_fault("group",&dev,0,0x72,0);
}
""", text=True, check=True)
            for mode in ("legacy", "stub", "close", "bad"):
                env = {k: v for k, v in os.environ.items() if not k.startswith(("YDC_", "PANVK_"))}
                env.update(YURN_VK_ERROR_PREFIX=str(root/mode), YDC_VK_ERRORS="1", YDC_VK_DEEP="1",
                           YDC_MODE="BASELINE" if mode != "legacy" else "HEAP_ISOLATE",
                           PANVK_DEBUG="implicit_others_inv", PANVK_KBASE_HEAP_RENEW_WORK="16384",
                           PANVK_KBASE_COHERENT_POOLS="1", PANVK_YDC_FS_WAIT="1", PANVK_YDC_LITE="1",
                           PANVK_YDC_PHASES="1", PANVK_YDC_DEFER="1", PANVK_YDC_FS_SYNC="1",
                           PANVK_YDC_CPU_SYNC="1", PANVK_YDC_FS_HORIZONTAL="1", PANVK_YDC_FS_DRAIN="1")
                if mode != "legacy":
                    env.update(YDC_HOLD="1", PANVK_YDC_FS_LIST="1")
                if mode == "stub":
                    env["PANVK_YDC_FS_STUB"] = "11"*32 + "," + "AB"*32
                if mode == "bad":
                    env["PANVK_YDC_FS_STUB"] = "ab"*32 + ",xyz"
                subprocess.run([exe, mode], env=env, check=True)
                journal = next(root.glob(mode+"-*.v7"))
                if mode == "legacy":
                    self.assertNotIn("CONFIG18", journal.read_text())
                    continue
                self.assertIn("PANVK_DEBUG=off PANVK_KBASE_HEAP_RENEW_WORK=65536 PANVK_KBASE_COHERENT_POOLS=0",
                              journal.read_text().splitlines()[1])
                text = "\n".join(analyze(journal))
                self.assertIn("last_FS=3", text)
                self.assertIn("974x550 rt=5 shaders=2 draws=3 sent=3 completed=" +
                              ("3" if mode == "close" else "2"), text)
                self.assertIn("replaced=" + ("ab"*32 if mode == "stub" else "none"), text)
                self.assertIn("marks=1:RUN_FRAGMENT", text)
                if mode == "close":
                    self.assertIn("status=CLOSE", text)
                else:
                    self.assertIn("status=FAULT reason=group code=0x72", text)
                    self.assertIn("data_loop=1", text)
                if mode == "bad":
                    self.assertIn("Неверный список", text)
