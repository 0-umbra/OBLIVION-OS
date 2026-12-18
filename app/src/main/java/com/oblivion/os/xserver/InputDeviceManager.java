package com.oblivion.os.xserver;

import android.util.Log;

import com.oblivion.os.core.Bitmask;
import com.oblivion.os.renderer.FullscreenTransformation;
import com.oblivion.os.winhandler.MouseEventFlags;
import com.oblivion.os.winhandler.WinHandler;
import com.oblivion.os.xserver.events.ButtonPress;
import com.oblivion.os.xserver.events.ButtonRelease;
import com.oblivion.os.xserver.events.EnterNotify;
import com.oblivion.os.xserver.events.Event;
import com.oblivion.os.xserver.events.KeyPress;
import com.oblivion.os.xserver.events.KeyRelease;
import com.oblivion.os.xserver.events.LeaveNotify;
import com.oblivion.os.xserver.events.MappingNotify;
import com.oblivion.os.xserver.events.MotionNotify;
import com.oblivion.os.xserver.events.PointerWindowEvent;

public class InputDeviceManager implements Pointer.OnPointerMotionListener, Keyboard.OnKeyboardListener, WindowManager.OnWindowModificationListener, XResourceManager.OnResourceLifecycleListener {
    private static final byte MOUSE_WHEEL_DELTA = 120;
    private volatile Window pointWindow;
    private int tracedButtons;
    private final XServer xServer;

    public InputDeviceManager(XServer xServer) {
        this.xServer = xServer;
        pointWindow = xServer.windowManager.rootWindow;
        xServer.windowManager.addOnWindowModificationListener(this);
        xServer.windowManager.addOnResourceLifecycleListener(this);
        xServer.pointer.addOnPointerMotionListener(this);
        xServer.keyboard.addOnKeyboardListener(this);
    }

    @Override
    public void onMapWindow(Window window) {
        updatePointWindow();
    }

    @Override
    public void onUnmapWindow(Window window) {
        updatePointWindow();
    }

    @Override
    public void onChangeWindowZOrder(Window window) {
        updatePointWindow();
    }

    @Override
    public void onUpdateWindowGeometry(Window window, boolean resized) {
        updatePointWindow();
    }

    @Override
    public void onCreateResource(XResource resource) {
        updatePointWindow();
    }

    @Override
    public void onFreeResource(XResource resource) {
        updatePointWindow();
    }

    private void updatePointWindow() {
        Window pointWindow = xServer.windowManager.findPointWindow(xServer.pointer.getClampedX(), xServer.pointer.getClampedY(), true);
        this.pointWindow = pointWindow != null ? pointWindow : xServer.windowManager.rootWindow;
    }

    public Window getPointWindow() {
        return pointWindow;
    }

    private void sendEvent(Window window, int eventId, Event event) {
        Window grabWindow = xServer.grabManager.getWindow();
        if (grabWindow != null && grabWindow.attributes.isEnabled()) {
            EventListener eventListener = xServer.grabManager.getEventListener();
            if (xServer.grabManager.isOwnerEvents() && window != null) {
                window.sendEvent(eventId, event, xServer.grabManager.getClient());
            }
            else if (eventListener.isInterestedIn(eventId)) {
                eventListener.sendEvent(event);
            }
        }
        else if (window != null && window.attributes.isEnabled()) {
            window.sendEvent(eventId, event);
        }
    }

    public void sendEnterLeaveNotify(Window windowA, Window windowB, PointerWindowEvent.Mode mode) {
        if (windowA == windowB) return;

        boolean sameScreenAndFocus = windowB.isAncestorOf(xServer.windowManager.getFocusedWindow());
        PointerWindowEvent.Detail detailA = PointerWindowEvent.Detail.NONLINEAR;
        PointerWindowEvent.Detail detailB = PointerWindowEvent.Detail.NONLINEAR;

        if (windowA.isAncestorOf(windowB)) {
            detailA = PointerWindowEvent.Detail.ANCESTOR;
            detailB = PointerWindowEvent.Detail.INFERIOR;
        }
        else if (windowB.isAncestorOf(windowA)) {
            detailB = PointerWindowEvent.Detail.ANCESTOR;
            detailA = PointerWindowEvent.Detail.INFERIOR;
        }

        Bitmask keyButMask = getKeyButMask();

        short xA = xServer.pointer.getX();
        short yA = xServer.pointer.getY();
        FullscreenTransformation fullscreenTransformationA = windowA.getFullscreenTransformation();
        if (fullscreenTransformationA != null) {
            short[] transformedPoint = fullscreenTransformationA.transformPointerCoords(xA, yA);
            xA = transformedPoint[0];
            yA = transformedPoint[1];
        }
        short[] localPointA = windowA.rootPointToLocal(xA, yA);

        short xB = xServer.pointer.getX();
        short yB = xServer.pointer.getY();
        FullscreenTransformation fullscreenTransformationB = windowB.getFullscreenTransformation();
        if (fullscreenTransformationB != null) {
            short[] transformedPoint = fullscreenTransformationB.transformPointerCoords(xB, yB);
            xB = transformedPoint[0];
            yB = transformedPoint[1];
        }
        short[] localPointB = windowB.rootPointToLocal(xB, yB);

        sendEvent(windowA, Event.LEAVE_WINDOW, new LeaveNotify(detailA, xServer.windowManager.rootWindow, windowA, null, xA, yA, localPointA[0], localPointA[1], keyButMask, mode, sameScreenAndFocus));
        sendEvent(windowB, Event.ENTER_WINDOW, new EnterNotify(detailB, xServer.windowManager.rootWindow, windowB, null, xB, yB, localPointB[0], localPointB[1], keyButMask, mode, sameScreenAndFocus));
    }

