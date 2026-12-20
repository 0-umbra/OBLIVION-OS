package com.oblivion.os.widget;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.SystemClock;
import android.text.InputType;
import android.util.Log;
import android.util.SparseArray;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewConfiguration;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;

import com.oblivion.os.core.AppUtils;
import com.oblivion.os.math.Mathf;
import com.oblivion.os.renderer.GLRenderer;
import com.oblivion.os.renderer.ViewTransformation;
import com.oblivion.os.winhandler.MouseEventFlags;
import com.oblivion.os.winhandler.WinHandler;
import com.oblivion.os.xserver.Pointer;
import com.oblivion.os.xserver.XServer;

import java.util.EnumSet;

public class TouchpadView extends View implements View.OnCapturedPointerListener {
    private static final byte MAX_FINGERS = 4;
    private static final short MAX_TWO_FINGERS_SCROLL_DISTANCE = 350;
    public static final byte MAX_TAP_TRAVEL_DISTANCE = 10;
    public static final short MAX_TAP_MILLISECONDS = 200;
    public static final float CURSOR_ACCELERATION = 1.5f;
    public static final byte CURSOR_ACCELERATION_THRESHOLD = 6;
    private final SparseArray<Finger> fingers = new SparseArray<>(MAX_FINGERS);
    private final EnumSet<Pointer.Button> mouseButtons = EnumSet.noneOf(Pointer.Button.class);
    private final int[] locationInWindow = new int[2];
    private final ViewTransformation viewport = new ViewTransformation();
    private final boolean captureExternalMouse;
    private int maxGestureFingers;
    private boolean longPressDragEnabled;
    private float mouseScrollY;
    private boolean hasMouseAnchor;
    private float mouseX, mouseY;
    private int traceCount;
    private float sensitivity = 1.0f;
    private Finger mouseMoveFinger = null;
    private boolean pointerButtonLeftEnabled = true;
    private boolean pointerButtonRightEnabled = true;
    private boolean moveCursorToTouchpoint = false;
    private Finger fingerPointerButtonLeft;
    private Finger fingerPointerButtonRight;
    private float scrollAccumY = 0;
    private boolean scrolling = false;
    private final XServer xServer;
    private Runnable fourFingersTapCallback;
    private final Runnable releaseLeft = () -> releaseFingerButton(true);
    private final Runnable releaseRight = () -> releaseFingerButton(false);
    private final Runnable beginDrag = () -> {
        if (!isEnabled() || !useAbsoluteTouch() || fingers.size() != 1 || maxGestureFingers != 1 || !hasWindowFocus()) return;
        Finger finger = fingers.valueAt(0);
        if (finger.travelDistance() >= MAX_TAP_TRAVEL_DISTANCE) return;
        moveAbsolute(finger.viewX, finger.viewY);
        pressPointerButtonLeft(finger);
    };

    public TouchpadView(Context context, XServer xServer, boolean capturePointerOnExternalMouse) {
        super(context);
        this.xServer = xServer;
        captureExternalMouse = capturePointerOnExternalMouse;
        setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setBackground(createTransparentBackground());
        setClickable(true);
        setFocusable(true);
        setFocusableInTouchMode(true);
        updateXform(AppUtils.getScreenWidth(), AppUtils.getScreenHeight(), xServer.screenInfo.width, xServer.screenInfo.height);

        if (captureExternalMouse) setOnCapturedPointerListener(this);
    }

    @Override
    public boolean onCheckIsTextEditor() {
        return true;
    }

    @Override
    public InputConnection onCreateInputConnection(EditorInfo info) {
        // The editable document lives in Wine, not in this view. Keep composition in
        // Android until commit, then emit key events instead of storing guest text locally.
        info.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        info.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN
                | EditorInfo.IME_FLAG_NO_ENTER_ACTION;
        return new BaseInputConnection(this, false);
    }

    private static StateListDrawable createTransparentBackground() {
        StateListDrawable stateListDrawable = new StateListDrawable();
        ColorDrawable focusedDrawable = new ColorDrawable(Color.TRANSPARENT);
        ColorDrawable defaultDrawable = new ColorDrawable(Color.TRANSPARENT);

        stateListDrawable.addState(new int[]{android.R.attr.state_focused}, focusedDrawable);
        stateListDrawable.addState(new int[0], defaultDrawable);
        return stateListDrawable;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateXform(w, h, xServer.screenInfo.width, xServer.screenInfo.height);
    }

