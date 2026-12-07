package com.oblivion.os

import android.content.Context
import com.oblivion.os.apps.NotesRepository
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class NotesRepositoryTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val database = "notes-test.db"
    @Before fun setup() { context.deleteDatabase(database) }
    @After fun cleanup() { context.deleteDatabase(database) }
    @Test fun createEditReadReopenAndDelete() {
        val repo = NotesRepository(context, database)
        assertTrue(repo.list().isEmpty())
        repo.save(null, "First", "Body")
        val created = repo.list().single()
        repo.save(created.id, "Edited", "Updated")
        repo.close()
        val reopened = NotesRepository(context, database)
        assertEquals("Edited", reopened.list().single().title)
        assertEquals("Updated", reopened.list().single().body)
        reopened.delete(created.id)
        assertTrue(reopened.list().isEmpty())
        reopened.close()
    }
    @Test fun missingNoteIsRejected() {
        val repo = NotesRepository(context, database)
        try { repo.save(42, "Missing", ""); fail("Expected missing note error") } catch (_: IllegalStateException) { }
        try { repo.delete(42); fail("Expected missing note error") } catch (_: IllegalStateException) { }
        repo.close()
    }
}