    @Override
    public void onPointerButtonPress(Pointer.Button button) {
        if (xServer.isRelativeMouseMovement()) {
            WinHandler winHandler = xServer.getWinHandler();
            int wheelDelta = button == Pointer.Button.BUTTON_SCROLL_UP ? MOUSE_WHEEL_DELTA : (button == Pointer.Button.BUTTON_SCROLL_DOWN ? -MOUSE_WHEEL_DELTA : 0);
            winHandler.mouseEvent(MouseEventFlags.getFlagFor(button, true), 0, 0, wheelDelta);
            return;
        }
        updatePointWindow();
        GrabManager grab = xServer.grabManager;
        if (grab.getWindow() == null) {
            PointerRouting.Delivery<Window> delivery = PointerRouting.resolve(pointWindow, null, null, false, 0, Event.BUTTON_PRESS);
            if (delivery != null) grab.activatePointerGrab(delivery.window);
        }
        deliverPointer(Event.BUTTON_PRESS, button, xServer.pointer.getX(), xServer.pointer.getY());
    }

    @Override
    public void onPointerButtonRelease(Pointer.Button button) {
        if (xServer.isRelativeMouseMovement()) {
            xServer.getWinHandler().mouseEvent(MouseEventFlags.getFlagFor(button, false), 0, 0, 0);
            return;
        }
        updatePointWindow();
        // A motion subscription is NOT a ButtonRelease subscription. A Win32
        // button or title-bar capture may subscribe to release but not motion.
        deliverPointer(Event.BUTTON_RELEASE, button, xServer.pointer.getX(), xServer.pointer.getY());
        if (xServer.pointer.getButtonMask().isEmpty() && xServer.grabManager.isReleaseWithButtons()) {
            xServer.grabManager.deactivatePointerGrab();
        }
    }

    @Override
    public void onPointerMove(short x, short y) {
        updatePointWindow();
        deliverPointer(createPointerEventMask().getBits(), null, x, y);
    }

    private void deliverPointer(int mask, Pointer.Button button, short x, short y) {
        GrabManager grab = xServer.grabManager;
        EventListener listener = grab.getEventListener();
        XClient client = listener != null ? listener.client : null;
        PointerRouting.Delivery<Window> delivery = PointerRouting.resolve(pointWindow, grab.getWindow(), client,
                grab.isOwnerEvents(), listener != null ? listener.eventMask.getBits() : 0, mask);
        if (button != null && tracedButtons++ < 40) {
            // Bounded logcat trace for comparing Android input with delivery to Wine.
            Log.d("OBLIVION-Input", (mask == Event.BUTTON_PRESS ? "Press" : "Release") + " button=" + button
                    + " hit=" + pointWindow.id + " grab=" + (grab.getWindow() != null ? grab.getWindow().id : "none")
                    + " recipient=" + (delivery != null ? delivery.window.id : "none"));
        }
        if (delivery == null) return;

        Window target = delivery.window;
        FullscreenTransformation transform = target.getFullscreenTransformation();
        if (transform != null) {
            short[] point = transform.transformPointerCoords(x, y);
            x = point[0];
            y = point[1];
        }
        short[] local = target.rootPointToLocal(x, y);
        Window child = pointWindow;
        while (child != null && child.getParent() != target) child = child.getParent();
        Window root = xServer.windowManager.rootWindow;
        Bitmask state = getKeyButMask();
        Event event;
        if (button == null) event = new MotionNotify(false, root, target, child, x, y, local[0], local[1], state);
        else {
            // The wire state describes buttons and modifiers just before this transition.
            state.set(button.flag(), mask == Event.BUTTON_RELEASE);
            event = mask == Event.BUTTON_PRESS
                    ? new ButtonPress(button.code(), root, target, child, x, y, local[0], local[1], state)
                    : new ButtonRelease(button.code(), root, target, child, x, y, local[0], local[1], state);
        }
        if (delivery.useGrabMask) listener.sendEvent(event);
        else if (client != null) target.sendEvent(mask, event, client);
        else target.sendEvent(mask, event);
    }

