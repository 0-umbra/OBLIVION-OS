#ifndef OBLIVION_LAUNCH_FORMAT_H
#define OBLIVION_LAUNCH_FORMAT_H
#include <stddef.h>
#include <stdint.h>
typedef enum { LAUNCH_DOCUMENT, LAUNCH_PE, LAUNCH_ELF, LAUNCH_ZIP, LAUNCH_XZ,
               LAUNCH_TAR, LAUNCH_GZIP, LAUNCH_LINK, LAUNCH_COMPOUND, LAUNCH_INVALID } LaunchKind;
typedef struct { LaunchKind kind; uint16_t machine; int runnable; } LaunchFormat;
typedef size_t (*LaunchRead)(void *, uint32_t, void *, size_t);
LaunchFormat inspect_launch_format(LaunchRead read, void *source);
#endif
