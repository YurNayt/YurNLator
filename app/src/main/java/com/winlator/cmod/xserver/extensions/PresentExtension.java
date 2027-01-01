package com.winlator.cmod.xserver.extensions;

import static com.winlator.cmod.xserver.XClientRequestHandler.RESPONSE_CODE_SUCCESS;

import android.util.SparseArray;

import com.winlator.cmod.renderer.GPUImage;
import com.winlator.cmod.renderer.Texture;
import com.winlator.cmod.widget.XServerRendererView;
import com.winlator.cmod.widget.VulkanXServerView;
import com.winlator.cmod.widget.EGLXServerView;
import com.winlator.cmod.widget.DisplayXServerView;
import com.winlator.cmod.xconnector.XInputStream;
import com.winlator.cmod.xconnector.XOutputStream;
import com.winlator.cmod.xconnector.XStreamLock;
import com.winlator.cmod.xserver.Bitmask;
import com.winlator.cmod.xserver.Drawable;
import com.winlator.cmod.xserver.Pixmap;
import com.winlator.cmod.xserver.PixmapManager;
import com.winlator.cmod.xserver.Window;
import com.winlator.cmod.xserver.WindowManager;
import com.winlator.cmod.xserver.XClient;
import com.winlator.cmod.xserver.XLock;
import com.winlator.cmod.xserver.XResource;
import com.winlator.cmod.xserver.XResourceManager;
import com.winlator.cmod.xserver.XServer;
import com.winlator.cmod.xserver.errors.BadImplementation;
import com.winlator.cmod.xserver.errors.BadMatch;
import com.winlator.cmod.xserver.errors.BadPixmap;
import com.winlator.cmod.xserver.errors.BadWindow;
import com.winlator.cmod.xserver.errors.XRequestError;
import com.winlator.cmod.xserver.events.PresentCompleteNotify;
import com.winlator.cmod.xserver.events.PresentConfigureNotify;
import com.winlator.cmod.xserver.events.PresentIdleNotify;

import java.io.IOException;

