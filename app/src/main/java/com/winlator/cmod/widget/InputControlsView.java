package com.winlator.cmod.widget;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;
import android.graphics.PointF;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.os.Handler;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.PointerIcon;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.preference.PreferenceManager;

import com.winlator.cmod.R;
import com.winlator.cmod.inputcontrols.Binding;
import com.winlator.cmod.inputcontrols.ControlElement;
import com.winlator.cmod.inputcontrols.ControlsProfile;
import com.winlator.cmod.inputcontrols.ExternalController;
import com.winlator.cmod.inputcontrols.ExternalControllerBinding;
import com.winlator.cmod.inputcontrols.GamepadState;
import com.winlator.cmod.math.Mathf;
import com.winlator.cmod.winhandler.MouseEventFlags;
import com.winlator.cmod.winhandler.WinHandler;
import com.winlator.cmod.xserver.Pointer;
import com.winlator.cmod.xserver.XServer;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Timer;
import java.util.TimerTask;

public class InputControlsView extends View {
    public static final float DEFAULT_OVERLAY_OPACITY = 0.85f;
    private static final byte MOUSE_WHEEL_DELTA = 120;
    private static final boolean AUTO_HIDE_CONTROLS = true;
    private boolean editMode = false;
    private int editorAccent;
    private float[] gridPoints;
    private int gridWidth, gridHeight;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Path path = new Path();
    private final ColorFilter colorFilter = new PorterDuffColorFilter(0xff2184ff, PorterDuff.Mode.SRC_IN);
    private final Point cursor = new Point();
    private boolean readyToDraw = false;
    private boolean moveCursor = false;
    private int snappingSize;
    private float offsetX;
    private float offsetY;
    private ControlElement selectedElement;
    private ControlsProfile profile;
    private com.winlator.cmod.inputcontrols.InputControlsManager layoutManager;
    private ControlsProfile previousLayout, heldLayout, cycleStart;
    private ControlElement cycleButton;
    private int layoutPointer = -1;
    private float baseCursorSpeed;
    private Runnable onLayoutChanged;
    private android.widget.Toast layoutToast;

    public void configureLayouts(com.winlator.cmod.inputcontrols.InputControlsManager manager, float speed, Runnable changed) {
        layoutManager = manager;
        baseCursorSpeed = speed;
        onLayoutChanged = changed;
    }

    private void releaseElements() {
        if (profile != null && !editMode)
            for (ControlElement element : profile.getElements()) element.releaseForLayoutChange();
    }

    private void displayLayout(ControlsProfile next) {
        releaseElements();
        profile = next;
        if (!next.isElementsLoaded()) next.loadElements(this);
        touchpadView.setSensitivity(next.getCursorSpeed() * baseCursorSpeed);
        invalidate();
        onLayoutChanged.run();
        if (layoutToast != null) layoutToast.cancel();
        layoutToast = android.widget.Toast.makeText(getContext(), next.getName(), android.widget.Toast.LENGTH_SHORT);
        layoutToast.show();
    }

