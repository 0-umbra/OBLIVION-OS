package com.oblivion.os.xserver;

import static org.junit.Assert.*;
import static com.oblivion.os.xserver.events.Event.BUTTON_PRESS;
import static com.oblivion.os.xserver.events.Event.BUTTON_RELEASE;
import static com.oblivion.os.xserver.events.Event.POINTER_MOTION;

import org.junit.Test;

public class PointerRoutingTest {
    private static final class Node implements PointerRouting.Target<Node, String> {
        Node parent;
        String client;
        int selected, blocked;
        boolean enabled = true;

        Node(Node parent, String client, int selected) {
            this.parent = parent;
            this.client = client;
            this.selected = selected;
        }

        @Override public Node getParent() { return parent; }
        @Override public boolean acceptsPointerEvents() { return enabled; }
        @Override public boolean selectsPointerEvents(int mask, String filter) {
            return (filter == null || filter.equals(client)) && (mask & selected) != 0;
        }
        @Override public boolean blocksPointerEvents(int mask) { return (mask & blocked) != 0; }
    }

    @Test public void releaseOnlyTitleBarReceivesReleaseAfterPointerLeavesIt() {
        Node title = new Node(null, "wine", BUTTON_PRESS | BUTTON_RELEASE);
        Node underneath = new Node(null, "another-client", POINTER_MOTION);
        assertSame(title, PointerRouting.resolve(title, null, null, false, 0, BUTTON_PRESS).window);
        PointerRouting.Delivery<Node> release = PointerRouting.resolve(underneath, title, "wine", false,
                title.selected, BUTTON_RELEASE);
        assertSame(title, release.window);
        assertTrue(release.useGrabMask);
        assertNull(PointerRouting.resolve(underneath, title, "wine", false, title.selected, POINTER_MOTION));
    }

    @Test public void ownerEventsUsesNormalRouteOnlyForGrabbingClient() {
        Node menu = new Node(null, "shell", BUTTON_RELEASE);
        Node start = new Node(menu, "shell", BUTTON_RELEASE);
        assertSame(start, PointerRouting.resolve(start, menu, "shell", true, BUTTON_RELEASE, BUTTON_RELEASE).window);
        Node foreign = new Node(menu, "other", BUTTON_RELEASE);
        PointerRouting.Delivery<Node> result = PointerRouting.resolve(foreign, menu, "shell", true, BUTTON_RELEASE, BUTTON_RELEASE);
        assertSame(menu, result.window);
        assertTrue(result.useGrabMask);
    }

    @Test public void propagationDoesNotDependOnMotionSubscription() {
        Node parent = new Node(null, "wine", BUTTON_RELEASE);
        Node child = new Node(parent, "wine", POINTER_MOTION);
        assertSame(parent, PointerRouting.resolve(child, null, null, false, 0, BUTTON_RELEASE).window);
        child.blocked = BUTTON_RELEASE;
        assertNull(PointerRouting.resolve(child, null, null, false, 0, BUTTON_RELEASE));
    }
}
