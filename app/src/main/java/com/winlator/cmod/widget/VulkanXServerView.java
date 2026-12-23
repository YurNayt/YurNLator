package com.winlator.cmod.widget;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;

import com.winlator.cmod.R;
import com.winlator.cmod.renderer.GPUImage;
import com.winlator.cmod.xserver.Bitmask;
import com.winlator.cmod.xserver.Cursor;
import com.winlator.cmod.xserver.Drawable;
import com.winlator.cmod.xserver.Pixmap;
import com.winlator.cmod.xserver.Pointer;
import com.winlator.cmod.xserver.Property;
import com.winlator.cmod.xserver.Window;
import com.winlator.cmod.xserver.WindowAttributes;
import com.winlator.cmod.xserver.WindowManager;
import com.winlator.cmod.xserver.XServer;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import dalvik.annotation.optimization.FastNative;

@SuppressLint("ViewConstructor")
public class VulkanXServerView extends XServerRendererView implements ScreenEffects, SurfaceHolder.Callback,
        WindowManager.OnWindowModificationListener, Pointer.OnPointerMotionListener {

    private long nativeHandle = 0;
    private volatile boolean trackDirectFrames;
    private native boolean nativeTracksDirectFrames(long handle);
    private native boolean nativeDirectFrameIdle(long handle, long buffer);

    public boolean tracksDirectFrames() { return trackDirectFrames; }

    public boolean directFrameIdle(long buffer) {
        synchronized (lock) {
            return nativeHandle == 0 || nativeDirectFrameIdle(nativeHandle, buffer);
        }
    }
    private final Object lock = new Object();
    private final ExecutorService eventExecutor = Executors.newSingleThreadExecutor();

    private boolean fullscreen = false;
    private float magnifierZoom = 1.0f;
    private boolean screenOffsetYRelativeToCursor = false;
    public int surfaceWidth;
    public int surfaceHeight;
    private String[] unviewableWMClasses = null;
    private boolean cursorVisible = false;
    private String driverPath = null;
    private ExecutorService initExecutor = null;
    private volatile boolean initComplete = false;
    private volatile boolean inPipMode = false;
    private String driverLibraryName = null;
    private String nativeLibDir = null;
    private Drawable rootCursorDrawable;
    private Cursor lastCursor = null;
    private static volatile boolean gpuImageChecked = false;

    private int     pendingPresentMode    = 2;
    private int     pendingStretchMode    = 0;
    private int     pendingFilterMode     = 0;
    private int     pendingPostFXMode     = 0;
    private float   pendingSharpness      = 0.5f;
    private float   pendingBrightness = 0f, pendingContrast = 1f, pendingGamma = 1f;
    private boolean pendingFgArmed = false;
    private int     pendingFgMultiplier = 2, pendingFgPreset = 1;
    private float   pendingFgFlow = 0.6f;
    private int     pendingFgEngine = 0;
    private String  pendingLsfgCache = null;
    private boolean pendingSwapRB         = false;
    private boolean pendingSwapDirectFrames = false;

    private WinlatorHUD hudRef = null;
    private FrameRating classicHudRef = null;
    private int fpsWindowId = -1;
    private int fpsLimit = 0;

    private static volatile boolean nativeLibLoaded = false;

    public static synchronized void loadNativeLibrary() {
        if (!nativeLibLoaded) {
            System.loadLibrary("vulkan_renderer");
            nativeLibLoaded = true;
        }
    }

    public VulkanXServerView(Context context, XServer xServer) {
        super(context, xServer);
        setLayoutParams(new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT));
        getHolder().addCallback(this);
        // Coming back from picture-in-picture / Android's floating window the surface can end up
        // full size while the last size we got was the small window's (surfaceChanged came while
        // still flagged PiP, or the post-PiP refresh read the view before its relayout): the
        // picture then shows shifted with a black band. Every relayout re-checks the real size.
        addOnLayoutChangeListener((v, l, t, r, b2, ol, ot, or, ob) -> syncSurfaceSize());

        rootCursorDrawable = createRootCursorDrawable();
        xServer.setXServerView(this);
        xServer.windowManager.addOnWindowModificationListener(this);
        if (xServer.displayMode != null) xServer.displayMode.addListener(() -> post(() -> {
            synchronized (lock) {
                if (nativeHandle != 0 && pendingStretchMode != 0)
                    nativeSetStretchMode(nativeHandle, xServer.displayMode.isActive() ? 0 : pendingStretchMode);
                updateTransform();
            }
        }));
        xServer.pointer.addOnPointerMotionListener(this);
    }

    private Drawable createRootCursorDrawable() {
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inScaled = false;
            Bitmap bitmap = BitmapFactory.decodeResource(getContext().getResources(), R.drawable.cursor, options);
            return Drawable.fromBitmap(bitmap);
        } catch (Exception e) { return null; }
    }

    private native long nativeInit(Surface surface,
                                   int screenWidth, int screenHeight,
                                   String driverPath, String libraryName, String nativeLibDir);
    private native void nativeResize(long handle, int width, int height);
    private native void nativeDestroy(long handle);
    private native void nativeDetachSurface(long handle);
    private native boolean nativeReattachSurface(long handle, Surface surface);
    private native int[] nativeGetSwapchainSize(long handle);

    @FastNative private native void nativeUpdateWindowContent(long handle, long id,
        ByteBuffer pixels, short width, short height, short stride, int x, int y);
    @FastNative private native void nativeUpdateWindowContentAHB(long handle, long id,
        long ahbPtr, short width, short height, int x, int y, boolean directFrame);
    @FastNative private native void nativeSetTransformAndScissor(long handle,
        float ox, float oy, float sx, float sy,
        boolean hasScissor, int scX, int scY, int scW, int scH);
    @FastNative private native void nativeSetPointerPos(long handle, short x, short y);
    @FastNative private native void nativeSetCursorVisible(long handle, boolean visible);
    @FastNative private native void nativeUpdateCursorImage(long handle,
        ByteBuffer pixels, short width, short height, short stride, short hotX, short hotY);
    @FastNative private native void nativeRemoveWindow(long handle, long id);
    @FastNative private native void nativeSetVerboseLog(long handle, boolean v);
    @FastNative private native void nativeSetSharpness(long handle, float sharpness);
    private native void nativeSetColorAdjust(long handle, float brightness, float contrast, float gamma);
    private native void nativeSetFrameGen(long handle, boolean armed, int multiplier, int preset, float flowScale);
    private native void nativeSetFrameGenEngine(long handle, int kind, String lsfgCachePath);
    private native int nativeLsfgProblem(long handle);
    private native void nativeSetFrameGenRefresh(long handle, float hz);
    private native void nativeSetFrameGenTarget(long handle, int fps);
    private int pendingFgTarget = 0;

    /** Adaptive frame generation: aim for this output rate (LSFG / WFG); 0 = fixed multiplier. */
    public void setFrameGenTarget(int fps) {
        pendingFgTarget = fps;
        synchronized (lock) { if (nativeHandle != 0) nativeSetFrameGenTarget(nativeHandle, fps); }
    }
    private native String nativeLsfgReason(long handle);
    private native long[] nativeGetPresentStats(long handle);

    /** {real frames, generated frames} presented on screen so far (for the HUD). */
    public long[] getPresentStats() {
        synchronized (lock) { return nativeHandle != 0 ? nativeGetPresentStats(nativeHandle) : null; }
    }

    private native void nativeDumpRendererInfo(long handle);

    public static native long gpuCallStatus(boolean reset);
    private native void nativeSetFilterMode(long handle, int mode);
    private native void nativeSetStretchMode(long handle, int mode);
    private native void nativeSetPostFXMode(long handle, int mode);
    private native void nativeSetSwapRB(long handle, boolean enabled, boolean directFrames);
    private native void nativeSetPresentMode(long handle, int mode);
    private native int[] nativeGetSupportedPresentModes(long handle);

    private native void nativeInitRootWindow(long handle, long rootId, long contentId, int width, int height);
    private native void nativeCreateWindow(long handle, long id, long parentId, long contentId,
                                           int x, int y, int width, int height);
    private native void nativeDestroyWindow(long handle, long id);
    private native void nativeMapWindow(long handle, long id);
    private native void nativeUnmapWindow(long handle, long id);
    private native void nativeReparentWindow(long handle, long id, long newParentId);
    private native void nativeUpdateWindowGeometry(long handle, long id, long contentId,
                                                   int x, int y, int width, int height);
    private native void nativeSyncChildOrder(long handle, long parentId, long[] orderedChildIds, int count);
    private native void nativeSetWindowViewable(long handle, long id, boolean viewable);

    private static long did(Drawable d) {
        return (long) System.identityHashCode(d);
    }

    @Override
    public void surfaceCreated(@NonNull SurfaceHolder holder) {
        onSurfaceCreated(holder.getSurface());
    }

    @Override
    public void surfaceChanged(@NonNull SurfaceHolder holder, int format, int width, int height) {
        onSurfaceChanged(width, height);
    }

    @Override
    public void surfaceDestroyed(@NonNull SurfaceHolder holder) {
        onSurfaceDestroyed();
    }

    public void onSurfaceCreated(Surface surface) {
        if (!gpuImageChecked) { GPUImage.checkIsSupported(); gpuImageChecked = true; }
        if (initExecutor != null) {
            initExecutor.shutdownNow();
            try { initExecutor.awaitTermination(3, TimeUnit.SECONDS); }
            catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        }
        initExecutor = Executors.newSingleThreadExecutor();

        final boolean isColdInit = (nativeHandle == 0);

        initExecutor.execute(() -> {
            synchronized (lock) {
                if (nativeHandle != 0) {
                    boolean ok = nativeReattachSurface(nativeHandle, surface);
                    if (!ok) {
                        nativeDestroy(nativeHandle);
                        nativeHandle = 0;
                        trackDirectFrames = false;
                    } else {

                        nativeSetPresentMode(nativeHandle, pendingPresentMode);
                        nativeSetFilterMode(nativeHandle, pendingFilterMode);
                        nativeSetSwapRB(nativeHandle, pendingSwapRB, pendingSwapDirectFrames);
                        nativeSetStretchMode(nativeHandle, xServer.displayMode.isActive() ? 0 : pendingStretchMode);
                        nativeSetPostFXMode(nativeHandle, pendingPostFXMode);
                        nativeSetSharpness(nativeHandle, pendingSharpness);
                        nativeSetColorAdjust(nativeHandle, pendingBrightness, pendingContrast, pendingGamma);
                        nativeSetFrameGenEngine(nativeHandle, pendingFgEngine, pendingLsfgCache);
                        nativeSetFrameGenTarget(nativeHandle, pendingFgTarget);
                        nativeSetFrameGenRefresh(nativeHandle, pendingFgRefresh());
                        nativeSetFrameGen(nativeHandle, pendingFgArmed, pendingFgMultiplier, pendingFgPreset, pendingFgFlow);
                        updateTransform();
                        nativeSetCursorVisible(nativeHandle, cursorVisible);
                        initComplete = true;
                        return;
                    }
                }

                nativeHandle = nativeInit(
                    surface,
                    xServer.screenInfo.width, xServer.screenInfo.height,
                    driverPath, driverLibraryName, nativeLibDir);
                trackDirectFrames = nativeHandle != 0 && nativeTracksDirectFrames(nativeHandle);

                if (nativeHandle != 0) {
                    nativeSetPresentMode(nativeHandle, pendingPresentMode);
                    nativeSetFilterMode(nativeHandle, pendingFilterMode);
                    nativeSetSwapRB(nativeHandle, pendingSwapRB, pendingSwapDirectFrames);
                    nativeSetPostFXMode(nativeHandle, pendingPostFXMode);
                    nativeSetSharpness(nativeHandle, pendingSharpness);
                    nativeSetColorAdjust(nativeHandle, pendingBrightness, pendingContrast, pendingGamma);
                    nativeSetFrameGenRefresh(nativeHandle, pendingFgRefresh());
                    nativeSetFrameGenEngine(nativeHandle, pendingFgEngine, pendingLsfgCache);
                        nativeSetFrameGenTarget(nativeHandle, pendingFgTarget);
                    nativeSetFrameGen(nativeHandle, pendingFgArmed, pendingFgMultiplier, pendingFgPreset, pendingFgFlow);
                    updateTransform();
                    nativeSetCursorVisible(nativeHandle, cursorVisible);

                    if (isColdInit) {
                        Window root = xServer.windowManager.rootWindow;
                        nativeInitRootWindow(nativeHandle, root.id, did(root.getContent()),
                            xServer.screenInfo.width, xServer.screenInfo.height);
                    }
                }
            }
            synchronized (lock) {
                if (nativeHandle != 0) {
                    nativeSetVerboseLog(nativeHandle, true);
                    nativeDumpRendererInfo(nativeHandle);
                }
            }
            initComplete = true;
        });
    }

    public void onSurfaceChanged(int width, int height) {
        if (inPipMode) return;
        surfaceWidth = width; surfaceHeight = height;
        viewTransformation.update(width, height, xServer.screenInfo.width, xServer.screenInfo.height);
        synchronized (lock) {
            if (nativeHandle != 0) { nativeResize(nativeHandle, width, height); updateTransform(); }
        }
    }

    public void onSurfaceDestroyed() {
        initComplete = false;
        if (initExecutor != null) {
            initExecutor.shutdownNow();
            try { initExecutor.awaitTermination(3, TimeUnit.SECONDS); }
            catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
            initExecutor = null;
        }
        synchronized (lock) {
            if (nativeHandle != 0) nativeDetachSurface(nativeHandle);
        }
    }

    @Override
    public void onDestroy() {
        forceCleanup();
    }

    public void forceCleanup() {
        initComplete = false;
        if (initExecutor != null) {
            initExecutor.shutdownNow();
            try { initExecutor.awaitTermination(3, TimeUnit.SECONDS); }
            catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
            initExecutor = null;
        }
        synchronized (lock) {
            if (nativeHandle != 0) {
                nativeDestroy(nativeHandle);
                nativeHandle = 0;
                trackDirectFrames = false;
            }
        }
    }

    public void queueEvent(Runnable r) { eventExecutor.execute(r); }
    @Override
    public void onPause()  {}
    @Override
    public void onResume() {}

    private void updateTransform() {
        if (nativeHandle == 0 || surfaceWidth <= 0 || surfaceHeight <= 0) return;
        final float zoom = magnifierZoom;
        final float ptrX = xServer.pointer.getX();
        final float ptrY = xServer.pointer.getY();

        final float ox, oy, sx, sy;
        final boolean stretch = fullscreen && !xServer.displayMode.isActive();
        if (stretch) {
            viewTransformation.update(surfaceWidth, surfaceHeight,
                xServer.screenInfo.width, xServer.screenInfo.height);
            if (zoom != 1.0f) {
                ox = viewTransformation.sceneOffsetX + ptrX * viewTransformation.sceneScaleX * (1f - zoom);
                oy = viewTransformation.sceneOffsetY + ptrY * viewTransformation.sceneScaleY * (1f - zoom);
                sx = viewTransformation.sceneScaleX * zoom;
                sy = viewTransformation.sceneScaleY * zoom;
            } else {
                ox = 0f; oy = 0f; sx = 1f; sy = 1f;
            }
        } else {
            // Auto-fit: the game's display mode (Wine desktop area at 0,0) fills the view.
            final int sceneW = xServer.displayMode != null ? xServer.displayMode.getWidth() : xServer.screenInfo.width;
            final int sceneH = xServer.displayMode != null ? xServer.displayMode.getHeight() : xServer.screenInfo.height;
            viewTransformation.update(surfaceWidth, surfaceHeight, sceneW, sceneH);
            final float k = (float) xServer.screenInfo.width / surfaceWidth;
            final float kY = (float) xServer.screenInfo.height / surfaceHeight;
            final float baseSX = viewTransformation.aspect * k, baseSY = viewTransformation.aspect * kY;
            final float baseOX = viewTransformation.viewOffsetX * k, baseOY = viewTransformation.viewOffsetY * kY;
            float py = 0;
            if (screenOffsetYRelativeToCursor) {
                short halfH = (short)(sceneH / 2);
                py = Math.max(0, Math.min(ptrY - halfH / 2.0f, halfH));
            }
            ox = baseOX + ptrX * baseSX * (1f - zoom);
            oy = baseOY - py + ptrY * baseSY * (1f - zoom);
            sx = baseSX * zoom;
            sy = baseSY * zoom;
        }

        final boolean needScissor = !(stretch && zoom == 1.0f);
        nativeSetTransformAndScissor(nativeHandle, ox, oy, sx, sy,
            needScissor,
            viewTransformation.viewOffsetX, viewTransformation.viewOffsetY,
            viewTransformation.viewWidth,   viewTransformation.viewHeight);
    }

    private void sendCursorToNative(Cursor cursor) {
        if (nativeHandle == 0) return;
        Drawable cd; short hotX = 0, hotY = 0;
        boolean effVis = cursorVisible;
        if (cursor != null) {
            if (!cursor.isVisible()) effVis = false;
            cd = cursor.cursorImage; hotX = (short)cursor.hotSpotX; hotY = (short)cursor.hotSpotY;
        } else { cd = rootCursorDrawable; }
        nativeSetCursorVisible(nativeHandle, effVis);
        if (effVis && cd != null && cd.backingAHB != 0) {
            synchronized (cd.renderLock) {
                ByteBuffer pixels = cd.lockBuffer(cd.backingAHB);
                if (pixels != null) {
                    try {
                        nativeUpdateCursorImage(nativeHandle, pixels, cd.width, cd.height,
                            cd.getStride(), hotX, hotY);
                    } finally {
                        cd.unlockBuffer(cd.backingAHB);
                    }
                }
            }
        }
    }

    private void checkViewable(Window window) {
        if (unviewableWMClasses == null || window == xServer.windowManager.rootWindow) return;
        boolean viewable = true;
        String wc = window.getClassName();
        for (String cls : unviewableWMClasses) {
            if (wc.contains(cls)) {
                if (window.attributes.isEnabled()) window.disableAllDescendants();
                viewable = false;
                break;
            }
        }
        final long id = window.id;
        final boolean v = viewable;
        queueEvent(() -> {
            synchronized (lock) {
                if (nativeHandle != 0) nativeSetWindowViewable(nativeHandle, id, v);
            }
        });
    }

    @Override
    public void onCreateWindow(Window window, Window parent) {
        final long id = window.id;
        final long parentId = parent != null ? parent.id : 0;
        final long contentId = did(window.getContent());
        final int x = window.getX(), y = window.getY(), w = window.getWidth(), h = window.getHeight();
        queueEvent(() -> {
            synchronized (lock) {
                if (nativeHandle != 0) nativeCreateWindow(nativeHandle, id, parentId, contentId, x, y, w, h);
            }
        });
        checkViewable(window);
    }

    @Override
    public void onDestroyWindow(Window window) {
        final long id = window.id;
        queueEvent(() -> {
            synchronized (lock) {
                if (nativeHandle != 0) nativeDestroyWindow(nativeHandle, id);
            }
        });
    }

    @Override
    public void onMapWindow(Window window) {
        final long id = window.id;
        queueEvent(() -> {
            synchronized (lock) {
                if (nativeHandle != 0) nativeMapWindow(nativeHandle, id);
            }
        });
        checkViewable(window);
    }

    @Override
    public void onUnmapWindow(Window window) {
        final long id = window.id;
        queueEvent(() -> {
            synchronized (lock) {
                if (nativeHandle != 0) nativeUnmapWindow(nativeHandle, id);
            }
        });
    }

    @Override
    public void onReparentWindow(Window window, Window newParent) {
        final long id = window.id;
        final long newParentId = newParent != null ? newParent.id : 0;
        queueEvent(() -> {
            synchronized (lock) {
                if (nativeHandle != 0) nativeReparentWindow(nativeHandle, id, newParentId);
            }
        });
    }

    @Override
    public void onChangeWindowZOrder(Window window) {
        Window parent = window.getParent();
        if (parent == null) return;
        List<Window> children = parent.getChildren();
        final long parentId = parent.id;
        final long[] orderedIds = new long[children.size()];
        for (int i = 0; i < orderedIds.length; i++) orderedIds[i] = children.get(i).id;
        queueEvent(() -> {
            synchronized (lock) {
                if (nativeHandle != 0) nativeSyncChildOrder(nativeHandle, parentId, orderedIds, orderedIds.length);
            }
        });
    }

    @Override
    public void onUpdateWindowGeometry(Window window, boolean resized) {
        final long id = window.id;
        final long contentId = did(window.getContent());
        final int x = window.getX(), y = window.getY(), w = window.getWidth(), h = window.getHeight();
        queueEvent(() -> {
            synchronized (lock) {
                if (nativeHandle != 0) nativeUpdateWindowGeometry(nativeHandle, id, contentId, x, y, w, h);
            }
        });
    }

    @Override
    public void onModifyWindowProperty(Window window, Property property) {

        checkViewable(window);
    }

    @Override
    public void onUpdateWindowAttributes(Window window, Bitmask mask) {
        if (mask.isSet(WindowAttributes.FLAG_CURSOR)) {
            synchronized (lock) {
                Window pw = xServer.inputDeviceManager.getPointWindow();
                if (pw == window) { lastCursor = window.attributes.getCursor(); sendCursorToNative(lastCursor); }
            }
        }
    }

    @Override
    public void onUpdateWindowContentDirect(Window window, Drawable drawable) {
        onUpdateWindowContentDirect(window, drawable, (short) 0, (short) 0);
    }

    public void onUpdateWindowContentDirect(Window window, Drawable pixmap, short xOff, short yOff) {
        notifyDirectFrame(window);
        if (window.id == fpsWindowId) {
            if (hudRef != null) hudRef.onFrame();
            if (classicHudRef != null) classicHudRef.update();
        }
        synchronized (lock) {
            if (nativeHandle == 0 || pixmap == null) return;
            final int rx = window.getRootX() + xOff, ry = window.getRootY() + yOff;
            synchronized (pixmap.renderLock) {
                if (pixmap.backingAHB != 0) {
                    nativeUpdateWindowContentAHB(nativeHandle, did(window.getContent()),
                        pixmap.backingAHB, pixmap.width, pixmap.height, rx, ry, true);
                }
            }
        }
    }

    public void nativeAddDirectContent(int windowId, Drawable drawable, GPUImage gpuImage) {

    }

    public void nativeRemoveDirectContent(int windowId, int pixmapId) {
        Pixmap pixmap = xServer.pixmapManager.getPixmap(pixmapId);
        if (pixmap == null || pixmap.drawable == null) return;
        final long contentId = did(pixmap.drawable);
        queueEvent(() -> {
            synchronized (lock) {
                if (nativeHandle != 0) nativeRemoveWindow(nativeHandle, contentId);
            }
        });
    }

    @Override
    public void onUpdateWindowContent(Window window) {
        synchronized (lock) {
            if (nativeHandle == 0) return;
            Drawable drawable = window.getContent();
            if (drawable == null || !window.attributes.isMapped()) return;

            final int rx = window.getRootX(), ry = window.getRootY();
            synchronized (drawable.renderLock) {
                if (drawable.backingAHB != 0) {
                    nativeUpdateWindowContentAHB(nativeHandle, did(drawable),
                        drawable.backingAHB, drawable.width, drawable.height, rx, ry, false);
                }
            }
        }
    }

    @Override
    public void onPointerMove(short x, short y) {
        synchronized (lock) {
            if (nativeHandle == 0) return;
            nativeSetPointerPos(nativeHandle, x, y);
            Window pw = xServer.inputDeviceManager.getPointWindow();
            Cursor cursor = pw != null ? pw.attributes.getCursor() : null;
            if (cursor != lastCursor) { lastCursor = cursor; sendCursorToNative(cursor); }
            if (screenOffsetYRelativeToCursor || magnifierZoom != 1.0f) updateTransform();
        }
    }

    @Override
    public void setCursorVisible(boolean visible) {
        cursorVisible = visible;
        synchronized (lock) {
            if (nativeHandle != 0) { nativeSetCursorVisible(nativeHandle, visible); if (visible) sendCursorToNative(lastCursor); }
        }
    }

    public boolean isCursorVisible() { return cursorVisible; }

    public void setDriverInfo(String driverPath, String libraryName, String nativeLibDir) {
        this.driverPath = driverPath;
        this.driverLibraryName = libraryName;
        this.nativeLibDir = nativeLibDir;
    }

    public void setVerboseLog(boolean v) {
        synchronized (lock) { if (nativeHandle != 0) nativeSetVerboseLog(nativeHandle, v); }
    }

    public void dumpRendererInfo() {
        synchronized (lock) { if (nativeHandle != 0) nativeDumpRendererInfo(nativeHandle); }
    }

    public void setStretchMode(int mode) {
        pendingStretchMode = mode;
        synchronized (lock) { if (nativeHandle != 0) nativeSetStretchMode(nativeHandle, xServer.displayMode.isActive() ? 0 : mode); }
    }

    public void setPostFXMode(int mode) {
        pendingPostFXMode = mode;
        synchronized (lock) { if (nativeHandle != 0) nativeSetPostFXMode(nativeHandle, mode); }
    }

    public void setSharpness(float s) {
        pendingSharpness = s;
        synchronized (lock) { if (nativeHandle != 0) nativeSetSharpness(nativeHandle, s); }
    }

    /** Picture brightness (-1…1, 0 = unchanged), contrast (1 = unchanged) and gamma (1 = unchanged). */
    public void setColorAdjust(float brightness, float contrast, float gamma) {
        pendingBrightness = brightness; pendingContrast = contrast; pendingGamma = gamma;
        synchronized (lock) { if (nativeHandle != 0) nativeSetColorAdjust(nativeHandle, brightness, contrast, gamma); }
    }

    /** Frame generation (win-fg) in this renderer: on/off, 2-4x, preset 0-2, flow scale 0.25-1. */
    public void setFrameGen(boolean armed, int multiplier, int preset, float flowScale) {
        pendingFgArmed = armed; pendingFgMultiplier = multiplier; pendingFgPreset = preset; pendingFgFlow = flowScale;
        float hz = 60f;
        try { if (getDisplay() != null) hz = getDisplay().getRefreshRate(); } catch (Throwable ignored) {}
        synchronized (lock) {
            if (nativeHandle != 0) {
                nativeSetFrameGenRefresh(nativeHandle, hz);
                nativeSetFrameGen(nativeHandle, armed, multiplier, preset, flowScale);
            }
        }
    }

    private float pendingFgRefresh() {
        try { if (getDisplay() != null) return getDisplay().getRefreshRate(); } catch (Throwable ignored) {}
        return 60f;
    }

    /** Frame generation engine: 0 = win-fg, 1 = LSFG (the shader cache built from the user's Lossless.dll). */
    public void setFrameGenEngine(int kind, String lsfgCachePath) {
        pendingFgEngine = kind; pendingLsfgCache = lsfgCachePath;
        synchronized (lock) { if (nativeHandle != 0) nativeSetFrameGenEngine(nativeHandle, kind, lsfgCachePath); }
    }

    /** Why LSFG can't run here, or null when it can (or hasn't been tried yet). */
    public String lsfgProblem() {
        synchronized (lock) {
            if (nativeHandle == 0) return null;
            int p = nativeLsfgProblem(nativeHandle);
            if (p == 0) return null;
            return p == 1 ? "this GPU / driver lacks a feature LSFG needs (" + nativeLsfgReason(nativeHandle) + ")"
                    : "the LSFG shaders could not be loaded";
        }
    }

    public void setFilterMode(int mode) {
        pendingFilterMode = mode;
        synchronized (lock) { if (nativeHandle != 0) nativeSetFilterMode(nativeHandle, mode); }
    }

    public void setSwapRB(boolean enabled, boolean directFrames) {
        synchronized (lock) {
            pendingSwapRB = enabled;
            pendingSwapDirectFrames = directFrames;
            if (nativeHandle != 0) nativeSetSwapRB(nativeHandle, enabled, directFrames);
        }
    }

    public void setVkPresentMode(int mode) {
        pendingPresentMode = mode;
        synchronized (lock) { if (nativeHandle != 0) nativeSetPresentMode(nativeHandle, mode); }
    }

    public int[] getSupportedPresentModes() {
        synchronized (lock) {
            if (nativeHandle != 0) return nativeGetSupportedPresentModes(nativeHandle);
        }
        return new int[0];
    }

    @Override
    public boolean isFullscreen() { return fullscreen; }
    @Override
    public void toggleFullscreen() {
        fullscreen = !fullscreen;
        synchronized (lock) { updateTransform(); }
    }
    @Override
    public void setScreenOffsetYRelativeToCursor(boolean b) {
        screenOffsetYRelativeToCursor = b;
        synchronized (lock) { updateTransform(); }
    }
    public boolean isScreenOffsetYRelativeToCursor() { return screenOffsetYRelativeToCursor; }
    @Override
    public void setMagnifierZoom(float zoom) {
        magnifierZoom = zoom;
        synchronized (lock) { updateTransform(); }
    }
    @Override
    public float getMagnifierZoom() { return magnifierZoom; }
    @Override
    public void setUnviewableWMClasses(String... classes) { this.unviewableWMClasses = classes; }

    public void setFpsWindowId(int id) { fpsWindowId = id; }
    public void setFrameRating(Object fr) {
        if (fr instanceof WinlatorHUD) hudRef = (WinlatorHUD) fr;
        else if (fr instanceof FrameRating) classicHudRef = (FrameRating) fr;
    }
    public int getFpsLimit() { return fpsLimit; }
    public void setFpsLimit(int limit) { this.fpsLimit = limit; }
    public void setPipMode(boolean pip) {
        inPipMode = pip;
        if (!pip) {
            // Once more after the window settles (the resize can land after the PiP callback).
            postDelayed(this::syncSurfaceSize, 300);
            postDelayed(this::syncSurfaceSize, 1000);
        }
    }

    /** Applies the surface's real size if it differs from the one the transform was made for. */
    private void syncSurfaceSize() {
        if (inPipMode) return;
        android.graphics.Rect f = getHolder().getSurfaceFrame();
        int w = f.width() > 0 ? f.width() : getWidth();
        int h = f.height() > 0 ? f.height() : getHeight();
        if (w > 0 && h > 0 && (w != surfaceWidth || h != surfaceHeight)) onSurfaceChanged(w, h);
    }
    public int getSurfaceWidth() { return surfaceWidth; }
    public int getSurfaceHeight() { return surfaceHeight; }
    public void requestRender() {}
}
