"""Host tests for the X11 Present release path (no Android or GPU needed)."""
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

APP = Path(__file__).resolve().parents[1] / 'app/src/main'


class PresentTests(unittest.TestCase):
    def test_surface_wait(self):
        with tempfile.TemporaryDirectory() as d:
            exe = Path(d) / 'wait'
            subprocess.run(['c++' if shutil.which('c++') else 'clang++', '-std=c++17',
                            '-Wall', '-Wextra', '-Werror', '-I', APP/'cpp',
                            Path(__file__).with_name('surface_wait.cpp'), '-o', exe], check=True)
            subprocess.run([exe], check=True, timeout=5)

    def test_resize_retires_old_content(self):
        v = APP / 'cpp/winlator/renderer/vulkan'
        src = (v / 'VulkanRendererContext.cpp').read_text()

        def method(name):
            start = src.index('void VulkanRendererContext::' + name + '(')
            return src[start:src.index('\n}', start)+2].replace('VulkanRendererContext::', '')

        with tempfile.TemporaryDirectory() as d:
            exe = Path(d) / 'resize'
            subprocess.run(['c++' if shutil.which('c++') else 'clang++', '-std=c++17',
                            '-Wall', '-Wextra', '-Werror', '-I', v, '-x', 'c++', '-', '-o', exe],
                           check=True, text=True, input=r"""
#include "AhbOwners.h"
#include <atomic>
#include <cassert>
#include <condition_variable>
#include <mutex>
struct AHardwareBuffer {};
struct Node { int64_t contentId; int x,y,width,height; };
struct RenderEntry { int64_t id; };
struct WinTex { bool isAHB; };
struct Context {
    std::mutex renderMutex;
    std::condition_variable dirtyCV;
    std::atomic<bool> needsRender{};
    bool treeDirty{};
    std::unordered_map<int64_t,Node> windowTree;
    std::unordered_map<int64_t,WinTex> texMap;
    std::vector<RenderEntry> renderList;
    AhbOwners windowAhbs;
    int retired{};
    void destroyWinTex(WinTex&) { assert(false); }
    void retireAhbImport(AHardwareBuffer*) { ++retired; }
""" + '\n'.join(method(n) for n in ('removeWindow', 'removeWindowLocked', 'updateWindowGeometryNode')) + r"""
};
int main() {
    Context c;
    c.windowTree[7] = {};
    AHardwareBuffer images[101];
    for (int id=1; id<=101; ++id) {
        auto bind = [&] {
            c.texMap[id] = {true};
            assert(!c.windowAhbs.bind(id, &images[id-1]));
        };
        if (id%2) bind();
        c.updateWindowGeometryNode(7, id, 0, 0, 640, 480);
        if (!(id%2)) bind();
        c.updateWindowGeometryNode(7, id, 1, 1, 640, 480);
        assert(c.texMap.size()==1 && c.texMap.count(id) && c.retired==id-1);
    }
    c.removeWindow(101);
    assert(c.texMap.empty() && c.retired==101);
}
""")
            subprocess.run([exe], check=True, timeout=5)

    def test_shared_ahb_imports(self):
        with tempfile.TemporaryDirectory() as d:
            exe = Path(d) / 'owners'
            subprocess.run(['c++' if shutil.which('c++') else 'clang++', '-std=c++17',
                            '-Wall', '-Wextra', '-Werror', '-I', APP/'cpp/winlator/renderer/vulkan',
                            '-x', 'c++', '-', '-o', exe], check=True, text=True, input=r"""
#include "AhbOwners.h"
#include <cassert>
struct AHardwareBuffer {};
int main() {
    AHardwareBuffer buffers[301];
    AhbOwners cache;
    int retired[301]{};
    auto retire = [&](AHardwareBuffer* b) { assert(++retired[b - buffers] == 1); };
    for (int i = 0; i < 50; ++i) {
        assert(!cache.bind(1, buffers));
        assert(!cache.bind(2, buffers));
    }
    cache.remove(1, retire);
    cache.remove(1, retire);
    assert(!retired[0]);
    assert(!cache.bind(3, buffers));
    // 100 swapchain replacements in one window, keeping a shared image in another.
    for (int group = 0; group < 100; ++group) {
        for (int i = 0; i < 12; ++i) {
            auto* old = cache.bind(2, &buffers[1 + 3 * group + i % 3]);
            if (old) retire(old);
        }
        assert(!retired[0]);
        for (int i = 1; i <= 3; ++i) assert(!retired[3 * group + i]);
    }
    assert(std::count(retired, retired + 301, 1) == 292);
    cache.remove(2, retire);
    assert(!retired[0]);
    cache.remove(3, retire);
    for (int n : retired) assert(n == 1);
    // Global teardown releases imports separately. No stale owners after reuse.
    assert(!cache.bind(4, buffers));
    cache.clear();
    assert(!cache.bind(5, buffers));
    retired[0] = 0;
    cache.remove(5, retire);
    assert(retired[0] == 1);
}
""")
            subprocess.run([exe], check=True)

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
        // A newly queued earlier release must interrupt a long park.
        Window slow = new Window(), fast = new Window();
        slow.id = 43; fast.id = 44;
        XServerRendererView plain = new XServerRendererView();
        scheduleIdleNotify(slow,new Pixmap(6),6,0,2,plain,null);
        Thread.sleep(25);
        scheduleIdleNotify(fast,new Pixmap(7),7,0,60,plain,null);
        if (!Integer.valueOf(7).equals(events.poll(250,TimeUnit.MILLISECONDS)))
            throw new AssertionError("earlier Present was delayed");
        check(6);
        // A replacement may expedite a retry, but never a first FPS deadline.
        WindowTiming timing = new WindowTiming();
        PendingIdle old = new PendingIdle(w,new Pixmap(8),8,0,Long.MAX_VALUE);
        timing.lastReader = old;
        synchronized (cpuQueue) {
            cpuQueue.offer(old);
            replaceReader(timing,null,123);
            if (old.targetNs!=Long.MAX_VALUE) throw new AssertionError("early FPS release");
            old.retrying=true;
            timing.lastReader=old;
            replaceReader(timing,null,456);
            if (old.targetNs!=456 || old.fastSince!=456 || !cpuQueue.remove(old))
                throw new AssertionError("missed replacement");
        }
        long guard = nextGuardNs(650_000L, 3_000_000L);
        if (guard != 1_500_000L) throw new AssertionError();
        for (int i=0; i<100; ++i) guard = nextGuardNs(guard, 0);
        if (guard != 650_000L) throw new AssertionError();
    }
    public static void main(String[] args) throws Exception {new Probe().test();}
}
""")
            subprocess.run(['javac', probe], check=True)
            subprocess.run(['java', '-cp', d, 'Probe'], check=True, timeout=10)
