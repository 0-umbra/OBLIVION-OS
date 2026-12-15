package com.oblivion.os.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

public class ElfHelperTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void inspectsArchitectureAndInterpreterWithoutExecutingFile() throws Exception {
        String interpreter = "/rootfs/usr/lib/ld-linux-aarch64.so.1";
        byte[] interpreterBytes = (interpreter + "\0").getBytes(StandardCharsets.UTF_8);
        byte[] elf = new byte[120 + interpreterBytes.length];
        ByteBuffer header = ByteBuffer.wrap(elf).order(ByteOrder.LITTLE_ENDIAN);
        header.put(0, (byte)0x7f);
        header.put(1, (byte)'E');
        header.put(2, (byte)'L');
        header.put(3, (byte)'F');
        header.put(4, (byte)2); // ELF64
        header.put(5, (byte)1); // little endian
        header.putShort(18, (short)183); // AArch64
        header.putLong(32, 64); // program-header offset
        header.putShort(54, (short)56);
        header.putShort(56, (short)1);
        header.putInt(64, 3); // PT_INTERP
        header.putLong(72, 120); // p_offset
        header.putLong(96, interpreterBytes.length); // p_filesz
        System.arraycopy(interpreterBytes, 0, elf, 120, interpreterBytes.length);

        File file = temporaryFolder.newFile("box64");
        try (FileOutputStream output = new FileOutputStream(file)) {
            output.write(elf);
        }

        ElfHelper.ElfInfo info = ElfHelper.inspect(file);

        assertNotNull(info);
        assertEquals("AArch64", info.architecture());
        assertEquals(interpreter, info.interpreter);
        assertEquals("ELF64; architecture=AArch64; interpreter=" + interpreter, info.toString());
    }
}