    private void pressLayout(ControlElement button, int pointer) {
        if (layoutPointer >= 0 || layoutManager == null) return;
        layoutPointer = pointer;
        ControlsProfile next = null;
        if (button.layoutMode == ControlElement.BACK) next = previousLayout;
        else if (button.layoutMode == ControlElement.CYCLE) {
            if (cycleButton != button) cycleStart = profile;
            int start = 0;
            for (int i = 0; i < button.layoutIds.length; i++)
                if (button.layoutIds[i] == profile.id) start = i + 1;
            for (int i = start; i < button.layoutIds.length && next == null; i++)
                next = layoutManager.getProfile(button.layoutIds[i]);
            if (next == null) next = cycleStart;
        } else if (button.layoutIds.length > 0) next = layoutManager.getProfile(button.layoutIds[0]);
        if (next == null || next.id == profile.id) {
            android.widget.Toast.makeText(getContext(), button.layoutMode == ControlElement.BACK
                    ? com.winlator.cmod.R.string.layout_none : com.winlator.cmod.R.string.layout_missing,
                    android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        if (button.layoutMode == ControlElement.HOLD) heldLayout = profile;
        else {
            previousLayout = profile;
            cycleButton = button.layoutMode == ControlElement.CYCLE && next != cycleStart ? button : null;
        }
        displayLayout(next);
    }

    private void releaseLayout() {
        layoutPointer = -1;
        if (heldLayout != null) {
            ControlsProfile restore = heldLayout;
            heldLayout = null;
            displayLayout(restore);
        }
    }

    public void cancelLayoutTouches() {
        releaseLayout();
        releaseElements();
        swipeFingers.clear();
    }
    private float overlayOpacity = DEFAULT_OVERLAY_OPACITY;
    private TouchpadView touchpadView;
    private XServer xServer;
    private final android.util.SparseArray<Bitmap> icons = new android.util.SparseArray<>();
    private Timer mouseMoveTimer;
    private final PointF mouseMoveOffset = new PointF();
    private boolean showTouchscreenControls = true;
    private int activeTouchPointerCount = 0;

    private Handler timeoutHandler; // Reference to the activity's timeout handler
    private Runnable hideControlsRunnable; // Runnable to hide the controls

    private SharedPreferences preferences;

    private ControlElement stickElement;

    private boolean focusOnStick = false; // A flag to determine if we are focusing on the stick

    public boolean isFocusedOnStick() {
        return focusOnStick;
    }

    public void setFocusOnStick(boolean focus) {
        this.focusOnStick = focus;
        invalidate(); // Redraw the view with the new focus setting
    }



    @SuppressLint("ResourceType")
    public InputControlsView(Context context) {
        super(context);
        setClickable(true);
        setFocusable(true);
        setFocusableInTouchMode(true);
        requestFocus(); // Add this line to request focus
        setBackgroundColor(0x00000000);
        setPointerIcon(PointerIcon.load(getResources(), R.drawable.hidden_pointer_arrow));
        setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        preferences = PreferenceManager.getDefaultSharedPreferences(this.getContext());
    }

    @SuppressLint("ResourceType")
    public InputControlsView(Context context, Handler timeoutHandler, Runnable hideControlsRunnable) {
        super(context);
        this.timeoutHandler = timeoutHandler; // Store the reference to timeout handler
        this.hideControlsRunnable = hideControlsRunnable; // Store the reference to the hide controls runnable
        setClickable(true);
        setFocusable(true);
        setFocusableInTouchMode(true);
        requestFocus(); // Add this line to request focus
        setBackgroundColor(0x00000000);
        setPointerIcon(PointerIcon.load(getResources(), R.drawable.hidden_pointer_arrow));
        setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        preferences = PreferenceManager.getDefaultSharedPreferences(this.getContext());
    }

    public InputControlsView(Context context, boolean focusOnStick) {
        super(context);
        setClickable(true);
        setFocusable(true);
        setFocusableInTouchMode(true);
        requestFocus(); // Add this line to request focus
        setBackgroundColor(0x00000000);
        setPointerIcon(PointerIcon.load(getResources(), R.drawable.hidden_pointer_arrow));

        // If focusOnStick is true, adjust the layout params to match the stick element size
        if (focusOnStick) {
            setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        preferences = PreferenceManager.getDefaultSharedPreferences(this.getContext());
    }


    public void setEditMode(boolean editMode) {
        this.editMode = editMode;
        if (editMode) editorAccent = com.winlator.cmod.ui.theme.WinlatorLegacyTheme.primary(getContext());
    }

    public boolean isEditMode() {
        return editMode;
    }

    public void setOverlayOpacity(float overlayOpacity) {
        this.overlayOpacity = overlayOpacity;
    }

    public float getOverlayOpacity() {
        return overlayOpacity * (profile != null ? profile.getLayoutOpacity() : 1f);
    }

    public void invalidateElement(Rect rect) {
        if (rect == null) {
            invalidate();
            return;
        }
        invalidate(rect.left, rect.top, rect.right, rect.bottom);
    }

    public int getSnappingSize() {
        return snappingSize;
    }

    @Override
    protected synchronized void onDraw(Canvas canvas) {
        int width, height;

        if (stickElement != null && isFocusedOnStick()) {
            // If focusing on the stick, set width and height to the stick's bounding box size
            Rect boundingBox = stickElement.getBoundingBox();
            width = boundingBox.width();
            height = boundingBox.height();
        } else {
            // Default behavior for full screen
            width = getWidth();
            height = getHeight();
        }

        if (width == 0 || height == 0) {
            readyToDraw = false;
            return;
        }

        snappingSize = Math.max(1, width / 100);
        readyToDraw = true;

        if (editMode) {
            drawGrid(canvas);
            drawCursor(canvas);
        }

        if (stickElement != null) {
            // Draw only the stick element if focus mode is active
            stickElement.draw(canvas);
        }

        if (profile != null && showTouchscreenControls && !isFocusedOnStick()) {
            if (!profile.isElementsLoaded()) {
                // Binding detection requires the measured layout. Advertise the pad
                // immediately afterwards, even if the player has not touched it yet.
                profile.loadElements(this);
                if (!editMode && profile.isElementsLoaded() && onLayoutChanged != null) {
                    post(onLayoutChanged);
                }
            }
            for (ControlElement element : profile.getElements()) {
                element.draw(canvas);
            }
            if (cycleButton != null && heldLayout == null) cycleButton.draw(canvas);
        }

        super.onDraw(canvas);
    }


    public void resetStickPosition() {
        if (stickElement != null) {
            Rect boundingBox = stickElement.getBoundingBox();
            float centerX = boundingBox.centerX();
            float centerY = boundingBox.centerY();

            stickElement.setCurrentPosition(centerX, centerY); // Reset to the center of the bounding box
            invalidate(); // Redraw the stick in the centered position
        }
    }



    public void initializeStickElement(float x, float y, float scale) {
        stickElement = new ControlElement(this);
        stickElement.setType(ControlElement.Type.STICK); // Set type to STICK
        stickElement.setX((int) x);
        stickElement.setY((int) y);
        stickElement.setScale(scale);
        invalidate(); // Force the view to redraw with the stick
    }


    public void updateStickPosition(float x, float y) {
        if (stickElement != null) {
            stickElement.getCurrentPosition().x = x;  // Update the thumbstick's position
            stickElement.getCurrentPosition().y = y;  // Update the thumbstick's position
            invalidate(); // Redraw the view
        }
    }


    public ControlElement getStickElement() {
        return stickElement;
    }

    private void drawGrid(Canvas canvas) {
        int width = getMaxWidth();
        int height = getMaxHeight();
        canvas.drawColor(0xff10141b);
        if (gridPoints == null || width != gridWidth || height != gridHeight) {
            gridWidth = width;
            gridHeight = height;
            gridPoints = new float[2 * (width / snappingSize + 1) * (height / snappingSize + 1)];
            int offset = 0;
            for (int y = 0; y <= height; y += snappingSize) {
                for (int x = 0; x <= width; x += snappingSize) {
                    gridPoints[offset++] = x;
                    gridPoints[offset++] = y;
                }
            }
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xff46505e);
        paint.setStrokeWidth(Math.max(1.5f, snappingSize * 0.12f));
        canvas.drawPoints(gridPoints, paint);
        float cx = Mathf.roundTo(width * 0.5f, snappingSize);
        float cy = Mathf.roundTo(height * 0.5f, snappingSize);
        paint.setColor(0x66869bb4);
        paint.setStrokeWidth(Math.max(1f, snappingSize * 0.06f));
        canvas.drawLine(cx, 0, cx, height, paint);
        canvas.drawLine(0, cy, width, cy, paint);
    }

    private void drawCursor(Canvas canvas) {
        paint.setColor(editorAccent);
        paint.setAlpha(150);
        canvas.drawLine(0, cursor.y, getMaxWidth(), cursor.y, paint);
        canvas.drawLine(cursor.x, 0, cursor.x, getMaxHeight(), paint);
        paint.setAlpha(255);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2f, snappingSize * 0.12f));
        canvas.drawCircle(cursor.x, cursor.y, snappingSize * 0.55f, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    public synchronized boolean addElement() {
        if (editMode && profile != null) {
            ControlElement element = new ControlElement(this);
            element.setX(cursor.x);
            element.setY(cursor.y);
            profile.addElement(element);
            profile.save();
            selectElement(element);
            return true;
        }
        else return false;
    }

    public synchronized boolean removeElement() {
        if (editMode && selectedElement != null && profile != null) {
            profile.removeElement(selectedElement);
            selectedElement = null;
            profile.save();
            invalidate();
            return true;
        }
        else return false;
    }

    public ControlElement getSelectedElement() {
        return selectedElement;
    }

    private synchronized void deselectAllElements() {
        selectedElement = null;
        if (profile != null) {
            for (ControlElement element : profile.getElements()) element.setSelected(false);
        }
    }

    private void selectElement(ControlElement element) {
        deselectAllElements();
        if (element != null) {
            selectedElement = element;
            selectedElement.setSelected(true);
        }
        invalidate();
    }

    public synchronized ControlsProfile getProfile() {
        return profile;
    }

    public synchronized void setProfile(ControlsProfile profile) {
        releaseElements();
        previousLayout = heldLayout = cycleStart = null;
        cycleButton = null;
        layoutPointer = -1;
        swipeFingers.clear();
        if (profile != null) {
            this.profile = profile;
            deselectAllElements();
        }
        else this.profile = null;
    }

    private Runnable layoutVisibilityListener;

    public void setLayoutVisibilityListener(Runnable listener) { layoutVisibilityListener = listener; }

    @Override protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (layoutVisibilityListener != null) layoutVisibilityListener.run();
    }

    public boolean isShowTouchscreenControls() {
        return showTouchscreenControls;
    }

    public void setShowTouchscreenControls(boolean showTouchscreenControls) {
        this.showTouchscreenControls = showTouchscreenControls;
        if (layoutVisibilityListener != null) layoutVisibilityListener.run();
    }

    public int getPrimaryColor() {
        // Kept for compatibility with ControlElement; visual style now derives from secondary blue.
        return Color.argb((int)(overlayOpacity * 255), 255, 255, 255);
    }

    public int getSecondaryColor() {
        // Winlator-like electric blue used by the app UI. Alpha is handled per primitive.
        return Color.argb(255, 33, 132, 255);
    }

    private synchronized ControlElement intersectElement(float x, float y) {
        if (profile != null) {
            for (ControlElement element : profile.getElements()) {
                if (element.containsPoint(x, y)) return element;
            }
        }
        return null;
    }

    public Paint getPaint() {
        return paint;
    }

    public Path getPath() {
        return path;
    }

    public ColorFilter getColorFilter() {
        return colorFilter;
    }

    public TouchpadView getTouchpadView() {
        return touchpadView;
    }

    public void setTouchpadView(TouchpadView touchpadView) {
        this.touchpadView = touchpadView;
    }

    public XServer getXServer() {
        return xServer;
    }

    public void setXServer(XServer xServer) {
        this.xServer = xServer;
        createMouseMoveTimer();
    }

    public int getMaxWidth() {
        return (int)Mathf.roundTo(getWidth(), snappingSize);
    }

    @Override
    protected void onDetachedFromWindow() {
        if (mouseMoveTimer != null)
            mouseMoveTimer.cancel();
        mouseMoveTimer = null;
        super.onDetachedFromWindow();
    }

    public int getMaxHeight() {
        return (int)Mathf.roundTo(getHeight(), snappingSize);
    }

    /** Stick → mouse speed of the controller that moves the mouse now (1 for touch controls). */
    private volatile float mouseMoveScale = 1f;
    private float mouseRemX, mouseRemY;

    private void createMouseMoveTimer() {
        WinHandler winHandler = xServer.getWinHandler();
        if (mouseMoveTimer == null && xServer != null) {
            mouseMoveTimer = new Timer();
            mouseMoveTimer.schedule(new TimerTask() {
                @Override
                public void run() {
                    if (mouseMoveOffset.x == 0 && mouseMoveOffset.y == 0) { mouseRemX = mouseRemY = 0; return; }
                    ControlsProfile p = profile;
                    float speed = (p != null ? p.getCursorSpeed() : 1f) * mouseMoveScale * 10f;
                    // Keep the fractions: a light push on the stick still moves, slowly, instead of 0 px.
                    float fx = mouseMoveOffset.x * speed + mouseRemX;
                    float fy = mouseMoveOffset.y * speed + mouseRemY;
                    int dx = (int) fx, dy = (int) fy;
                    mouseRemX = fx - dx;
                    mouseRemY = fy - dy;
                    if (dx == 0 && dy == 0) return;
                    if (xServer.isRelativeMouseMovement()) winHandler.mouseEvent(MouseEventFlags.MOVE, dx, dy, 0);
                    else xServer.injectPointerMoveDelta(dx, dy);
                }
            }, 0, 1000 / 60); // 60 FPS
        }
    }

    private void processJoystickInput(ExternalController controller) {
        final int[] axes = {
                MotionEvent.AXIS_X, MotionEvent.AXIS_Y,
                MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ,
                MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_HAT_Y
        };
        final float[] values = {
                controller.state.thumbLX, controller.state.thumbLY,
                controller.state.thumbRX, controller.state.thumbRY,
                controller.state.getDPadX(), controller.state.getDPadY()
        };

        for (int i = 0; i < axes.length; i++) {
            float dz = controller.getDeadZone();
            float value = values[i];
            // Past the dead zone the value starts again from 0, so slow movement is possible.
            if (i < 4 && Math.abs(value) > dz) value = Math.signum(value) * Math.min(1f, (Math.abs(value) - dz) / (1f - dz));
            if (Math.abs(values[i]) > (i < 4 ? dz : ControlElement.STICK_DEAD_ZONE)) {
                byte sign = Mathf.sign(value);
                ExternalControllerBinding opposite = controller.getControllerBinding(ExternalControllerBinding.getKeyCodeForAxis(axes[i], (byte) -sign));
                if (opposite != null && controller.pressedBindings.contains(opposite)) handleControllerBinding(controller, opposite, false, 0, false);
                int keyCode = ExternalControllerBinding.getKeyCodeForAxis(axes[i], sign);
                ExternalControllerBinding controllerBinding = controller.getControllerBinding(keyCode);
                if (controllerBinding != null) {
                    handleControllerBinding(controller, controllerBinding, true, value, false);
                }
            } else {
                // Handle releasing the bindings when the axis returns to deadzone
                for (byte sign = -1; sign <= 1; sign += 2) {
                    int keyCode = ExternalControllerBinding.getKeyCodeForAxis(axes[i], sign);
                    ExternalControllerBinding controllerBinding = controller.getControllerBinding(keyCode);
                    if (controllerBinding != null) {
                        handleControllerBinding(controller, controllerBinding, false, value, false);
                    }
                }
            }
        }

        // Handle Analog Triggers (L2/R2)
        // We use the binding for the digital button (e.g. KEYCODE_BUTTON_L2) to determing where to map the analog value
        processTriggerInput(controller, controller.state.triggerL, KeyEvent.KEYCODE_BUTTON_L2, false);
        processTriggerInput(controller, controller.state.triggerR, KeyEvent.KEYCODE_BUTTON_R2, false);

        // Send the updated state once after processing all axes
        WinHandler winHandler = xServer != null ? xServer.getWinHandler() : null;
        if (winHandler != null) {
            winHandler.sendGamepadState(controller);
        }
    }

    private void processTriggerInput(ExternalController controller, float value, int keyCode, boolean sendUpdate) {
        ExternalControllerBinding binding = controller.getControllerBinding(keyCode);
        if (binding != null) {
            boolean isPressed = value > ControlElement.STICK_DEAD_ZONE; // Use deadzone or simple > 0
            if (isPressed) {
                handleControllerBinding(controller, binding, true, value, sendUpdate);
            } else {
                handleControllerBinding(controller, binding, false, 0, sendUpdate);
            }
        }
    }






    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        if (!editMode && (profile != null || pcInput)) {
            // Retrieve the associated controller for this event
            ExternalController controller = controllerFor(event.getDeviceId());

            if (controller != null && controller.updateStateFromMotionEvent(event)) {
                // Process L2 and R2 button bindings
                ExternalControllerBinding controllerBinding;

                // L2 button
                controllerBinding = controller.getControllerBinding(KeyEvent.KEYCODE_BUTTON_L2);
                if (controllerBinding != null) {
                    handleControllerBinding(controller, controllerBinding, controller.state.isPressed(ExternalController.IDX_BUTTON_L2), 0, true);
                }

                // R2 button
                controllerBinding = controller.getControllerBinding(KeyEvent.KEYCODE_BUTTON_R2);
                if (controllerBinding != null) {
                    handleControllerBinding(controller, controllerBinding, controller.state.isPressed(ExternalController.IDX_BUTTON_R2), 0, true);
                }

                // Process joystick inputs for mouse movement and other bindings
                processJoystickInput(controller);

                // Return true to indicate the motion event was handled
                return true;
            }
        }

        // Pass the event to the super method if not handled
        return super.onGenericMotionEvent(event);
    }


    /** Fingers that went down on a control: they can slide from button to button. */
    private final java.util.HashSet<Integer> swipeFingers = new java.util.HashSet<>();

    private void swipeHaptic() {
        if (!androidx.preference.PreferenceManager.getDefaultSharedPreferences(getContext())
                .getBoolean("touchscreen_haptics_enabled", true)) return;
        Vibrator vibrator = (Vibrator) getContext().getSystemService(Context.VIBRATOR_SERVICE);
        if (vibrator == null || !vibrator.hasVibrator()) return;
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O)
            vibrator.vibrate(VibrationEffect.createOneShot(30, VibrationEffect.DEFAULT_AMPLITUDE));
        else vibrator.vibrate(30);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {

        boolean hapticsEnabled = preferences.getBoolean("touchscreen_haptics_enabled", true);

        // Do not let the auto-hide runnable hide controls while a finger is still down.
        // This fixes controls disappearing under load or while holding a stick/button.
        updateTouchscreenTimeout(event);

        if (editMode && readyToDraw) {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN: {
                    float x = event.getX();
                    float y = event.getY();

                    ControlElement element = intersectElement(x, y);
                    moveCursor = true;
                    if (element != null) {
                        offsetX = x - element.getX();
                        offsetY = y - element.getY();
                        moveCursor = false;
                    }

                    selectElement(element);
                    break;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (selectedElement != null) {
                        selectedElement.setX((int)Mathf.roundTo(event.getX() - offsetX, snappingSize));
                        selectedElement.setY((int)Mathf.roundTo(event.getY() - offsetY, snappingSize));
                        invalidate();
                    }
                    break;
                }
                case MotionEvent.ACTION_UP: {
                    if (selectedElement != null && profile != null) profile.save();
                    if (moveCursor) cursor.set((int)Mathf.roundTo(event.getX(), snappingSize), (int)Mathf.roundTo(event.getY(), snappingSize));
                    invalidate();
                    break;
                }
            }
        }

        if (!editMode && profile != null) {
            int actionIndex = event.getActionIndex();
            int pointerId = event.getPointerId(actionIndex);
            int actionMasked = event.getActionMasked();
            boolean handled = false;

            switch (actionMasked) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_POINTER_DOWN: {
                    float x = event.getX(actionIndex);
                    float y = event.getY(actionIndex);

                    ControlElement button = cycleButton != null && heldLayout == null && cycleButton.containsPoint(x, y)
                            ? cycleButton : intersectElement(x, y);
                    if (button != null && button.getType() == ControlElement.Type.LAYOUT) {
                        pressLayout(button, pointerId);
                        return true;
                    }
                    touchpadView.setPointerButtonLeftEnabled(true);
                    for (ControlElement element : profile.getElements()) {
                        if (element.handleTouchDown(pointerId, x, y)) {
                            handled = true;

                            // Trigger haptic feedback for input controls
                            if (hapticsEnabled) {
                                Vibrator vibrator = (Vibrator) getContext().getSystemService(Context.VIBRATOR_SERVICE);
                                if (vibrator != null && vibrator.hasVibrator()) {
                                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                        vibrator.vibrate(VibrationEffect.createOneShot(50, VibrationEffect.DEFAULT_AMPLITUDE));
                                    } else {
                                        vibrator.vibrate(50); // Legacy method for older Android versions
                                    }

                                }

                            }
                        }
                        if (element.getBindingAt(0) == Binding.MOUSE_LEFT_BUTTON) {
                            touchpadView.setPointerButtonLeftEnabled(false);
                        }
                    }
                    if (handled) swipeFingers.add(pointerId);
                    if (!handled) touchpadView.onTouchEvent(event);
                    break;
                }
                case MotionEvent.ACTION_MOVE: {
                    for (byte i = 0, count = (byte)event.getPointerCount(); i < count; i++) {
                        float x = event.getX(i);
                        float y = event.getY(i);
                        int pid = event.getPointerId(i);
                        if (pid == layoutPointer) continue;

                        // Swipe across buttons: off a plain button releases it, onto another presses it.
                        if (swipeFingers.contains(pid)) {
                            ControlElement owner = null;
                            for (ControlElement element : profile.getElements())
                                if (element.getCurrentPointerId() == pid) { owner = element; break; }
                            if (owner != null && owner.isSwipeButton() && !owner.containsPoint(x, y)) {
                                owner.handleTouchUp(pid);
                                owner = null;
                            }
                            if (owner == null) {
                                for (ControlElement element : profile.getElements()) {
                                    if (element.getCurrentPointerId() == -1 && element.acceptsSwipeIn() && element.containsPoint(x, y)
                                            && element.handleTouchDown(pid, x, y)) {
                                        swipeHaptic();
                                        break;
                                    }
                                }
                            }
                        }

                        handled = swipeFingers.contains(pid);
                        for (ControlElement element : profile.getElements()) {
                            if (element.handleTouchMove(pid, x, y)) handled = true;
                        }
                        if (!handled) touchpadView.onTouchEvent(event);
                    }
                    break;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_POINTER_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (actionMasked == MotionEvent.ACTION_CANCEL) {
                        cancelLayoutTouches();
                        touchpadView.onTouchEvent(event);
                        break;
                    }
                    if (pointerId == layoutPointer) {
                        releaseLayout();
                        return true;
                    }
                    for (ControlElement element : profile.getElements()) if (element.handleTouchUp(pointerId)) handled = true;
                    if (swipeFingers.remove(pointerId)) handled = true;
                    if (actionMasked != MotionEvent.ACTION_POINTER_UP) swipeFingers.clear();
                    if (!handled) touchpadView.onTouchEvent(event);
                    break;
            }
        }
        return true;
    }





    private void updateTouchscreenTimeout(MotionEvent event) {
        if (timeoutHandler == null || hideControlsRunnable == null) return;

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                activeTouchPointerCount = 1;
                timeoutHandler.removeCallbacks(hideControlsRunnable);
                // Faded by "Hide when not touched": back to full while in use.
                if (getAlpha() < 1f) { animate().cancel(); setAlpha(1f); }
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                activeTouchPointerCount = event.getPointerCount();
                timeoutHandler.removeCallbacks(hideControlsRunnable);
                break;
            case MotionEvent.ACTION_MOVE:
                if (activeTouchPointerCount > 0) {
                    timeoutHandler.removeCallbacks(hideControlsRunnable);
                }
                break;
            case MotionEvent.ACTION_POINTER_UP:
                activeTouchPointerCount = Math.max(0, event.getPointerCount() - 1);
                if (activeTouchPointerCount > 0) {
                    timeoutHandler.removeCallbacks(hideControlsRunnable);
                }
                else {
                    scheduleTouchscreenTimeout();
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                activeTouchPointerCount = 0;
                scheduleTouchscreenTimeout();
                break;
        }
    }

    private void scheduleTouchscreenTimeout() {
        if (!AUTO_HIDE_CONTROLS) {
            if (timeoutHandler != null && hideControlsRunnable != null) {
                timeoutHandler.removeCallbacks(hideControlsRunnable);
            }
            return;
        }
        if (timeoutHandler == null || hideControlsRunnable == null) return;
        timeoutHandler.removeCallbacks(hideControlsRunnable);
        timeoutHandler.postDelayed(hideControlsRunnable, 5000);
    }

    public boolean onKeyEvent(KeyEvent event) {
        if (editMode || (profile == null && !pcInput)) return false;
        ExternalController controller = controllerFor(event.getDeviceId());
        if (controller == null) return false;
        int key = event.getKeyCode();
        int action = event.getAction();
        if (event.getRepeatCount() > 0)
            return controller.getControllerBinding(key) != null || controller.activeBindings.containsKey(key);

        if (action == KeyEvent.ACTION_DOWN) {
            controller.heldKeys.add(key);
            // A chord (this button while another is held) wins over the button's own binding.
            ExternalControllerBinding chord = null;
            for (int i = 0; i < controller.getControllerBindingCount(); i++) {
                ExternalControllerBinding b = controller.getControllerBindingAt(i);
                if (b.getKeyCode() == key && b.getModifier() != 0 && isHeld(controller, b.getModifier())) { chord = b; break; }
            }
            if (chord != null) {
                // The held button's own action stops while the chord is on.
                ExternalControllerBinding held = controller.activeBindings.remove(chord.getModifier());
                if (held != null) handleControllerBinding(controller, held, false, 0, true);
                ExternalControllerBinding prev = controller.activeBindings.put(key, chord);
                if (prev != null) handleControllerBinding(controller, prev, false, 0, true);
                handleControllerBinding(controller, chord, true, 0, true);
                return true;
            }
            ExternalControllerBinding own = controller.getControllerBinding(key);
            if (own != null) {
                controller.activeBindings.put(key, own);
                handleControllerBinding(controller, own, true, 0, true);
                return true;
            }
            return false;
        }
        else if (action == KeyEvent.ACTION_UP) {
            controller.heldKeys.remove(key);
            ExternalControllerBinding active = controller.activeBindings.remove(key);
            if (active != null) {
                handleControllerBinding(controller, active, false, 0, true);
                return true;
            }
            // Released after its own action was taken over by a chord: swallow the release too.
            return controller.getControllerBinding(key) != null;
        }
        return false;
    }

    /** Whether a controller button is held: L2 / R2 also count when they come only as triggers. */
    private static boolean isHeld(ExternalController controller, int keyCode) {
        if (controller.heldKeys.contains(keyCode)) return true;
        if (keyCode == KeyEvent.KEYCODE_BUTTON_L2) return controller.state.isPressed(ExternalController.IDX_BUTTON_L2);
        if (keyCode == KeyEvent.KEYCODE_BUTTON_R2) return controller.state.isPressed(ExternalController.IDX_BUTTON_R2);
        return false;
    }

    /** "PC" gamepad mode (GamepadApi.PC): pads become keyboard + mouse with the PC Gamepad layout. */
    private volatile boolean pcInput;
    private final java.util.HashMap<Integer, ExternalController> pcControllers = new java.util.HashMap<>();

    private volatile float pcMouseSpeed = com.winlator.cmod.inputcontrols.PcInput.DEFAULT_SPEED;

    public boolean isPcInput() {
        return pcInput;
    }

    /** Right-stick (mouse) speed in PC mode; changes pads already in use at once. */
    public void setPcMouseSpeed(float speed) {
        pcMouseSpeed = speed;
        for (ExternalController c : pcControllers.values()) c.setMouseSensitivity(speed);
    }

    public void setPcInput(boolean on) {
        if (pcInput == on) return;
        pcInput = on;
        if (!on) {
            for (ExternalController c : pcControllers.values()) releaseAll(c);
            pcControllers.clear();
        }
    }

    /** The pad's bindings: the profile's own for it if it has any, else the PC layout in PC mode. */
    private ExternalController controllerFor(int deviceId) {
        ExternalController own = profile != null ? profile.getController(deviceId) : null;
        if (own != null && (own.getControllerBindingCount() > 0 || !pcInput)) return own;
        if (!pcInput) return null;
        ExternalController pc = pcControllers.get(deviceId);
        if (pc == null) {
            pc = com.winlator.cmod.inputcontrols.PcInput.controllerFor(deviceId, pcMouseSpeed);
            if (pc != null) pcControllers.put(deviceId, pc);
        }
        return pc;
    }

    /** Lets go of everything a pad holds (keys, buttons, the mouse's movement). */
    private void releaseAll(ExternalController c) {
        for (ExternalControllerBinding b : new java.util.ArrayList<>(c.pressedBindings)) handleControllerBinding(c, b, false, 0, true);
        c.pressedBindings.clear();
        c.activeBindings.clear();
        mouseMoveOffset.set(0, 0);
    }

    /** A physical controller button's binding: one key, or a key combination pressed together.
     *  Keys and mouse buttons go down and up once (a stick or trigger reports many times while
     *  held; repeating the press made games see extra clicks); mouse movement and gamepad
     *  bindings follow every value. */
    private void handleControllerBinding(ExternalController controller, ExternalControllerBinding cb, boolean down, float value, boolean sendUpdate) {
        Binding main = cb.getBinding();
        if (main != Binding.NONE && !main.isMouseMove() && !main.isGamepad()) {
            if (down ? !controller.pressedBindings.add(cb) : !controller.pressedBindings.remove(cb)) return;
        }
        if (cb.getExtras().isEmpty()) {
            handleInputEvent(controller, cb.getBinding(), down, value, sendUpdate);
            return;
        }
        Binding[] order = cb.pressOrder();
        if (down) for (Binding b : order) handleInputEvent(controller, b, true, value, sendUpdate);
        else for (int i = order.length - 1; i >= 0; i--) handleInputEvent(controller, order[i], false, value, sendUpdate);
    }

    public void handleInputEvent(Binding binding, boolean isActionDown) {
        handleInputEvent(null, binding, isActionDown, 0);
    }

    public void handleInputEvent(ExternalController controller, Binding binding, boolean isActionDown) {
        handleInputEvent(controller, binding, isActionDown, 0);
    }

    /**
     * Handle stick input with proper 2D axis management.
     * Use this for analog sticks to avoid per-direction axis conflicts.
     */
    public void handleStickInput(Binding firstBinding, float deltaX, float deltaY) {
        if (!firstBinding.isGamepad()) return;
        
        GamepadState state = profile.getGamepadState();
        WinHandler winHandler = xServer != null ? xServer.getWinHandler() : null;
        
        // Determine which stick this is based on the first binding
        boolean isLeftStick = firstBinding == Binding.GAMEPAD_LEFT_THUMB_UP || 
                             firstBinding == Binding.GAMEPAD_LEFT_THUMB_DOWN ||
                             firstBinding == Binding.GAMEPAD_LEFT_THUMB_LEFT ||
                             firstBinding == Binding.GAMEPAD_LEFT_THUMB_RIGHT;
        
        if (isLeftStick) {
            state.thumbLX = deltaX;
            state.thumbLY = deltaY;
        } else {
            state.thumbRX = deltaX;
            state.thumbRY = deltaY;
        }
        
        if (winHandler != null) {
            winHandler.sendGamepadState();
        }
    }

    public void handleInputEvent(Binding binding, boolean isActionDown, float offset) {
        handleInputEvent(null, binding, isActionDown, offset);
    }

    public void handleInputEvent(ExternalController controller, Binding binding, boolean isActionDown, float offset) {
        handleInputEvent(controller, binding, isActionDown, offset, true);
    }

    public void handleInputEvent(ExternalController controller, Binding binding, boolean isActionDown, float offset, boolean sendUpdate) {
        WinHandler winHandler = xServer != null ? xServer.getWinHandler() : null;
        if (binding.isGamepad()) {
            GamepadState state = (controller != null) ? controller.remappedState : profile.getGamepadState();

            int buttonIdx = binding.ordinal() - Binding.GAMEPAD_BUTTON_A.ordinal();
            if (buttonIdx <= ExternalController.IDX_BUTTON_R2) {
                if (buttonIdx == ExternalController.IDX_BUTTON_L2)
                    state.triggerL = isActionDown ? (offset != 0 ? offset : 1.0f) : 0f;
                else if (buttonIdx == ExternalController.IDX_BUTTON_R2)
                    state.triggerR = isActionDown ? (offset != 0 ? offset : 1.0f) : 0f;
                else
                    state.setPressed(buttonIdx, isActionDown);
            }
            else if (binding == Binding.GAMEPAD_LEFT_THUMB_UP || binding == Binding.GAMEPAD_LEFT_THUMB_DOWN) {
                float val = (isActionDown && offset == 0) ? 1.0f : Math.abs(offset);
                state.thumbLY = isActionDown ? (binding == Binding.GAMEPAD_LEFT_THUMB_UP ? -val : val) : 0;
            }
            else if (binding == Binding.GAMEPAD_LEFT_THUMB_LEFT || binding == Binding.GAMEPAD_LEFT_THUMB_RIGHT) {
                float val = (isActionDown && offset == 0) ? 1.0f : Math.abs(offset);
                state.thumbLX = isActionDown ? (binding == Binding.GAMEPAD_LEFT_THUMB_LEFT ? -val : val) : 0;
            }
            else if (binding == Binding.GAMEPAD_RIGHT_THUMB_UP || binding == Binding.GAMEPAD_RIGHT_THUMB_DOWN) {
                float val = (isActionDown && offset == 0) ? 1.0f : Math.abs(offset);
                state.thumbRY = isActionDown ? (binding == Binding.GAMEPAD_RIGHT_THUMB_UP ? -val : val) : 0;
            }
            else if (binding == Binding.GAMEPAD_RIGHT_THUMB_LEFT || binding == Binding.GAMEPAD_RIGHT_THUMB_RIGHT) {
                float val = (isActionDown && offset == 0) ? 1.0f : Math.abs(offset);
                state.thumbRX = isActionDown ? (binding == Binding.GAMEPAD_RIGHT_THUMB_LEFT ? -val : val) : 0;
            }
            else if (binding == Binding.GAMEPAD_DPAD_UP || binding == Binding.GAMEPAD_DPAD_RIGHT ||
                     binding == Binding.GAMEPAD_DPAD_DOWN || binding == Binding.GAMEPAD_DPAD_LEFT) {
                state.dpad[binding.ordinal() - Binding.GAMEPAD_DPAD_UP.ordinal()] = isActionDown;
            }

            if (winHandler != null && sendUpdate) {
                if (controller != null)
                    winHandler.sendGamepadState(controller);
                else
                    winHandler.sendGamepadState();
            }
        }
        else {
            if (binding.isMouseMove()) mouseMoveScale = controller != null ? controller.getMouseSensitivity() : 1f;
            if (binding == Binding.MOUSE_MOVE_LEFT || binding == Binding.MOUSE_MOVE_RIGHT) {
                mouseMoveOffset.x = isActionDown ? (offset != 0 ? offset : (binding == Binding.MOUSE_MOVE_LEFT ? -1 : 1)) : 0;
                if (isActionDown) createMouseMoveTimer();
            }
            else if (binding == Binding.MOUSE_MOVE_DOWN || binding == Binding.MOUSE_MOVE_UP) {
                mouseMoveOffset.y = isActionDown ? (offset != 0 ? offset : (binding == Binding.MOUSE_MOVE_UP ? -1 : 1)) : 0;
                if (isActionDown) createMouseMoveTimer();
            }
            else {
                Pointer.Button pointerButton = binding.getPointerButton();
                if (isActionDown) {
                    if (pointerButton != null) {
                        if (xServer.isRelativeMouseMovement()) {
                            int wheelDelta = pointerButton == Pointer.Button.BUTTON_SCROLL_UP ? MOUSE_WHEEL_DELTA : (pointerButton == Pointer.Button.BUTTON_SCROLL_DOWN ? -MOUSE_WHEEL_DELTA : 0);
                            winHandler.mouseEvent(MouseEventFlags.getFlagFor(pointerButton, true), 0, 0, wheelDelta);
                        } else {
                            xServer.injectPointerButtonPress(pointerButton);
                        }
                    }
                    else xServer.injectKeyPress(binding.keycode);
                }
                else {
                    if (pointerButton != null) {
                        if (xServer.isRelativeMouseMovement()) {
                            winHandler.mouseEvent(MouseEventFlags.getFlagFor(pointerButton, false), 0, 0, 0);
                        } else {
                            xServer.injectPointerButtonRelease(pointerButton);
                        }
                    }
                    else xServer.injectKeyRelease(binding.keycode);
                }
            }
        }
    }


    public void invalidateIconCache() {
        icons.clear();
    }

    public Bitmap getIcon(byte id) {
        if (id < 0) return null;
        Bitmap cached = icons.get(id);
        if (cached == null) {
            File overrideFile = new File(
                android.os.Environment.getExternalStorageDirectory(),
                "winlator/custom_icons/override_" + id + ".png"
            );
            if (overrideFile.exists()) {
                cached = BitmapFactory.decodeFile(overrideFile.getAbsolutePath());
                if (cached != null) {
                    android.util.Log.i("Icons", "Using custom override for built-in icon " + id);
                    icons.put(id, cached);
                    return cached;
                }
            }
            Context context = getContext();
            cached = com.winlator.cmod.ui.inputcontrols.ControlIcons.symbol(context, id);
            if (cached != null) {
                icons.put(id, cached);
                return cached;
            }
            try (InputStream is = context.getAssets().open("inputcontrols/icons/"+id+".png")) {
                cached = BitmapFactory.decodeStream(is);
                if (cached != null) icons.put(id, cached);
                else android.util.Log.w("Icons", "Built-in icon " + id + " decoded as null");
            }
            catch (IOException e) {
                android.util.Log.w("Icons", "Built-in icon " + id + " not in assets: " + e.getMessage());
            }
        }
        return cached;
    }
}
