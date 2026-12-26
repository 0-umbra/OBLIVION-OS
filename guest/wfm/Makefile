# OBLIVION OS build of the MIT-licensed BrunoSX Windows File Manager.
CROSS ?= x86_64-w64-mingw32-
CC = $(CROSS)gcc
WINDRES = $(CROSS)windres
OUT ?= build
CDIO ?= $(OUT)/libcdio.dll
CPPFLAGS = -Iinclude -Iinclude/libcdio -DUNICODE -D_UNICODE -DCOBJMACROS -DWINVER=0x0600
CFLAGS = -O2 -std=c99 -Wall
LDFLAGS = -Wl,--no-insert-timestamp -s
OBJS = $(patsubst src/%.c,$(OUT)/%.o,$(wildcard src/*.c))

all: $(OUT)/oblivion-wfm.exe

$(OUT):
	mkdir -p $@

$(OUT)/%.o: src/%.c | $(OUT)
	$(CC) $(CPPFLAGS) $(CFLAGS) -c $< -o $@

$(OUT)/resource.o: res/resource.rc $(wildcard res/*.ico) res/Application.manifest include/resource.h | $(OUT)
	$(WINDRES) -Iinclude -Ires -i $< -o $@

$(OUT)/oblivion-wfm.exe: $(OBJS) $(OUT)/resource.o $(CDIO)
	$(CC) $(LDFLAGS) -mwindows -o $@ $^ -lcomctl32 -lgdi32 -lole32 -luuid -lshlwapi

$(OUT)/test-file-ops.exe: tests/test_file_ops.c $(OUT)/safe_ops.o $(OUT)/open_document.o $(OUT)/launch_format.o | $(OUT)
	$(CC) $(CPPFLAGS) $(CFLAGS) $(LDFLAGS) -o $@ $^ -lshlwapi -lole32 -lgdi32

.PHONY: all
