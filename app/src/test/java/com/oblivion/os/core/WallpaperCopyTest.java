package com.oblivion.os.core;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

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
}