    private void updateXform(int outerWidth, int outerHeight, int innerWidth, int innerHeight) {
        if (outerWidth > 0 && outerHeight > 0) viewport.update(outerWidth, outerHeight, innerWidth, innerHeight);
    }

    private void moveAbsolute(float x, float y) {
        GLRenderer renderer = xServer.getRenderer();
        boolean fullscreen = renderer.isFullscreen();
        int guestX = Math.round(renderer.unprojectPointerX(viewport.toSceneX(x, fullscreen)));
        int guestY = Math.round(renderer.unprojectPointerY(viewport.toSceneY(y, fullscreen)));
        xServer.injectPointerMove(Math.max(0, Math.min(guestX, xServer.screenInfo.width - 1)),
                Math.max(0, Math.min(guestY, xServer.screenInfo.height - 1)));
    }

    private boolean useAbsoluteTouch() {
        return moveCursorToTouchpoint && !xServer.isRelativeMouseMovement();
    }

    private class Finger {
        private int x;
        private int y;
        private final int startX;
        private final int startY;
        private int lastX;
        private int lastY;
        private final long touchTime;
        private float viewX, viewY;

        public Finger(float x, float y) {
            update(x, y);
            this.startX = this.lastX = this.x;
            this.startY = this.lastY = this.y;
            touchTime = SystemClock.uptimeMillis();
        }

        public void update(float x, float y) {
            lastX = this.x;
            lastY = this.y;
            viewX = x;
            viewY = y;
            boolean fullscreen = xServer.getRenderer().isFullscreen();
            this.x = (int)viewport.toSceneX(x, fullscreen);
            this.y = (int)viewport.toSceneY(y, fullscreen);
        }

        private int deltaX() {
            float dx = (x - lastX) * sensitivity;
            if (Math.abs(dx) > CURSOR_ACCELERATION_THRESHOLD) {
                dx *= CURSOR_ACCELERATION;
            }
            return Mathf.roundPoint(dx);
        }

        private int deltaY() {
            float dy = (y - lastY) * sensitivity;
            if (Math.abs(dy) > CURSOR_ACCELERATION_THRESHOLD) {
                dy *= CURSOR_ACCELERATION;
            }
            return Mathf.roundPoint(dy);
        }

        private boolean isTap() {
            return (SystemClock.uptimeMillis() - touchTime) < MAX_TAP_MILLISECONDS && travelDistance() < MAX_TAP_TRAVEL_DISTANCE;
        }

        private float travelDistance() {
            return (float)Math.hypot(x - startX, y - startY);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_CANCEL) {
            traceInput("cancel");
            cancelPointerGestures();
            return true;
        }
        if (!isEnabled() || !hasWindowFocus()) return false;
        if (event.isFromSource(InputDevice.SOURCE_MOUSE)) {
            return handleMouse(event, event.getX(), event.getY(), false);
        }
        int index = event.getActionIndex();
        int id = event.getPointerId(index);
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                traceInput(useAbsoluteTouch() ? "direct touch down" : "trackpad down");
                cancelTouchGestures();
                // fall through
            case MotionEvent.ACTION_POINTER_DOWN:
                if (fingers.size() >= MAX_FINGERS || fingers.get(id) != null) break;
                fingers.put(id, new Finger(event.getX(index), event.getY(index)));
                scrollAccumY = 0;
                scrolling = false;
                maxGestureFingers = Math.max(maxGestureFingers, fingers.size());
                if (fingers.size() > 1) {
                    removeCallbacks(beginDrag);
                }
                else if (longPressDragEnabled && useAbsoluteTouch()) postDelayed(beginDrag, ViewConfiguration.getLongPressTimeout());
                break;
            case MotionEvent.ACTION_MOVE:
                for (int i = fingers.size() - 1; i >= 0; i--) {
                    int pointerIndex = event.findPointerIndex(fingers.keyAt(i));
                    Finger finger = fingers.valueAt(i);
                    if (pointerIndex >= 0) finger.update(event.getX(pointerIndex), event.getY(pointerIndex));
                    else {
                        releasePointerButtonLeft(finger);
                        releasePointerButtonRight(finger);
                        fingers.removeAt(i);
                    }
                }
                if (fingers.size() > 0) {
                    Finger finger = fingerPointerButtonLeft != null && fingers.indexOfValue(fingerPointerButtonLeft) >= 0
                            ? fingerPointerButtonLeft : fingers.valueAt(0);
                    if (finger.travelDistance() >= MAX_TAP_TRAVEL_DISTANCE) removeCallbacks(beginDrag);
                    handleFingerMove(finger);
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                if (action == MotionEvent.ACTION_UP) traceInput("touch up");
                removeCallbacks(beginDrag);
                Finger finger = fingers.get(id);
                if (finger != null) {
                    finger.update(event.getX(index), event.getY(index));
                    fingers.remove(id);
                    handleFingerUp(finger, fingers.size() + 1);
                }
                break;
        }
        return true;
    }

