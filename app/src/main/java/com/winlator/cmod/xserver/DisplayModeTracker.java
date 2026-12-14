package com.winlator.cmod.xserver;

import android.util.Log;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.WeakHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Auto-fit for in-game resolution changes (YurNLator).
 *
 * Wine runs in a virtual desktop the size of the container screen. When a game switches to a
 * smaller display mode (960x544, 1024x768, 1280x720 on a 1920x1080 container…), Wine shrinks the
 * desktop window to that size in the top-left corner, and the game used to sit in a corner of a
 * black screen. This tracks the desktop window's size; the renderer and the touch mapping then
 * scale that area to fill the view, keeping its aspect ratio.
 */
public final class DisplayModeTracker implements WindowManager.OnWindowModificationListener {
    private static final String TAG = "DisplayModeTracker";

    public interface Listener { void onDisplayModeChanged(); }

    private final ScreenInfo screen;
    private final WindowManager windowManager;
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private volatile short width, height;   // 0 = the whole screen
    private volatile boolean enabled = true;
    private static final int STATE = Atom.getId("_NET_WM_STATE");
    private static final int FULLSCREEN = Atom.getId("_NET_WM_STATE_FULLSCREEN");
    private static final int TYPE = Atom.getId("_NET_WM_WINDOW_TYPE");
    private static final int NORMAL = Atom.getId("_NET_WM_WINDOW_TYPE_NORMAL");

    public DisplayModeTracker(ScreenInfo screen, WindowManager windowManager) {
        this.screen = screen;
        this.windowManager = windowManager;
        windowManager.addOnWindowModificationListener(this);
    }

    /** The area the game sees as its screen: (0,0)-(width,height). */
    public short getWidth() { return enabled && width > 0 ? width : screen.width; }
    public short getHeight() { return enabled && height > 0 ? height : screen.height; }
    public boolean isActive() { return enabled && width > 0 && (width != screen.width || height != screen.height); }

    public void setEnabled(boolean on) {
        if (enabled == on) return;
        enabled = on;
        notifyListeners();
    }

    public void addListener(Listener l) { listeners.add(l); }
    public void removeListener(Listener l) { listeners.remove(l); }

    private void notifyListeners() { for (Listener l : listeners) l.onDisplayModeChanged(); }

    private boolean isWineDesktop(Window w) {
        if (w == null || w.getParent() != windowManager.rootWindow) return false;
        String cls = w.getClassName().toLowerCase();
        String name = w.getName().toLowerCase();
        return name.contains("wine desktop") || cls.contains("explorer");
    }

    private static boolean containsAtom(Property property, int atom) {
        if (property == null || property.format != Property.Format.INT_ARRAY) return false;
        for (int i = 0; i < property.data.limit() / 4; i++) {
            if (property.getInt(i) == atom) return true;
        }
        return false;
    }

    // Mapped X11 clients can request fullscreen by ClientMessage instead of replacing
    // the property. Remember that request until the client publishes its own state.
    private final WeakHashMap<Window, Boolean> requestedFullscreen = new WeakHashMap<>();

    private boolean fullscreen(Window w) {
        Boolean request = requestedFullscreen.get(w);
        return request != null ? request : containsAtom(w.getProperty(STATE), FULLSCREEN);
    }

    public void onRootEvent(byte[] event) {
        if (event[0] != 33 || event[1] != 32) return; // ClientMessage, 32-bit words
        ByteBuffer data = ByteBuffer.wrap(event).order(ByteOrder.LITTLE_ENDIAN);
        if (data.getInt(8) != STATE || (data.getInt(16) != FULLSCREEN && data.getInt(20) != FULLSCREEN)) return;
        Window w = windowManager.getWindow(data.getInt(4));
        int action = data.getInt(12);
        if (w == null || action < 0 || action > 2) return;
        requestedFullscreen.put(w, action == 2 ? !fullscreen(w) : action == 1);
        refresh();
    }

    private boolean atOrigin(Window w) {
        return w.attributes.isMapped() && w.isInputOutput() && w.getX() == 0 && w.getY() == 0
                && w.getWidth() >= 320 && w.getHeight() >= 200
                && w.getWidth() <= screen.width && w.getHeight() <= screen.height;
    }

    // Some games shrink only their own fullscreen window inside a full-size Wine desktop.
    // Scan front to back so a newer full-size window also cancels a previous small mode.
    private Window findMode(Window parent) {
        java.util.List<Window> children = parent.getChildren();
        for (int i = children.size() - 1; i >= 0; i--) {
            Window w = children.get(i);
            if (!atOrigin(w)) continue;
            if (isWineDesktop(w)) {
                Window game = findMode(w);
                return game != null ? game : w;
            }
            Property type = w.getProperty(TYPE);
            if (type != null && !containsAtom(type, NORMAL)) continue;
            if (fullscreen(w)) return w;
        }
        return null;
    }

    private void refresh() {
        Window w = findMode(windowManager.rootWindow);
        boolean smaller = w != null && (w.getWidth() < screen.width || w.getHeight() < screen.height);
        short nw = smaller ? w.getWidth() : 0;
        short nh = smaller ? w.getHeight() : 0;
        if (nw != width || nh != height) {
            width = nw;
            height = nh;
            Log.i(TAG, nw > 0 ? "game display mode " + nw + "x" + nh + " on a " + screen + " screen: scaled to fit"
                    : "game display mode = screen size");
            notifyListeners();
        }
    }

    @Override public void onMapWindow(Window window) { refresh(); }
    @Override public void onUnmapWindow(Window window) { refresh(); }
    @Override public void onChangeWindowZOrder(Window window) { refresh(); }
    @Override public void onReparentWindow(Window window, Window parent) { refresh(); }
    @Override public void onUpdateWindowGeometry(Window window, boolean resized) {
        if (window.attributes.isMapped()) refresh();
    }
    @Override public void onModifyWindowProperty(Window window, Property property) {
        if (property.name == STATE) requestedFullscreen.remove(window);
        if (window.attributes.isMapped() && (property.name == STATE || property.name == TYPE
                || property.name == Atom.getId("WM_CLASS") || property.name == Atom.getId("WM_NAME"))) refresh();
    }

    public void onPropertyDeleted(Window window, int atom) {
        if (atom == STATE) requestedFullscreen.remove(window);
        if (atom == STATE || atom == TYPE) refresh();
    }
}