public class PresentExtension implements Extension,
        XResourceManager.OnResourceLifecycleListener,
        WindowManager.OnWindowModificationListener {
    public static final byte MAJOR_OPCODE = -103;
    public enum Kind { PIXMAP, MSC_NOTIFY }
    public enum Mode { COPY, FLIP, SKIP }

    private final SparseArray<Event> events = new SparseArray<>();
    private final XServer xServer;
    private SyncExtension syncExtension;

    private static class PendingIdle {
        Window window; Pixmap pixmap; int serial; int idleFence;
        volatile long targetNs;
        // Protected by cpuQueue. Never shorten the original FPS deadline.
        boolean retrying;
        long fastSince;
        VulkanXServerView reader;
        long buffer;
        long queuedAt;
        Drawable forwardedBy;

        boolean waitingForReader() {
            if (reader == null || !reader.tracksDirectFrames()) return false;
            // An offscreen Present can still be forwarded by CopyArea.
            if (forwardedBy != null && window.getContent() == forwardedBy
                    && forwardedBy.directSource == pixmap.drawable) return true;
            return !reader.directFrameIdle(buffer);
        }

        PendingIdle(Window w, Pixmap p, int s, int f, long t) {
            window = w; pixmap = p; serial = s; idleFence = f; targetNs = t;
        }
    }

    private Thread cpuPacerThread = null;
    private final java.util.concurrent.PriorityBlockingQueue<PendingIdle> cpuQueue =
        new java.util.concurrent.PriorityBlockingQueue<>(11,
            java.util.Comparator.comparingLong(p -> p.targetNs));

    private static final long FIRE_EARLY_NS = 700_000L;

    // Estimate scheduler oversleep on this thread. React immediately to a late
    // wakeup and decay slowly back to a short final yield on a quiet system.
    private static long nextGuardNs(long guard, long oversleep) {
        long required = Math.min(1_500_000L, oversleep + 430_000L);
        return Math.max(650_000L, Math.max(required, guard - guard / 32));
    }

    /**
     * The FPS limiter releases buffers on its own precise timer thread. The vsync-callback path
     * it replaces rounded every release to the next display vsync (a 60 FPS cap on a 60 Hz panel
     * landed one vsync late now and then: ~55 FPS) and kept only one pending release per window,
     * dropping the others, so the game sometimes waited for a buffer that was never released.
     */
    private void startCpuPacer() {
        if (cpuPacerThread != null) return;
        cpuPacerThread = new Thread(() -> {
            long guardNs = 650_000L;
            while (!Thread.interrupted()) {
                PendingIdle p = cpuQueue.peek();
                if (p == null) {
                    synchronized (cpuQueue) {
                        if (cpuQueue.isEmpty()) {
                            try { cpuQueue.wait(1000L); }
                            catch (InterruptedException stopped) { cpuPacerThread = null; return; }
                            if (cpuQueue.isEmpty()) {
                                cpuPacerThread = null;
                                return;
                            }
                        }
                    }
                    continue;
                }
                long now = System.nanoTime();
                if (now >= p.targetNs) {
                    boolean busy = p.waitingForReader();
                    synchronized (cpuQueue) {
                        // An earlier item can arrive or the window can disappear
                        // during the JNI call. Never remove a different Present.
                        if (!cpuQueue.remove(p)) continue;
                        if (busy) {
                            // Do not spin on the last displayed image while paused.
                            long t = System.nanoTime();
                            p.retrying = true;
                            p.targetNs = t + (t - p.fastSince < 50_000_000L ? 1_000_000L : 8_000_000L);
                            cpuQueue.offer(p);
                            continue;
                        }
                        if (p.reader != null) {
                            WindowTiming wt = windowTimings.get(p.window.id);
                            if (wt != null && wt.lastReader == p) wt.lastReader = null;
                        }
                    }
                    if (p.reader != null) traceRelease(p);
                    sendIdleNotify(p.window, p.pixmap, p.serial, p.idleFence);
                } else {
                    long diff = p.targetNs - now;
                    // Wake once ahead of the final sleep to sample scheduler latency.
                    long sleepNs = p.reader != null ? diff :
                            (diff > 3_000_000L ? diff - 2_000_000L : diff - guardNs);
                    if (sleepNs > 0) {
                        java.util.concurrent.locks.LockSupport.parkNanos(sleepNs);
                        if (p.reader == null) {
                            long oversleep = System.nanoTime() - now - sleepNs;
                            if (oversleep >= 0) guardNs = nextGuardNs(guardNs, oversleep);
                        }
                    } else {
                        Thread.yield();
                    }
                }
            }
        }, "PresentPacer-CPU");
        cpuPacerThread.setDaemon(true);
        cpuPacerThread.setPriority(Thread.MAX_PRIORITY);
        cpuPacerThread.start();
    }

    private static class WindowTiming {
        long nextIdleNs;
        PendingIdle lastReader;
    }
    private final java.util.concurrent.ConcurrentHashMap<Integer, WindowTiming> windowTimings =
        new java.util.concurrent.ConcurrentHashMap<>();

    private long releaseCount;
    private long maxHoldNs;

    private void traceRelease(PendingIdle p) {
        long held = System.nanoTime() - p.queuedAt;
        maxHoldNs = Math.max(maxHoldNs, held);
        if ((releaseCount++ & 255) == 0) {
            android.util.Log.i("YDC-Present", "Mali idle count=" + releaseCount
                    + " pixmap=" + p.pixmap.id + " serial=" + p.serial
                    + " maxHoldUs=" + maxHoldNs / 1000 + " pending=" + cpuQueue.size());
            maxHoldNs = 0;
        }
    }

    // A replacement may make the previous AHB reusable even after a long pause.
    // Wake the pacer, which still checks directSource and the GPU fences via JNI.
    private void replaceReader(WindowTiming wt, PendingIdle next, long now) {
        synchronized (cpuQueue) {
            PendingIdle old = wt.lastReader;
            wt.lastReader = next;
            if (old == null) return;
            old.fastSince = now;
            if (!old.retrying || !cpuQueue.remove(old)) return;
            old.targetNs = now;
            cpuQueue.offer(old);
            java.util.concurrent.locks.LockSupport.unpark(cpuPacerThread);
        }
    }

    private void scheduleIdleNotify(Window window, Pixmap pixmap, int serial,
                                     int idleFence, int targetFps, XServerRendererView renderer,
                                     Drawable forwardedBy) {
        VulkanXServerView reader = renderer instanceof VulkanXServerView
                && ((VulkanXServerView) renderer).tracksDirectFrames()
                && pixmap.drawable.isDirectScanout() && pixmap.drawable.backingAHB != 0
                ? (VulkanXServerView) renderer : null;
        WindowTiming wt = windowTimings.get(window.id);
        if (targetFps <= 0 && reader == null) {
            if (wt != null) replaceReader(wt, null, System.nanoTime());
            sendIdleNotify(window, pixmap, serial, idleFence);
            return;
        }

        if (wt == null) wt = windowTimings.computeIfAbsent(window.id, k -> new WindowTiming());
        long now = System.nanoTime();
        long fireTime = now;
        if (targetFps > 0) {
            final long frameNs = 1_000_000_000L / targetFps;
            if (wt.nextIdleNs <= now - frameNs) {
                wt.nextIdleNs = now + frameNs;
            } else {
                wt.nextIdleNs += frameNs;
            }
            fireTime = wt.nextIdleNs - FIRE_EARLY_NS;
        }

        PendingIdle p = new PendingIdle(window, pixmap, serial, idleFence, fireTime);
        p.reader = reader;
        p.forwardedBy = forwardedBy;
        p.buffer = pixmap.drawable.backingAHB;
        p.queuedAt = p.fastSince = now;
        synchronized (cpuQueue) {
            replaceReader(wt, reader == null ? null : p, now);
            cpuQueue.offer(p);
            startCpuPacer();
            // notify wakes an empty queue, unpark interrupts a later deadline.
            if (cpuQueue.peek() == p) java.util.concurrent.locks.LockSupport.unpark(cpuPacerThread);
            cpuQueue.notifyAll();
        }
    }

    private static abstract class ClientOpcodes {
        static final byte QUERY_VERSION = 0;
        static final byte PRESENT_PIXMAP = 1;
        static final byte SELECT_INPUT = 3;
    }

    private static class Event {
        Window window;
        XClient client;
        int id;
        Bitmask mask;
    }

    public PresentExtension(XServer xServer) {
        this.xServer = xServer;
        xServer.windowManager.addOnResourceLifecycleListener(this);
        xServer.windowManager.addOnWindowModificationListener(this);
    }

    @Override public String getName() { return "Present"; }
    @Override public byte getMajorOpcode() { return MAJOR_OPCODE; }
    @Override public byte getFirstErrorId() { return 0; }
    @Override public byte getFirstEventId() { return 0; }

    private void sendConfigureNotify(Window window, int pixmapFlags) {
        synchronized (events) {
            for (int i = 0; i < events.size(); i++) {
                Event event = events.valueAt(i);
                if (event.window == window
                        && event.mask.isSet(PresentConfigureNotify.getEventMask())) {
                    event.client.sendEvent(
                            new PresentConfigureNotify(event.id, window, pixmapFlags));
                }
            }
        }
    }

    private void sendIdleNotify(Window window, Pixmap pixmap, int serial, int idleFence) {
        if (idleFence != 0 && syncExtension != null)
            syncExtension.setTriggered(idleFence);
        synchronized (events) {
            for (int i = 0; i < events.size(); i++) {
                Event e = events.valueAt(i);
                if (e.window == window && e.mask.isSet(PresentIdleNotify.getEventMask()))
                    e.client.sendEvent(new PresentIdleNotify(e.id, window, pixmap, serial, idleFence));
            }
        }
    }

    private void sendCompleteNotify(Window window, int serial, Kind kind, Mode mode, long ust, long msc) {
        synchronized (events) {
            for (int i = 0; i < events.size(); i++) {
                Event e = events.valueAt(i);
                if (e.window == window && e.mask.isSet(PresentCompleteNotify.getEventMask()))
                    e.client.sendEvent(new PresentCompleteNotify(e.id, window, serial, kind, mode, ust, msc));
            }
        }
    }

    private void flushClientOutput(XClient client) {
        try {
            try (XStreamLock ignored = client.getOutputStream().lock()) {}
        } catch (IOException ignored) {}
    }

    private static void queryVersion(XClient client, XInputStream in, XOutputStream out) throws IOException {
        in.skip(8);
        try (XStreamLock lock = out.lock()) {
            out.writeByte(RESPONSE_CODE_SUCCESS);
            out.writeByte((byte)0);
            out.writeShort(client.getSequenceNumber());
            out.writeInt(0);
            out.writeInt(1);
            out.writeInt(2);
            out.writePad(16);
        }
    }

    private void presentPixmap(XClient client, XInputStream in, XOutputStream out)
            throws IOException, XRequestError {
        int windowId = in.readInt();
        int pixmapId = in.readInt();
        int serial   = in.readInt();
        in.skip(8);
        short xOff = in.readShort();
        short yOff = in.readShort();
        in.skip(8);
        int idleFence = in.readInt();
        in.skip(client.getRemainingRequestLength());

        Window window = client.xServer.windowManager.getWindow(windowId);
        if (window == null) throw new BadWindow(windowId);

        Pixmap pixmap = client.xServer.pixmapManager.getPixmap(pixmapId);
        if (pixmap == null) throw new BadPixmap(pixmapId);

        Drawable content = window.getContent();
        if (content == null || !PixmapManager.canPresent(content.visual, pixmap.drawable.visual))
            throw new BadMatch();

        XServerRendererView renderer = client.xServer.getXServerView();
        int targetFps;
        if (renderer instanceof VulkanXServerView) {
            targetFps = ((VulkanXServerView) renderer).getFpsLimit();
        } else if (renderer instanceof EGLXServerView) {
            targetFps = ((EGLXServerView) renderer).getFpsLimit();
        } else if (renderer instanceof DisplayXServerView) {
            targetFps = ((DisplayXServerView) renderer).getFpsLimit();
        } else {
            targetFps = 0;
        }

        long ust = System.nanoTime() / 1000;
        long msc = ust / (targetFps > 0 ? (1_000_000L / targetFps) : (1_000_000L / 60));

        synchronized (content.renderLock) {
            boolean supportsDirectScanout =
                renderer instanceof VulkanXServerView ||
                renderer instanceof EGLXServerView ||
                renderer instanceof DisplayXServerView;

            // Direct scanout only when the window is really on screen. Wine moves a game's Vulkan
            // surface "offscreen" (an unmapped parent or a Composite redirect: child windows,
            // DPI scaling, failed mode changes) and then copies the window's content itself; a
            // frame handed straight to the renderer never reached that content: black screen.
            XCompositeExtension composite = client.xServer.getExtension(XCompositeExtension.MAJOR_OPCODE);
            boolean onScreen = window.getMapState() == Window.MapState.VIEWABLE
                    && (composite == null || !composite.isRedirected(window));

            if (renderer != null && renderer.frameDiagnostics != null)
                renderer.frameDiagnostics.present(pixmap.drawable, windowId, pixmapId, serial, onScreen);

            if (supportsDirectScanout && pixmap.drawable.isDirectScanout() && onScreen) {
                content.directSource = null;
                sendCompleteNotify(window, serial, Kind.PIXMAP, Mode.FLIP, ust, msc);
                flushClientOutput(client);
                renderer.onUpdateWindowContentDirect(window, pixmap.drawable, xOff, yOff);
                scheduleIdleNotify(window, pixmap, serial, idleFence, targetFps, renderer, null);
            } else if (supportsDirectScanout && pixmap.drawable.isDirectScanout()) {
                // Offscreen: no CPU copy. Wine copies this window onto the visible one next
                // (CopyArea), which then shows the frame directly (DrawRequests.copyArea).
                com.winlator.cmod.xserver.OffscreenStats.presentsOffscreen.incrementAndGet();
                content.directXOff = xOff;
                content.directYOff = yOff;
                content.directSource = pixmap.drawable;
                sendCompleteNotify(window, serial, Kind.PIXMAP, Mode.COPY, ust, msc);
                flushClientOutput(client);
                scheduleIdleNotify(window, pixmap, serial, idleFence, targetFps, renderer, content);
            } else {
                if (onScreen) com.winlator.cmod.xserver.OffscreenStats.visibleCpuCopy.incrementAndGet();
                else com.winlator.cmod.xserver.OffscreenStats.presentsCpuCopy.incrementAndGet();
                content.directSource = null;
                content.copyArea((short)0, (short)0, xOff, yOff,
                    pixmap.drawable.width, pixmap.drawable.height, pixmap.drawable);
                sendCompleteNotify(window, serial, Kind.PIXMAP, Mode.COPY, ust, msc);
                flushClientOutput(client);
                scheduleIdleNotify(window, pixmap, serial, idleFence, targetFps, renderer, null);
            }
        }
    }

    private void selectInput(XClient client, XInputStream in, XOutputStream out)
            throws IOException, XRequestError {
        int eventId  = in.readInt();
        int windowId = in.readInt();
        Bitmask mask = new Bitmask(in.readInt());

        Window window = client.xServer.windowManager.getWindow(windowId);
        if (window == null) throw new BadWindow(windowId);


        synchronized (events) {
            Event event = events.get(eventId);
            if (event != null) {
                if (event.window != window || event.client != client) throw new BadMatch();
                if (!mask.isEmpty()) event.mask = mask;
                else events.remove(eventId);
            } else {
                event = new Event();
                event.id     = eventId;
                event.window = window;
                event.client = client;
                event.mask   = mask;
                events.put(eventId, event);
            }
        }
    }

    @Override
    public void onUpdateWindowGeometry(Window window, boolean resized) {
        sendConfigureNotify(window, 0);
    }

    @Override
    public void onFreeResource(XResource resource) {
        if (!(resource instanceof Window)) return;

        Window window = (Window)resource;
        synchronized (events) {
            for (int i = events.size() - 1; i >= 0; i--) {
                Event event = events.valueAt(i);
                if (event.window != window) continue;

                if (event.mask.isSet(PresentConfigureNotify.getEventMask())) {
                    event.client.sendEvent(new PresentConfigureNotify(
                            event.id,
                            window,
                            PresentConfigureNotify.PIXMAP_FLAG_WINDOW_DESTROYED));
                }
                events.removeAt(i);
            }
        }

        synchronized (cpuQueue) { cpuQueue.removeIf(item -> item.window == window); }
        windowTimings.remove(window.id);
    }

    @Override
    public void handleRequest(XClient client, XInputStream in, XOutputStream out)
            throws IOException, XRequestError {
        int opcode = client.getRequestData();
        if (syncExtension == null)
            syncExtension = client.xServer.getExtension(SyncExtension.MAJOR_OPCODE);

        switch (opcode) {
            case ClientOpcodes.QUERY_VERSION:
                queryVersion(client, in, out);
                break;
            case ClientOpcodes.PRESENT_PIXMAP:
                // Serialize replacement of directSource with CopyArea/GetImage
                // so no forwarding of an old pixmap can start after idle.
                try (XLock lock = client.xServer.lock(XServer.Lockable.WINDOW_MANAGER,
                        XServer.Lockable.DRAWABLE_MANAGER)) {
                    presentPixmap(client, in, out);
                }
                break;
            case ClientOpcodes.SELECT_INPUT:
                try (XLock lock = client.xServer.lock(XServer.Lockable.WINDOW_MANAGER)) {
                    selectInput(client, in, out);
                }
                break;
            default:
                throw new BadImplementation();
        }
    }
}
