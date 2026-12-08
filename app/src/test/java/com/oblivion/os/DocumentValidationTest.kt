package com.oblivion.os

import com.oblivion.os.viewmodel.validDocumentName
import com.oblivion.os.apps.fileKind
import org.junit.Assert.*
import org.junit.Test

class DocumentValidationTest {
    @Test fun identifiesInstallersWithoutClaimingSupport() {
        assertEquals("Android APK", fileKind("INSTALLER.APK", false))
        assertEquals("Windows installer (not supported)", fileKind("setup.exe", false))
        assertEquals("Folder", fileKind("setup.exe", true))
    }
    @Test fun rejectInvalidNames() {
        assertFalse(validDocumentName(""))
        assertFalse(validDocumentName(".."))
        assertFalse(validDocumentName("folder/name"))
        assertFalse(validDocumentName("bad\u0000name"))
        assertTrue(validDocumentName("Project files"))
    }
}
