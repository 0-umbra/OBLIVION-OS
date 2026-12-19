package com.oblivion.os.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.util.function.BooleanSupplier;

/** Read-only SAF streams may not be seekable. Copy with a fixed buffer and a real byte limit. */
final class WallpaperCopy {
    static final class TooLarge extends IOException {}

    private WallpaperCopy() {}

    static long copy(InputStream source, OutputStream destination, long limit) throws IOException {
        return copy(source, destination, limit, () -> false);
    }

    static long copy(InputStream source, OutputStream destination, long limit, BooleanSupplier cancelled) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        long size = 0;
        int count;
        while (true) {
            if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted())
                throw new InterruptedIOException("Wallpaper import cancelled");
            count = source.read(buffer);
            if (count == -1) break;
            if (count > limit - size) throw new TooLarge();
            destination.write(buffer, 0, count);
            size += count;
        }
        return size;
    }
}
