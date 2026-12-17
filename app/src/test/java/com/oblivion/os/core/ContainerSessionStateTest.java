package com.oblivion.os.core;

import org.junit.Test;

import static com.oblivion.os.core.ContainerSessionState.LauncherExit.*;
import static org.junit.Assert.*;

public class ContainerSessionStateTest {
    @Test public void closingBeforeStartupIgnoresLateMapAndExit() {
        ContainerSessionState session = new ContainerSessionState();
        assertTrue(session.isStarting());
        assertTrue(session.beginClose());
        assertFalse(session.beginClose());
        assertFalse(session.markWindowMapped());
        assertEquals(IGNORE, session.onLauncherExit(139));
    }

    @Test public void startupExitDoesNotLookLikeNormalClientExit() {
        ContainerSessionState session = new ContainerSessionState();
        assertEquals(REPORT_FAILURE, session.onLauncherExit(0));
        assertEquals(REPORT_FAILURE, session.onLauncherExit(1));
        assertTrue(session.markWindowMapped());
        assertFalse(session.markWindowMapped());
        assertFalse(session.isStarting());
        assertEquals(WAIT_FOR_WINE, session.onLauncherExit(0));
        assertEquals(REPORT_FAILURE, session.onLauncherExit(139));
    }

    @Test public void aPreviousSessionCannotCloseTheNextOne() {
        ContainerSessionState old = new ContainerSessionState();
        assertTrue(old.markWindowMapped());
        assertTrue(old.beginClose());
        ContainerSessionState next = new ContainerSessionState();
        assertEquals(IGNORE, old.onLauncherExit(0));
        assertFalse(old.beginClose());
        assertTrue(next.isStarting());
        assertTrue(next.markWindowMapped());
    }
}