    @Override
    public void onKeyPress(byte keycode, int keysym) {
        Window focusedWindow = xServer.windowManager.getFocusedWindow();
        if (focusedWindow == null) return;
        updatePointWindow();

        Window eventWindow = null;
        Window child = null;
        if (focusedWindow.isAncestorOf(pointWindow)) {
            eventWindow = pointWindow.getAncestorWithEventId(Event.KEY_PRESS, focusedWindow);
            child = eventWindow != null && eventWindow.isAncestorOf(pointWindow) ? pointWindow : null;
        }
        if (eventWindow == null) {
            if (!focusedWindow.hasEventListenerFor(Event.KEY_PRESS)) return;
            eventWindow = focusedWindow;
        }

        if (!eventWindow.attributes.isEnabled()) return;

        Bitmask keyButMask = getKeyButMask();
        short x = xServer.pointer.getX();
        short y = xServer.pointer.getY();

        FullscreenTransformation fullscreenTransformation = eventWindow.getFullscreenTransformation();
        if (fullscreenTransformation != null) {
            short[] transformedPoint = fullscreenTransformation.transformPointerCoords(x, y);
            x = transformedPoint[0];
            y = transformedPoint[1];
        }

        short[] localPoint = eventWindow.rootPointToLocal(x, y);
        if (keysym != 0 && !xServer.keyboard.hasKeysym(keycode, keysym)) {
            xServer.keyboard.setKeysyms(keycode, keysym, keysym);
            eventWindow.sendEvent(new MappingNotify(MappingNotify.Request.KEYBOARD, keycode, 1));
        }

        eventWindow.sendEvent(Event.KEY_PRESS, new KeyPress(keycode, xServer.windowManager.rootWindow, eventWindow, child, x, y, localPoint[0], localPoint[1], keyButMask));
    }

    @Override
    public void onKeyRelease(byte keycode) {
        Window focusedWindow = xServer.windowManager.getFocusedWindow();
        if (focusedWindow == null) return;
        updatePointWindow();

        Window eventWindow = null;
        Window child = null;
        if (focusedWindow.isAncestorOf(pointWindow)) {
            eventWindow = pointWindow.getAncestorWithEventId(Event.KEY_RELEASE, focusedWindow);
            child = eventWindow != null && eventWindow.isAncestorOf(pointWindow) ? pointWindow : null;
        }
        if (eventWindow == null) {
            if (!focusedWindow.hasEventListenerFor(Event.KEY_RELEASE)) return;
            eventWindow = focusedWindow;
        }

        if (!eventWindow.attributes.isEnabled()) return;

        Bitmask keyButMask = getKeyButMask();
        short x = xServer.pointer.getX();
        short y = xServer.pointer.getY();

        FullscreenTransformation fullscreenTransformation = eventWindow.getFullscreenTransformation();
        if (fullscreenTransformation != null) {
            short[] transformedPoint = fullscreenTransformation.transformPointerCoords(x, y);
            x = transformedPoint[0];
            y = transformedPoint[1];
        }

        short[] localPoint = eventWindow.rootPointToLocal(x, y);
        eventWindow.sendEvent(Event.KEY_RELEASE, new KeyRelease(keycode, xServer.windowManager.rootWindow, eventWindow, child, x, y, localPoint[0], localPoint[1], keyButMask));
    }

    private Bitmask createPointerEventMask() {
        Bitmask eventMask = new Bitmask();
        eventMask.set(Event.POINTER_MOTION);

        Bitmask buttonMask = xServer.pointer.getButtonMask();
        if (!buttonMask.isEmpty()) {
            eventMask.set(Event.BUTTON_MOTION);

            if (buttonMask.isSet(Pointer.Button.BUTTON_LEFT.flag())) {
                eventMask.set(Event.BUTTON1_MOTION);
            }
            if (buttonMask.isSet(Pointer.Button.BUTTON_MIDDLE.flag())) {
                eventMask.set(Event.BUTTON2_MOTION);
            }
            if (buttonMask.isSet(Pointer.Button.BUTTON_RIGHT.flag())) {
                eventMask.set(Event.BUTTON3_MOTION);
            }
            if (buttonMask.isSet(Pointer.Button.BUTTON_SCROLL_UP.flag())) {
                eventMask.set(Event.BUTTON4_MOTION);
            }
            if (buttonMask.isSet(Pointer.Button.BUTTON_SCROLL_DOWN.flag())) {
                eventMask.set(Event.BUTTON5_MOTION);
            }
        }
        return eventMask;
    }

    public Bitmask getKeyButMask() {
        Bitmask keyButMask = new Bitmask();
        keyButMask.join(xServer.pointer.getButtonMask());
        keyButMask.join(xServer.keyboard.getModifiersMask());
        return keyButMask;
    }
}
