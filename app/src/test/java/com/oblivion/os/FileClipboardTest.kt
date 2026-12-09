package com.oblivion.os

import android.net.Uri
import android.provider.DocumentsContract
import com.oblivion.os.viewmodel.FileClipboard
import com.oblivion.os.viewmodel.FileEntry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FileClipboardTest {
    @Test fun providerFlagsAndDestinationGateOperations() {
        val file = FileEntry(Uri.parse("content://one/tree/root/document/file"), "a.txt", false, 3, "text/plain", flags = DocumentsContract.Document.FLAG_SUPPORTS_COPY)
        val parent = Uri.parse("content://one/tree/root/document/root")
        val copy = FileClipboard(file, parent, false)
        assertTrue(copy.supportsTarget(parent, true))
        assertFalse(copy.supportsTarget(parent, false))
        assertFalse(copy.supportsTarget(Uri.parse("content://other/tree/root"), true))
        assertFalse(FileClipboard(file, parent, true).supportsTarget(parent, true))
        // Folder operations are gated by the provider's own capability flags, not by a blanket folder rule.
        val unflaggedDirectory = file.copy(folder = true, flags = 0)
        assertFalse(FileClipboard(unflaggedDirectory, parent, false).supportsTarget(parent, true))
        val flaggedDirectory = file.copy(folder = true)
        assertTrue(FileClipboard(flaggedDirectory, parent, false).supportsTarget(parent, true))
    }
}