    private void handleFingerUp(Finger finger, int countBeforeUp) {
        if (finger == fingerPointerButtonLeft && useAbsoluteTouch()) moveAbsolute(finger.viewX, finger.viewY);
        if (countBeforeUp == 1 && maxGestureFingers == 1 && (finger.isTap() ||
                (useAbsoluteTouch() && finger.travelDistance() < MAX_TAP_TRAVEL_DISTANCE))) {
            if (useAbsoluteTouch() && finger != fingerPointerButtonLeft) moveAbsolute(finger.viewX, finger.viewY);
            pressPointerButtonLeft(finger);
        }
        else if (countBeforeUp == 2 && maxGestureFingers == 2 && !scrolling && finger.isTap() &&
                fingers.valueAt(0).isTap() && fingerPointerButtonLeft == null) {
            if (useAbsoluteTouch()) moveAbsolute(fingers.valueAt(0).viewX, fingers.valueAt(0).viewY);
            pressPointerButtonRight(finger);
        }
        else if (countBeforeUp == MAX_FINGERS && fourFingersTapCallback != null && finger.isTap()) {
            boolean tap = true;
            for (int i = 0; i < fingers.size(); i++) tap &= fingers.valueAt(i).isTap();
            if (tap) fourFingersTapCallback.run();
        }
        releasePointerButtonLeft(finger);
        releasePointerButtonRight(finger);
    }

