"""Host tests for the X11 Present release path (no Android or GPU needed)."""
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

APP = Path(__file__).resolve().parents[1] / 'app/src/main'


class PresentTests(unittest.TestCase):
    def test_frame_fences(self):
        with tempfile.TemporaryDirectory() as d:
            exe = Path(d) / 'fences'
            subprocess.run(['c++' if shutil.which('c++') else 'clang++', '-std=c++17',
                            '-Wall', '-Wextra', '-Werror', '-I', APP/'cpp/winlator/renderer/vulkan',
                            '-x', 'c++', '-', '-o', exe], check=True, text=True, input=r"""
#include "DirectFrameReads.h"
#include <cassert>
int main() {
    DirectFrameReads<2> reads;
    bool done[2] = {};
    auto ready = [&](size_t i) { return done[i]; };
    reads.begin(0);
    reads.sample(0, 100);
    reads.sample(0, 200);
    assert(reads.idle(300, ready)); // replaced before recording
    assert(!reads.idle(100, [](size_t) { assert(false); return true; }));
    reads.submit(0);
    reads.begin(1);
    reads.sample(1, 100); // another draw of the same image
    reads.submit(1);
    reads.cancel(1); // a later failure cannot undo a successful submit
    done[0] = true;
    assert(!reads.idle(100, ready));
    assert(reads.idle(200, ready));
    reads.begin(0);
    reads.sample(0, 300);
    reads.cancel(0);
    assert(reads.idle(300, ready));
    done[1] = true;
    assert(reads.idle(100, ready));
    reads.begin(0);
    reads.sample(0, 400);
    reads.submit(0);
    reads.begin(0); // renderer has waited for this slot before reuse
    assert(reads.idle(400, ready));
}
""")
            subprocess.run([exe], check=True)

    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'requires JDK')
    def test_present_queue(self):
        src = (APP/'java/com/winlator/cmod/xserver/extensions/PresentExtension.java').read_text()
        # Exercise the production pacer with a controllable renderer and X event sink.
        code = src[src.index('    private static class PendingIdle'):src.index('    private static abstract class ClientOpcodes')]
        with tempfile.TemporaryDirectory() as d:
            probe = Path(d)/'Probe.java'
            probe.write_text("""
import java.util.concurrent.*;
class Probe {
    static class Drawable {
        volatile Drawable directSource;
        long backingAHB;
        boolean isDirectScanout() {return true;}
    }
    static class Window {
        int id = 42;
        Drawable content = new Drawable();
        Drawable getContent() {return content;}
    }
    static class Pixmap {
        int id;
        Drawable drawable = new Drawable();
        Pixmap(int id) {this.id=id; drawable.backingAHB=id;}
    }
    static class XServerRendererView {}
    static class VulkanXServerView extends XServerRendererView {
        volatile long busy = 1;
        boolean tracksDirectFrames() {return true;}
        boolean directFrameIdle(long b) {return busy!=b;}
    }
    static class android {static class util {static class Log {static void i(String k,String s){}}}}
    BlockingQueue<Integer> events = new LinkedBlockingQueue<>();
    void sendIdleNotify(Window w, Pixmap p, int serial, int idle) {events.add(serial);}
""" + code + """
    void check(int expected) throws Exception {
        Integer got=events.poll(2,TimeUnit.SECONDS);
        if(got==null || got!=expected) throw new AssertionError(got);
    }
    void test() throws Exception {
        Window w=new Window();
        VulkanXServerView r=new VulkanXServerView();
        scheduleIdleNotify(w,new Pixmap(1),1,0,0,r,null);
        scheduleIdleNotify(w,new Pixmap(2),2,0,0,r,null);
        check(2);
        r.busy=0; check(1);
        Pixmap third=new Pixmap(3);
        w.content.directSource=third.drawable;
        scheduleIdleNotify(w,third,3,0,0,r,w.content);
        scheduleIdleNotify(w,new Pixmap(4),4,0,0,new XServerRendererView(),null);
        check(4);
        if(events.poll(20,TimeUnit.MILLISECONDS)!=null) throw new AssertionError();
        w.content.directSource=null; check(3);
        long start=System.nanoTime();
        scheduleIdleNotify(w,new Pixmap(5),5,0,20,r,null); check(5);
        if(System.nanoTime()-start<45_000_000L) throw new AssertionError();
        if(events.poll(20,TimeUnit.MILLISECONDS)!=null) throw new AssertionError();
    }
    public static void main(String[] args) throws Exception {new Probe().test();}
}
""")
            subprocess.run(['javac', probe], check=True)
            subprocess.run(['java', '-cp', d, 'Probe'], check=True, timeout=10)
