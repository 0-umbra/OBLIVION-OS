package com.oblivion.os.core;

import java.util.concurrent.atomic.AtomicReference;

/** Serializes setup and teardown of the fixed guest sockets and the active container home link. */
public final class GuestRuntimeLease implements AutoCloseable {
    private static final AtomicReference<GuestRuntimeLease> ACTIVE = new AtomicReference<>();

    private GuestRuntimeLease() {}

    public static GuestRuntimeLease tryAcquire() {
        GuestRuntimeLease lease = new GuestRuntimeLease();
        return ACTIVE.compareAndSet(null, lease) ? lease : null;
    }

    @Override public void close() {
        ACTIVE.compareAndSet(this, null);
    }
}
