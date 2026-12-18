package com.oblivion.os.xserver;

/** Core X pointer delivery. A grab filters by client, not just by the window's combined mask. */
final class PointerRouting {
    interface Target<T, C> {
        T getParent();
        boolean acceptsPointerEvents();
        boolean selectsPointerEvents(int mask, C client);
        boolean blocksPointerEvents(int mask);
    }

    static final class Delivery<T> {
        final T window;
        final boolean useGrabMask;

        Delivery(T window, boolean useGrabMask) {
            this.window = window;
            this.useGrabMask = useGrabMask;
        }
    }

    private PointerRouting() {}

    static <T extends Target<T, C>, C> Delivery<T> resolve(T point, T grab, C grabClient,
            boolean ownerEvents, int grabMask, int eventMask) {
        if (grab == null || ownerEvents) {
            for (T target = point; target != null; target = target.getParent()) {
                if (target.acceptsPointerEvents() && target.selectsPointerEvents(eventMask, null)) {
                    if (grabClient == null || target.selectsPointerEvents(eventMask, grabClient)) return new Delivery<>(target, false);
                    break; // Normal delivery would stop at a window owned by another client.
                }
                if (target.blocksPointerEvents(eventMask)) break;
            }
        }
        return grab != null && grab.acceptsPointerEvents() && (grabMask & eventMask) != 0
                ? new Delivery<>(grab, true) : null;
    }
}
