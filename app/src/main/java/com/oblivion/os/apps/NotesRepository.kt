package com.oblivion.os.apps

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class Note(val id: Long, val title: String, val body: String)

/** Access this repository off the main thread. */
class NotesRepository(context: Context, databaseName: String = "notes.db") : SQLiteOpenHelper(context.applicationContext, databaseName, null, 1) {
    override fun onCreate(db: SQLiteDatabase) { db.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, body TEXT NOT NULL)") }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    fun list(): List<Note> = readableDatabase.query("notes", arrayOf("id", "title", "body"), null, null, null, null, "id DESC").use { cursor ->
        buildList { while (cursor.moveToNext()) add(Note(cursor.getLong(0), cursor.getString(1), cursor.getString(2))) }
    }
    fun save(id: Long?, title: String, body: String) {
        val values = ContentValues().apply { put("title", title); put("body", body) }
        if (id == null) writableDatabase.insertOrThrow("notes", null, values)
        else check(writableDatabase.update("notes", values, "id = ?", arrayOf(id.toString())) == 1) { "Note no longer exists" }
    }
    fun delete(id: Long) { check(writableDatabase.delete("notes", "id = ?", arrayOf(id.toString())) == 1) { "Note no longer exists" } }
}
