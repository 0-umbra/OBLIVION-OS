package com.oblivion.os.core;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.Locale;
import java.util.Set;

/** Android file-browser preflight. The guest File Manager independently enforces the same routing. */
public final class GuestLaunchFormat {
    public enum Kind { DOCUMENT, PE, ELF, ZIP, XZ, TAR, GZIP, LINK, COMPOUND, INVALID }
    private static final Set<String> ZIP_DOCUMENTS = new java.util.HashSet<>(java.util.Arrays.asList(
            "docx", "docm", "xlsx", "xlsm", "pptx", "pptm", "odt", "ods", "odp", "epub", "xps", "oxps"));
    public final Kind kind;
    public final int machine;
    private final boolean runnable;

    private GuestLaunchFormat(Kind kind, int machine, boolean runnable) {
        this.kind = kind;
        this.machine = machine;
        this.runnable = runnable;
    }

    private static GuestLaunchFormat as(Kind kind) { return new GuestLaunchFormat(kind, 0, false); }

    private static int u(byte[] b, int i) { return b[i] & 255; }
    private static int le16(byte[] b, int i) { return u(b, i) | u(b, i + 1) << 8; }
    private static boolean matches(byte[] b, int n, int o, int... pattern) {
        if (n < o + pattern.length) return false;
        for (int i = 0; i < pattern.length; i++) if (u(b, o + i) != pattern[i]) return false;
        return true;
    }

    public static GuestLaunchFormat inspect(File file) {
        if (!file.isFile()) return as(Kind.INVALID);
        try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
            byte[] h = new byte[(int)Math.min(input.length(), 512)];
            input.readFully(h);
            int n = h.length;
            if (matches(h, n, 0, 127, 'E', 'L', 'F')) {
                int id = n >= 20 && (h[4] == 1 || h[4] == 2) && (h[5] == 1 || h[5] == 2)
                        ? (h[5] == 1 ? le16(h, 18) : u(h, 18) << 8 | u(h, 19)) : 0;
                return new GuestLaunchFormat(Kind.ELF, id, false);
            }
            if (matches(h, n, 0, 'M', 'Z')) {
                if (n < 64) return as(Kind.INVALID);
                long offset = le16(h, 60) | (long)le16(h, 62) << 16;
                if (offset < 64 || offset > 16 * 1024 * 1024 || offset + 26 > input.length()) return as(Kind.INVALID);
                byte[] pe = new byte[26];
                input.seek(offset);
                input.readFully(pe);
                if (!matches(pe, pe.length, 0, 'P', 'E', 0, 0)) return as(Kind.INVALID);
                int id = le16(pe, 4), optional = le16(pe, 20), flags = le16(pe, 22), magic = le16(pe, 24);
                int sections = le16(pe, 6);
                if (sections < 1 || sections > 96 || optional < (magic == 0x20b ? 112 : 96) || (magic != 0x10b && magic != 0x20b)
                        || offset + 24 + optional + sections * 40 > input.length()) return as(Kind.INVALID);
                return new GuestLaunchFormat(Kind.PE, id, (flags & 2) != 0 && (flags & 0x3000) == 0 &&
                        ((id == 0x8664 && magic == 0x20b) || (id == 0x14c && magic == 0x10b)));
            }
            if (matches(h, n, 0, 0xfd, '7', 'z', 'X', 'Z', 0)) return as(Kind.XZ);
            if (matches(h, n, 0, 'P', 'K', 3, 4) || matches(h, n, 0, 'P', 'K', 5, 6)
                    || matches(h, n, 0, 'P', 'K', 7, 8)) return as(Kind.ZIP);
            if (matches(h, n, 257, 'u', 's', 't', 'a', 'r')) return as(Kind.TAR);
            if (matches(h, n, 0, 0x1f, 0x8b, 8)) return as(Kind.GZIP);
            if (n >= 76 && matches(h, n, 0, 0x4c,0,0,0,1,0x14,2,0,0,0,0,0,0xc0,0,0,0,0,0,0,0x46)) return as(Kind.LINK);
            if (matches(h, n, 0, 0xd0,0xcf,0x11,0xe0,0xa1,0xb1,0x1a,0xe1)) return as(Kind.COMPOUND);
            return as(Kind.DOCUMENT);
        }
        catch (IOException | SecurityException e) { return as(Kind.INVALID); }
    }

    public boolean blocksOpen(String extension) {
        String ext = extension.toLowerCase(Locale.ROOT);
        switch (kind) {
            case PE: return !runnable;
            case ELF: case INVALID: case XZ: case TAR: case GZIP: return true;
            case ZIP: return !ZIP_DOCUMENTS.contains(ext);
            case LINK: return !ext.equals("lnk");
            default: return ext.equals("exe") || ext.equals("com") || ext.equals("lnk") ||
                    (ext.equals("msi") && kind != Kind.COMPOUND) ||
                    ((ext.equals("bat") || ext.equals("cmd")) && kind != Kind.DOCUMENT);
        }
    }

    public String architecture() {
        if (kind == Kind.ELF) {
            switch (machine) {
                case 3: return "x86"; case 40: return "ARM"; case 62: return "x86-64";
                case 183: return "ARM64"; case 243: return "RISC-V"; default: return "unknown architecture";
            }
        }
        switch (machine) {
            case 0x14c: return "x86"; case 0x8664: return "x64"; case 0xaa64: return "ARM64";
            case 0xa641: return "ARM64EC"; case 0xa64e: return "ARM64X"; case 0x1c4: return "ARM";
            default: return "unknown architecture";
        }
    }
}
