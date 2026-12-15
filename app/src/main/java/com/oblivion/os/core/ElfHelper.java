package com.oblivion.os.core;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

public abstract class ElfHelper {
    private static final byte ELF_CLASS_32 = 1;
    private static final byte ELF_CLASS_64 = 2;
    private static final byte ELF_DATA_LITTLE_ENDIAN = 1;
    private static final int PT_INTERP = 3;

    public static final class ElfInfo {
        public final int elfClass;
        public final int machine;
        public final String interpreter;

        private ElfInfo(int elfClass, int machine, String interpreter) {
            this.elfClass = elfClass;
            this.machine = machine;
            this.interpreter = interpreter;
        }

        public String architecture() {
            switch (machine) {
                case 3: return "x86";
                case 40: return "ARM";
                case 62: return "x86-64";
                case 183: return "AArch64";
                default: return "machine-" + machine;
            }
        }

        @Override
        public String toString() {
            return "ELF" + (elfClass == ELF_CLASS_64 ? "64" : "32")
                    + "; architecture=" + architecture()
                    + "; interpreter=" + (interpreter != null ? interpreter : "none");
        }
    }

    private static int getEIClass(File binFile) {
        try (InputStream inStream = new FileInputStream(binFile)) {
            byte[] header = new byte[52];
            int count = inStream.read(header);
            if (count >= 20 && isElf(header)) return header[4];
        }
        catch (IOException ignored) {}
        return 0;
    }

    public static boolean is32Bit(File binFile) {
        return getEIClass(binFile) == ELF_CLASS_32;
    }

    public static boolean is64Bit(File binFile) {
        return getEIClass(binFile) == ELF_CLASS_64;
    }

    /** Reads only the ELF header and PT_INTERP; it never executes or modifies the file. */
    public static ElfInfo inspect(File file) {
        if (file == null || !file.isFile() || !file.canRead()) return null;
        try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
            byte[] identification = new byte[64];
            if (input.read(identification) < 52 || !isElf(identification)) return null;

            int elfClass = identification[4] & 0xff;
            boolean littleEndian = (identification[5] & 0xff) == ELF_DATA_LITTLE_ENDIAN;
            if (elfClass != ELF_CLASS_32 && elfClass != ELF_CLASS_64) return null;

            int machine = (int)readNumber(identification, 18, 2, littleEndian);
            long programHeaderOffset = readNumber(identification, elfClass == ELF_CLASS_64 ? 32 : 28,
                    elfClass == ELF_CLASS_64 ? 8 : 4, littleEndian);
            int programHeaderEntrySize = (int)readNumber(identification,
                    elfClass == ELF_CLASS_64 ? 54 : 42, 2, littleEndian);
            int programHeaderCount = (int)readNumber(identification,
                    elfClass == ELF_CLASS_64 ? 56 : 44, 2, littleEndian);
            String interpreter = null;

            if (programHeaderOffset >= 0 && programHeaderEntrySize > 0 && programHeaderCount >= 0
                    && programHeaderOffset + (long)programHeaderEntrySize * programHeaderCount <= input.length()) {
                byte[] programHeader = new byte[programHeaderEntrySize];
                for (int index = 0; index < programHeaderCount; index++) {
                    input.seek(programHeaderOffset + (long)index * programHeaderEntrySize);
                    input.readFully(programHeader);
                    int type = (int)readNumber(programHeader, 0, 4, littleEndian);
                    if (type != PT_INTERP) continue;
                    long offset = readNumber(programHeader, elfClass == ELF_CLASS_64 ? 8 : 4,
                            elfClass == ELF_CLASS_64 ? 8 : 4, littleEndian);
                    long size = readNumber(programHeader, elfClass == ELF_CLASS_64 ? 32 : 16,
                            elfClass == ELF_CLASS_64 ? 8 : 4, littleEndian);
                    if (offset >= 0 && size > 0 && size <= 4096 && offset + size <= input.length()) {
                        byte[] value = new byte[(int)size];
                        input.seek(offset);
                        input.readFully(value);
                        int length = 0;
                        while (length < value.length && value[length] != 0) length++;
                        interpreter = new String(value, 0, length, StandardCharsets.UTF_8);
                    }
                    break;
                }
            }
            return new ElfInfo(elfClass, machine, interpreter);
        }
        catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    private static boolean isElf(byte[] header) {
        return header.length >= 20 && header[0] == 0x7f && header[1] == 'E'
                && header[2] == 'L' && header[3] == 'F';
    }

    private static long readNumber(byte[] data, int offset, int length, boolean littleEndian) {
        if (offset < 0 || length < 1 || length > 8 || offset + length > data.length) return -1;
        long value = 0;
        for (int index = 0; index < length; index++) {
            int source = littleEndian ? offset + index : offset + length - 1 - index;
            value |= (long)(data[source] & 0xff) << (index * 8);
        }
        return value;
    }
}
