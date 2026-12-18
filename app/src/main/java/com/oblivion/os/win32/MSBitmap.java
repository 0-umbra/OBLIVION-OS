package com.oblivion.os.win32;

import android.graphics.Bitmap;
import android.graphics.Color;

import com.oblivion.os.core.FileUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public abstract class MSBitmap {
    public static Bitmap decodeBuffer(int width, int height, int bitCount, ByteBuffer data) {
        if (width == 0 || height == 0) return null;
        byte r, g, b, a;
        int i, j, x, y, line;

        boolean invertY = true;
        if (height < 0) {
            height *= -1;
            invertY = false;
        }

        ByteBuffer pixels = ByteBuffer.allocate(width * height * 4);

        if (bitCount == 32) {
            for (y = height - 1, i = data.position(); y >= 0; y--) {
                line = invertY ? y : height - 1 - y;

                for (x = 0; x < width; x++) {
                    b = data.get(i++);
                    g = data.get(i++);
                    r = data.get(i++);
                    a = data.get(i++);

                    j = line * width * 4 + x * 4;
                    pixels.put(j+2, b);
                    pixels.put(j+1, g);
                    pixels.put(j+0, r);
                    pixels.put(j+3, a);
                }

                i += width % 4;
            }
        }
        else if (bitCount == 24) {
            for (y = height - 1, i = data.position(); y >= 0; y--) {
                line = invertY ? y : height - 1 - y;

                for (x = 0; x < width; x++) {
                    b = data.get(i++);
                    g = data.get(i++);
                    r = data.get(i++);

                    j = line * width * 4 + x * 4;
                    pixels.put(j+2, b);
                    pixels.put(j+1, g);
                    pixels.put(j+0, r);
                    pixels.put(j+3, (byte)255);
                }

                i += width % 4;
            }
        }
        else if (bitCount <= 8) {
            final int colorTableOffset = data.position();
            final int colorTableSize = (int)(Math.pow(2, bitCount) * 4);
            int colorIndex;

            for (y = height - 1, i = data.position() + colorTableSize; y >= 0; y--) {
                line = invertY ? y : height - 1 - y;

                for (x = 0; x < width; x++) {
                    colorIndex = Byte.toUnsignedInt(data.get(i++)) * 4;

                    b = data.get(colorTableOffset + colorIndex + 0);
                    g = data.get(colorTableOffset + colorIndex + 1);
                    r = data.get(colorTableOffset + colorIndex + 2);

                    j = line * width * 4 + x * 4;
                    pixels.put(j+2, b);
                    pixels.put(j+1, g);
                    pixels.put(j+0, r);
                    pixels.put(j+3, (byte)255);
                }

                i += width % 4;
            }
        }

        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.copyPixelsFromBuffer(pixels);
        return bitmap;
    }

    public static Bitmap decodeFile(File bmpFile) {
        if (!bmpFile.isFile()) return null;
        byte[] bytes = FileUtils.read(bmpFile);
        if (bytes == null) return null;

        ByteBuffer data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if (data.getShort() != 0x4d42) return null;

        int fileSize = data.getInt();
        if (fileSize > bmpFile.length()) return null;

        data.getInt();
        int dataOffset = data.getInt();
        int infoHeaderSize = data.getInt();
        int width = data.getInt();
        int height = data.getInt();
        short planes = data.getShort();
        short bitCount = data.getShort();
        int compression = data.getInt();
        int imageSize = data.getInt();
        int hr = data.getInt();
        int vr = data.getInt();
        int colorsUsed = data.getInt();
        int colorsImportant = data.getInt();

        return decodeBuffer(width, height, bitCount, data);
    }

    public static boolean create(Bitmap bitmap, File outputFile) {
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();

        int stride = (3 * width + 3) & ~3;
        int imageSize = height * stride;
        ByteBuffer header = ByteBuffer.allocate(54).order(ByteOrder.LITTLE_ENDIAN);
        header.putShort((short)0x4d42);
        header.putInt(54 + imageSize).putInt(0).putInt(54);
        header.putInt(40).putInt(width).putInt(height).putShort((short)1).putShort((short)24);
        header.putInt(0).putInt(imageSize);
        android.util.AtomicFile output = new android.util.AtomicFile(outputFile);
        FileOutputStream stream = null;
        try {
            stream = output.startWrite();
            stream.write(header.array());
            int[] pixels = new int[width];
            byte[] row = new byte[stride];
            for (int y = height - 1; y >= 0; y--) {
                bitmap.getPixels(pixels, 0, width, 0, y, width, 1);
                for (int x = 0, b = 0; x < width; x++) {
                    int pixel = pixels[x];
                    row[b++] = (byte)Color.blue(pixel);
                    row[b++] = (byte)Color.green(pixel);
                    row[b++] = (byte)Color.red(pixel);
                }
                stream.write(row);
            }
            output.finishWrite(stream);
            return true;
        }
        catch (IOException e) {
            output.failWrite(stream);
            return false;
        }
    }
}
