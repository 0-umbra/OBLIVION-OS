package com.oblivion.os.core;

import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import java.io.File;
import java.nio.file.Files;
import static org.junit.Assert.*;

public class GuestLaunchFormatTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private GuestLaunchFormat inspect(String name, byte[] content) throws Exception {
        File file = tmp.newFile(name);
        Files.write(file.toPath(), content);
        GuestLaunchFormat result = GuestLaunchFormat.inspect(file);
        assertArrayEquals(content, Files.readAllBytes(file.toPath()));
        return result;
    }

    @Test public void detectsElfAndArchivesBeforeConsideringExtension() throws Exception {
        byte[] elf = new byte[64];
        System.arraycopy(new byte[]{127,'E','L','F',2,1,1}, 0, elf, 0, 7);
        elf[18] = 62;
        GuestLaunchFormat renamed = inspect("program.exe", elf);
        assertEquals(GuestLaunchFormat.Kind.ELF, renamed.kind);
        assertEquals("x86-64", renamed.architecture());
        assertTrue(renamed.blocksOpen("exe"));
        assertTrue(inspect("blender", elf).blocksOpen(""));
        GuestLaunchFormat xz = inspect("archive.bin", new byte[]{(byte)0xfd,'7','z','X','Z',0});
        assertEquals(GuestLaunchFormat.Kind.XZ, xz.kind);
        assertTrue(xz.blocksOpen("bin"));
        GuestLaunchFormat zip = inspect("archive.exe", new byte[]{'P','K',3,4});
        assertTrue(zip.blocksOpen("exe"));
        assertFalse(zip.blocksOpen("docx"));
    }

    @Test public void validatesPeHeadersAndMachineAndPreservesDocumentRouting() throws Exception {
        byte[] pe = new byte[240];
        pe[0]='M'; pe[1]='Z'; pe[60]=64; pe[64]='P'; pe[65]='E'; pe[68]=0x64; pe[69]=(byte)0x86;
        pe[70]=1; pe[84]=112; pe[86]=2; pe[88]=0xb; pe[89]=2;
        assertFalse(inspect("win.bin", pe).blocksOpen("bin"));
        pe[87]=0x20;
        assertTrue(inspect("library.exe", pe).blocksOpen("exe"));
        pe[87]=0;
        pe[68]=0x4c; pe[69]=1; pe[84]=96; pe[89]=1;
        assertFalse(inspect("win32.exe", pe).blocksOpen("exe"));
        pe[68]=0x64; pe[69]=(byte)0xaa; pe[84]=112; pe[89]=2;
        GuestLaunchFormat arm = inspect("arm64.exe", pe);
        assertEquals("ARM64", arm.architecture());
        assertTrue(arm.blocksOpen("exe"));
        assertTrue(inspect("bad.exe", new byte[]{'M','Z'}).blocksOpen("exe"));
        assertTrue(inspect("fake.exe", new byte[]{1,2,3}).blocksOpen("exe"));
        assertFalse(inspect("file.txt", new byte[]{1,2,3}).blocksOpen("txt"));
    }
}
