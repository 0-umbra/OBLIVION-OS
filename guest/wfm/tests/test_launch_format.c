#include "launch_format.h"
#include <assert.h>
#include <string.h>
#include <stdio.h>
typedef struct { unsigned char *p; size_t n; } Sample;
static size_t read_sample(void *context, uint32_t offset, void *out, size_t n) {
    Sample *s = context;
    if (offset >= s->n) return 0;
    if (n > s->n - offset) n = s->n - offset;
    memcpy(out, s->p + offset, n);
    return n;
}
static LaunchFormat inspect(unsigned char *p, size_t n) {
    Sample s = {p, n}; return inspect_launch_format(read_sample, &s);
}
int main(void) {
    unsigned char pe[240] = {'M', 'Z', [60] = 64, [64] = 'P', [65] = 'E', [68] = 0x64, [69] = 0x86, [70] = 1,
                             [84] = 112, [86] = 2, [88] = 0xb, [89] = 2};
    LaunchFormat f = inspect(pe, sizeof(pe)); assert(f.kind == LAUNCH_PE && f.runnable && f.machine == 0x8664);
    pe[87] = 0x20;
    assert(!inspect(pe, sizeof(pe)).runnable); // DLL
    pe[87] = 0;
    pe[68] = 0x4c; pe[69] = 1; pe[84] = 96; pe[89] = 1;
    f = inspect(pe, sizeof(pe)); assert(f.kind == LAUNCH_PE && f.runnable && f.machine == 0x14c);
    pe[68] = 0x64; pe[69] = 0xaa; pe[84] = 112; pe[89] = 2;
    f = inspect(pe, sizeof(pe)); assert(f.kind == LAUNCH_PE && !f.runnable && f.machine == 0xaa64);
    assert(inspect(pe, 90).kind == LAUNCH_INVALID);
    assert(inspect(pe, 200).kind == LAUNCH_INVALID); // no complete section table
    pe[63] = 0xff; assert(inspect(pe, sizeof(pe)).kind == LAUNCH_INVALID);
    unsigned char renamed_exe[64] = {127,'E','L','F',2,1,1,[18]=62};
    f = inspect(renamed_exe, sizeof(renamed_exe)); assert(f.kind == LAUNCH_ELF && f.machine == 62);
    renamed_exe[5] = 2; renamed_exe[18] = 0; renamed_exe[19] = 183;
    assert(inspect(renamed_exe, sizeof(renamed_exe)).machine == 183);
    assert(inspect(renamed_exe, 4).kind == LAUNCH_ELF);
    unsigned char zip[] = {'P','K',3,4}; assert(inspect(zip, sizeof(zip)).kind == LAUNCH_ZIP);
    unsigned char tar_xz[] = {0xfd,'7','z','X','Z',0}; assert(inspect(tar_xz, sizeof(tar_xz)).kind == LAUNCH_XZ);
    unsigned char tar[512] = {[257]='u','s','t','a','r'}; assert(inspect(tar, sizeof(tar)).kind == LAUNCH_TAR);
    unsigned char unknown[] = {0x11,0x22}; assert(inspect(unknown, sizeof(unknown)).kind == LAUNCH_DOCUMENT);
    puts("PASS: PE machine and bounds, ELF endian and short header, ZIP, TAR.XZ and TAR signatures");
}