    private void handleFingerMove(Finger finger1) {
        if (!isEnabled()) return;
        boolean skipPointerMove = false;

        Finger finger2 = fingers.size() == 2 ? findSecondFinger(finger1) : null;
        if (finger2 != null) {
            final float resolutionScale = 1000.0f / Math.min(xServer.screenInfo.width, xServer.screenInfo.height);
            float currDistance = (float)Math.hypot(finger1.x - finger2.x, finger1.y - finger2.y) * resolutionScale;

            if (currDistance < MAX_TWO_FINGERS_SCROLL_DISTANCE) {
                scrollAccumY += ((finger1.y + finger2.y) * 0.5f) - (finger1.lastY + finger2.lastY) * 0.5f;

                if (Math.abs(scrollAccumY) > 36 && !scrolling) {
                    if (useAbsoluteTouch()) moveAbsolute(finger1.viewX, finger1.viewY);
                    scrolling = true;
                }
                if (scrollAccumY < -72) {
                    xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_DOWN);
                    xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_DOWN);
                    scrollAccumY = 0;
                }
                else if (scrollAccumY > 72) {
                    xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_UP);
                    xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_UP);
                    scrollAccumY = 0;
                }
            }
            else if (currDistance >= MAX_TWO_FINGERS_SCROLL_DISTANCE && !xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_LEFT) &&
                     finger2.travelDistance() < MAX_TAP_TRAVEL_DISTANCE) {
                pressPointerButtonLeft(finger1);
                skipPointerMove = true;
            }
        }

        if (!scrolling && fingers.size() <= 2 && !skipPointerMove && (!useAbsoluteTouch() || fingers.size() != 2 ||
                fingerPointerButtonLeft != null)) {
            if (useAbsoluteTouch() && fingers.size() == 1) {
                moveAbsolute(finger1.viewX, finger1.viewY);
            }
            else {
                int dx = finger1.deltaX();
                int dy = finger1.deltaY();

                moveRelative(dx, dy);
            }
        }
    }

    public void mouseMove(float x, float y, int action) {
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                mouseMoveFinger = new Finger(x, y);
                break;
            case MotionEvent.ACTION_MOVE:
                if (mouseMoveFinger != null) {
                    mouseMoveFinger.update(x, y);
                    handleFingerMove(mouseMoveFinger);
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                mouseMoveFinger = null;
                break;
        }
    }

    private Finger findSecondFinger(Finger finger) {
        for (int i = 0; i < fingers.size(); i++) {
            if (fingers.valueAt(i) != finger) return fingers.valueAt(i);
        }
        return null;
    }

    private void pressPointerButtonLeft(Finger finger) {
        if (isEnabled() && pointerButtonLeftEnabled && !xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_LEFT)) {
            xServer.injectPointerButtonPress(Pointer.Button.BUTTON_LEFT);
            fingerPointerButtonLeft = finger;
        }
    }

    private void pressPointerButtonRight(Finger finger) {
        if (isEnabled() && pointerButtonRightEnabled && !xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_RIGHT)) {
            xServer.injectPointerButtonPress(Pointer.Button.BUTTON_RIGHT);
            fingerPointerButtonRight = finger;
        }
    }

    private void releasePointerButtonLeft(Finger finger) {
        if (finger == fingerPointerButtonLeft) postDelayed(releaseLeft, 30);
    }

    private void releasePointerButtonRight(Finger finger) {
        if (finger == fingerPointerButtonRight) postDelayed(releaseRight, 30);
    }

    private void releaseFingerButton(boolean left) {
        if (left ? fingerPointerButtonLeft == null : fingerPointerButtonRight == null) return;
        if (left) fingerPointerButtonLeft = null;
        else fingerPointerButtonRight = null;
        xServer.injectPointerButtonRelease(left ? Pointer.Button.BUTTON_LEFT : Pointer.Button.BUTTON_RIGHT);
    }

    private void cancelTouchGestures() {
        removeCallbacks(beginDrag);
        removeCallbacks(releaseLeft);
        removeCallbacks(releaseRight);
        releaseFingerButton(true);
        releaseFingerButton(false);
        fingers.clear();
        mouseMoveFinger = null;
        maxGestureFingers = 0;
        scrollAccumY = 0;
        scrolling = false;
    }

    private void releaseMouseButtons() {
        for (Pointer.Button button : mouseButtons) xServer.injectPointerButtonRelease(button);
        mouseButtons.clear();
        mouseScrollY = 0;
    }

    public void cancelPointerGestures() {
        cancelTouchGestures();
        releaseMouseButtons();
        hasMouseAnchor = false;
    }

    private void traceInput(String event) {
        if (traceCount++ < 30) Log.d("OBLIVION-Input", "Android " + event);
    }

    public void setLongPressDragEnabled(boolean enabled) { longPressDragEnabled = enabled; }

    public void setSensitivity(float sensitivity) {
        this.sensitivity = sensitivity;
    }

    public boolean isPointerButtonLeftEnabled() {
        return pointerButtonLeftEnabled;
    }

    public void setPointerButtonLeftEnabled(boolean pointerButtonLeftEnabled) {
        this.pointerButtonLeftEnabled = pointerButtonLeftEnabled;
    }

    public boolean isPointerButtonRightEnabled() {
        return pointerButtonRightEnabled;
    }

    public void setPointerButtonRightEnabled(boolean pointerButtonRightEnabled) {
        this.pointerButtonRightEnabled = pointerButtonRightEnabled;
    }

    public void setFourFingersTapCallback(Runnable fourFingersTapCallback) {
        this.fourFingersTapCallback = fourFingersTapCallback;
    }

    public boolean isMoveCursorToTouchpoint() {
        return moveCursorToTouchpoint;
    }

    public void setMoveCursorToTouchpoint(boolean moveCursorToTouchpoint) {
        this.moveCursorToTouchpoint = moveCursorToTouchpoint;
    }

    /** Generic activity events are in window coordinates; view touch events are already local. */
    public boolean onExternalMouseEvent(MotionEvent event) {
        if (!isEnabled() || !hasWindowFocus() || !event.isFromSource(InputDevice.SOURCE_MOUSE)) return false;
        getLocationInWindow(locationInWindow);
        return handleMouse(event, event.getX() - locationInWindow[0], event.getY() - locationInWindow[1], false);
    }

    private void moveRelative(int dx, int dy) {
        if (dx == 0 && dy == 0) return;
        WinHandler winHandler = xServer.getWinHandler();
        if (xServer.isRelativeMouseMovement() && winHandler != null) winHandler.mouseEvent(MouseEventFlags.MOVE, dx, dy, 0);
        else xServer.injectPointerMoveDelta(dx, dy);
    }

    private void moveUncapturedMouse(float x, float y) {
        if (!xServer.isRelativeMouseMovement()) moveAbsolute(x, y);
        else if (hasMouseAnchor) {
            float[] delta = computeDeltaPoint(mouseX, mouseY, x, y);
            moveRelative(Mathf.roundPoint(delta[0] * sensitivity), Mathf.roundPoint(delta[1] * sensitivity));
        }
        mouseX = x;
        mouseY = y;
        hasMouseAnchor = true;
    }

    private boolean handleMouse(MotionEvent event, float x, float y, boolean relative) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (!relative) moveUncapturedMouse(x, y);
                // Some mice only send DOWN/UP for primary; secondary/middle use the button actions.
                if (event.getButtonState() == 0 || (event.getButtonState() & MotionEvent.BUTTON_PRIMARY) != 0) {
                    setMouseButton(MotionEvent.BUTTON_PRIMARY, true);
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (!relative) moveUncapturedMouse(x, y);
                releaseMouseButtons();
                maybeCaptureMouse();
                return true;
            case MotionEvent.ACTION_BUTTON_PRESS:
            case MotionEvent.ACTION_BUTTON_RELEASE:
                if (!relative) moveUncapturedMouse(x, y);
                setMouseButton(event.getActionButton(), event.getActionMasked() == MotionEvent.ACTION_BUTTON_PRESS);
                if (mouseButtons.isEmpty()) maybeCaptureMouse();
                return true;
            case MotionEvent.ACTION_MOVE:
            case MotionEvent.ACTION_HOVER_MOVE:
            case MotionEvent.ACTION_HOVER_ENTER:
                if (relative) {
                    float dx = x * sensitivity;
                    float dy = y * sensitivity;
                    if (Math.abs(dx) > CURSOR_ACCELERATION_THRESHOLD) dx *= CURSOR_ACCELERATION;
                    if (Math.abs(dy) > CURSOR_ACCELERATION_THRESHOLD) dy *= CURSOR_ACCELERATION;
                    moveRelative(Mathf.roundPoint(dx), Mathf.roundPoint(dy));
                }
                else moveUncapturedMouse(x, y);
                return true;
            case MotionEvent.ACTION_HOVER_EXIT:
                hasMouseAnchor = false;
                return true;
            case MotionEvent.ACTION_SCROLL:
                if (!relative) moveUncapturedMouse(x, y);
                mouseScrollY += event.getAxisValue(MotionEvent.AXIS_VSCROLL);
                int steps = Math.max(-8, Math.min(8, (int)mouseScrollY));
                mouseScrollY %= 1f;
                Pointer.Button wheel = steps < 0 ? Pointer.Button.BUTTON_SCROLL_DOWN : Pointer.Button.BUTTON_SCROLL_UP;
                for (int i = 0; i < Math.abs(steps); i++) {
                    xServer.injectPointerButtonPress(wheel);
                    xServer.injectPointerButtonRelease(wheel);
                }
                return steps != 0 || event.getAxisValue(MotionEvent.AXIS_VSCROLL) != 0;
            case MotionEvent.ACTION_CANCEL:
                releaseMouseButtons();
                return true;
        }
        return false;
    }

    private void setMouseButton(int actionButton, boolean pressed) {
        Pointer.Button button;
        if (actionButton == MotionEvent.BUTTON_PRIMARY) button = Pointer.Button.BUTTON_LEFT;
        else if (actionButton == MotionEvent.BUTTON_SECONDARY) button = Pointer.Button.BUTTON_RIGHT;
        else if (actionButton == MotionEvent.BUTTON_TERTIARY) button = Pointer.Button.BUTTON_MIDDLE;
        else return;
        if (pressed) {
            if (!xServer.pointer.isButtonPressed(button) && mouseButtons.add(button)) xServer.injectPointerButtonPress(button);
        }
        else if (mouseButtons.remove(button)) xServer.injectPointerButtonRelease(button);
    }

    private void maybeCaptureMouse() {
        if (captureExternalMouse && hasWindowFocus() && !hasPointerCapture() && requestFocus()) requestPointerCapture();
    }

    public float[] computeDeltaPoint(float lastX, float lastY, float x, float y) {
        boolean fullscreen = xServer.getRenderer().isFullscreen();
        return new float[]{viewport.toSceneX(x, fullscreen) - viewport.toSceneX(lastX, fullscreen),
                viewport.toSceneY(y, fullscreen) - viewport.toSceneY(lastY, fullscreen)};
    }

    @Override
    public boolean onCapturedPointer(View view, MotionEvent event) {
        return isEnabled() && hasWindowFocus() && handleMouse(event, event.getX(), event.getY(), true);
    }

    @Override protected void onDetachedFromWindow() {
        cancelPointerGestures();
        super.onDetachedFromWindow();
    }

    @Override public void onPointerCaptureChange(boolean hasCapture) {
        super.onPointerCaptureChange(hasCapture);
        hasMouseAnchor = false;
        if (!hasCapture) releaseMouseButtons();
    }
}
