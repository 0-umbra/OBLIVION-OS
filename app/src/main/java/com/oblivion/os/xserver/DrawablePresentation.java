package com.oblivion.os.xserver;

/** Redirection belongs to the window; retirement only belongs to one drawable allocation. */
final class DrawablePresentation {
    boolean redirected;
    boolean retired;

    DrawablePresentation replacement() {
        DrawablePresentation next = new DrawablePresentation();
        next.redirected = redirected;
        return next;
    }
}
