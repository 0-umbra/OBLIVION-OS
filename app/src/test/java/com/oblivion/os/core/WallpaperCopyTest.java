package com.oblivion.os.core;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.io.InterruptedIOException;

import static org.junit.Assert.*;

public class WallpaperCopyTest {
    @Test public void streamsAnUnknownLengthDocumentAtTheLimit() throws Exception {
        byte[] data = new byte[139_000];
        for (int i = 0; i < data.length; i++) data[i] = (byte)i;
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertEquals(data.length, WallpaperCopy.copy(new ByteArrayInputStream(data), output, data.length));
        assertArrayEquals(data, output.toByteArray());
    }

    @Test public void checksByteBudgetBeforeWritingTheBlock() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try {
            WallpaperCopy.copy(new ByteArrayInputStream(new byte[65_538]), output, 65_537);
            fail("A copied document must never exceed its byte budget");
        }
        catch (WallpaperCopy.TooLarge expected) { assertEquals(65_536, output.size()); }
    }
    @Test public void unreadableAndCancelledSourcesDoNotWrite() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        InputStream missing = new InputStream() {
            @Override public int read() throws FileNotFoundException { throw new FileNotFoundException(); }
        };
        assertThrows(FileNotFoundException.class, () -> WallpaperCopy.copy(missing, output, 128));
        assertThrows(InterruptedIOException.class, () -> WallpaperCopy.copy(
                new ByteArrayInputStream(new byte[10]), output, 128, () -> true));
        assertEquals(0, output.size());
    }
}
