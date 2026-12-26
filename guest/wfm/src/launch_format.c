#include "launch_format.h"
#include <string.h>

static uint16_t le16(const unsigned char *p) { return (uint16_t)(p[0] | p[1] << 8); }
static uint32_t le32(const unsigned char *p) { return le16(p) | (uint32_t)le16(p + 2) << 16; }

/* Inspect only a small bounded prefix and the COFF/optional header. Never decompress or load. */
LaunchFormat inspect_launch_format(LaunchRead read, void *source) {
    unsigned char h[512];
    size_t n = read(source, 0, h, sizeof(h));
    if (n >= 4 && !memcmp(h, "\177ELF", 4)) {
        int valid = n >= 20 && (h[4] == 1 || h[4] == 2) && (h[5] == 1 || h[5] == 2);
        return (LaunchFormat){ LAUNCH_ELF, valid ? (h[5] == 1 ? le16(h + 18) : (h[18] << 8 | h[19])) : 0, 0 };
    }
    if (n >= 2 && !memcmp(h, "MZ", 2)) {
        if (n < 64) return (LaunchFormat){LAUNCH_INVALID, 0, 0};
        uint32_t offset = le32(h + 60);
        unsigned char pe[26], last;
        if (offset < 64 || offset > 16 * 1024 * 1024 || read(source, offset, pe, sizeof(pe)) != sizeof(pe) ||
                memcmp(pe, "PE\0\0", 4)) return (LaunchFormat){LAUNCH_INVALID, 0, 0};
        uint16_t machine = le16(pe + 4), flags = le16(pe + 22), optional = le16(pe + 20);
        uint16_t magic = le16(pe + 24), sections = le16(pe + 6);
        if (!sections || sections > 96 || optional < (magic == 0x20b ? 112 : 96) || (magic != 0x10b && magic != 0x20b) ||
                read(source, offset + 24 + optional + sections * 40 - 1, &last, 1) != 1)
            return (LaunchFormat){LAUNCH_INVALID, machine, 0};
        return (LaunchFormat){LAUNCH_PE, machine, (flags & 0x0002) && !(flags & 0x3000) &&
                ((machine == 0x8664 && magic == 0x20b) || (machine == 0x014c && magic == 0x10b))};
    }
    if (n >= 6 && !memcmp(h, "\xfd" "7zXZ\0", 6)) return (LaunchFormat){LAUNCH_XZ, 0, 0};
    if (n >= 4 && !memcmp(h, "PK", 2) && ((h[2] == 3 && h[3] == 4) || (h[2] == 5 && h[3] == 6) ||
            (h[2] == 7 && h[3] == 8))) return (LaunchFormat){LAUNCH_ZIP, 0, 0};
    if (n >= 262 && !memcmp(h + 257, "ustar", 5)) return (LaunchFormat){LAUNCH_TAR, 0, 0};
    if (n >= 3 && !memcmp(h, "\x1f\x8b\x08", 3)) return (LaunchFormat){LAUNCH_GZIP, 0, 0};
    if (n >= 76 && !memcmp(h, "\x4c\0\0\0\x01\x14\x02\0\0\0\0\0\xc0\0\0\0\0\0\0\x46", 20))
        return (LaunchFormat){LAUNCH_LINK, 0, 0};
    if (n >= 8 && !memcmp(h, "\xd0\xcf\x11\xe0\xa1\xb1\x1a\xe1", 8)) return (LaunchFormat){LAUNCH_COMPOUND, 0, 0};
    return (LaunchFormat){LAUNCH_DOCUMENT, 0, 0};
}
