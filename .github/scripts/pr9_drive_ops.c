/* Win32 I/O through the saved F: mapping; only this unique test fixture. */
#include <windows.h>
#include <stdio.h>
#include <string.h>

int main(void) {
    static const char fixture[] = "OBLIVION F: mapped drive\r\n\0binary\377";
    const char *before = "F:\\pr9-disposable-mapped-source.bin";
    const char *after = "F:\\pr9-disposable-mapped-moved.bin";
    FILE *report = fopen("C:\\windows\\pr9-mapped-drive.txt", "wb");
    if (!report) return 2;
    const char *stage = "create";
    HANDLE file = CreateFileA(before, GENERIC_WRITE, 0, NULL, CREATE_NEW, FILE_ATTRIBUTE_NORMAL, NULL);
    if (file == INVALID_HANDLE_VALUE) goto fail;
    DWORD bytes;
    stage = "write";
    if (!WriteFile(file, fixture, sizeof fixture, &bytes, NULL) || bytes != sizeof fixture) {
        CloseHandle(file);
        goto fail;
    }
    CloseHandle(file);
    stage = "move";
    if (!MoveFileA(before, after) || GetFileAttributesA(before) != INVALID_FILE_ATTRIBUTES) goto fail;
    stage = "read";
    file = CreateFileA(after, GENERIC_READ, FILE_SHARE_READ, NULL, OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, NULL);
    if (file == INVALID_HANDLE_VALUE) goto fail;
    char readback[sizeof fixture + 1];
    BOOL ok = ReadFile(file, readback, sizeof readback, &bytes, NULL);
    CloseHandle(file);
    if (!ok || bytes != sizeof fixture || memcmp(readback, fixture, sizeof fixture)) goto fail;
    stage = "delete";
    if (!DeleteFileA(after) || GetFileAttributesA(after) != INVALID_FILE_ATTRIBUTES) goto fail;
    fputs("PASS F write move read delete\n", report);
    fclose(report);
    return 0;
fail:
    fprintf(report, "FAIL F %s (Win32 error %lu)\n", stage, (unsigned long)GetLastError());
    fclose(report);
    return 1;
}
