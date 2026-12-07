package android.database.sqlite

import android.content.ContentValues
import android.content.Context
import android.database.Cursor

/** Just enough of the SQLite classes for the app code to typecheck on a desktop JVM. They are never run. */
open class SQLiteDatabase {
    interface CursorFactory
    fun execSQL(sql: String) { throw NotImplementedError() }
    fun execSQL(sql: String, bindArgs: Array<Any?>) { throw NotImplementedError() }
    fun insertWithOnConflict(table: String, nullColumnHack: String?, initialValues: ContentValues, conflictAlgorithm: Int): Long = throw NotImplementedError()
    fun update(table: String, values: ContentValues, whereClause: String?, whereArgs: Array<String>?): Int = throw NotImplementedError()
    fun rawQuery(sql: String, selectionArgs: Array<String>?): Cursor = throw NotImplementedError()
    companion object { const val CONFLICT_IGNORE = 4 }
}

abstract class SQLiteOpenHelper(context: Context?, name: String?, factory: SQLiteDatabase.CursorFactory?, version: Int) {
    abstract fun onCreate(db: SQLiteDatabase)
    abstract fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int)
    val writableDatabase: SQLiteDatabase get() = throw NotImplementedError()
    val readableDatabase: SQLiteDatabase get() = throw NotImplementedError()
    fun close() {}
}
