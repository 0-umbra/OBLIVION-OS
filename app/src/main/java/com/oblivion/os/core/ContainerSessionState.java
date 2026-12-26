package com.oblivion.os.core;

/** Lifecycle transitions for one display Activity. A guest window is not a session owner. */
public final class ContainerSessionState {
    public enum LauncherExit { IGNORE, REPORT_FAILURE, WAIT_FOR_WINE }

    private boolean windowMapped;
    private volatile boolean closing; // Also read by the background startup worker.

    public synchronized boolean markWindowMapped() {
        if (closing || windowMapped) return false;
        windowMapped = true;
        return true;
    }

    public synchronized boolean isStarting() {
        return !windowMapped && !closing;
    }

    public boolean isClosing() {
        return closing;
    }

    public synchronized LauncherExit onLauncherExit(int status) {
        if (closing) return LauncherExit.IGNORE;
        // Once a guest window has mapped, an individual client exit does not prove wineserver died.
        return windowMapped ? LauncherExit.WAIT_FOR_WINE : LauncherExit.REPORT_FAILURE;
    }

    /** Returns true to exactly one caller (on the owning UI thread). */
    public synchronized boolean beginClose() {
        if (closing) return false;
        closing = true;
        return true;
    }
}
