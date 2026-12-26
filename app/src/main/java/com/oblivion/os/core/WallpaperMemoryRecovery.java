package com.oblivion.os.core;

/** Main-thread state shared by wallpaper destinations in one process. */
public final class WallpaperMemoryRecovery {
    public static final long QUIET_MS = 6_000;
    public static final long SAMPLE_INTERVAL_MS = 3_000;
    public static final long MAX_POLL_MS = 60_000;
    private static final long MIN_HEADROOM = 32L * 1024 * 1024;
    private boolean blocked;
    private long lastCritical;
    private long firstHealthy = -1;

    public boolean isBlocked() { return blocked; }

    public void critical(long now) {
        blocked = true;
        lastCritical = now;
        firstHealthy = -1;
    }

    /** Don't reallocate merely because the Activity resumed or a timer expired. */
    public boolean sample(long now, boolean lowMemory, long available, long threshold) {
        if (!blocked) return true;
        if (now - lastCritical < QUIET_MS) return false;
        long headroom = Math.max(MIN_HEADROOM, threshold / 4);
        if (lowMemory || threshold <= 0 || available <= threshold || available - threshold < headroom) {
            firstHealthy = -1;
            return false;
        }
        if (firstHealthy < 0) firstHealthy = now;
        if (now - firstHealthy < SAMPLE_INTERVAL_MS) return false;
        blocked = false;
        return true;
    }

    public long delayBeforeSample(long now) {
        return Math.max(0, QUIET_MS - (now - lastCritical));
    }
}
