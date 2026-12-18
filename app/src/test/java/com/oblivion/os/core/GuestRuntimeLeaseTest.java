package com.oblivion.os.core;

import org.junit.Test;

import static org.junit.Assert.*;

public class GuestRuntimeLeaseTest {
    @Test public void overlappingStartupIsRejectedUntilTeardownReleasesTheLease() {
        GuestRuntimeLease first = GuestRuntimeLease.tryAcquire();
        assertNotNull(first);
        try (GuestRuntimeLease lease = first) {
            assertNull(GuestRuntimeLease.tryAcquire());
        }
        try (GuestRuntimeLease next = GuestRuntimeLease.tryAcquire()) {
            assertNotNull(next);
            first.close(); // A stale callback must not release the next session's sockets.
            assertNull(GuestRuntimeLease.tryAcquire());
        }
    }
}
