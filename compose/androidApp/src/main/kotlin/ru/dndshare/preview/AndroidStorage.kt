package ru.dndshare.preview

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.dndshare.data.ProfileRead
import ru.dndshare.data.ProfileReader
import ru.dndshare.data.LocalChange
import ru.dndshare.data.LocalStore
import ru.dndshare.data.DraftRetention

/** Small chunks keep full sheets and catalogue pages below Android's CursorWindow limit. */
internal class AndroidStorage(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "workspace.db", null, 1), LocalStore, ProfileReader {
    override val draftVault = AndroidDraftVault(this)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE parts (k TEXT NOT NULL, n INTEGER NOT NULL, data BLOB NOT NULL, PRIMARY KEY(k,n))")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) =
        error("Нет миграции базы данных $oldVersion → $newVersion")

    private fun load(db: SQLiteDatabase, key: String): String? =
        db.rawQuery("SELECT data FROM parts WHERE k=? ORDER BY n", arrayOf(key)).use { cursor ->
            if (!cursor.moveToFirst()) return null
            val bytes = ByteArrayOutputStream()
            do { bytes.write(cursor.getBlob(0)) } while (cursor.moveToNext())
            bytes.toString("UTF-8")
        }

    override suspend fun read(key: String) = withContext(Dispatchers.IO) { load(readableDatabase, key) }

    override suspend fun readWithProfile(key:String)=withContext(Dispatchers.IO) {
        val db=readableDatabase
        ProfileRead(load(db,key),load(db,"profile"))
    }

    override suspend fun replace(key: String, expected: String?, value: String?) =
        transaction(listOf(LocalChange(key, expected, value)))

    override suspend fun replacePair(first: LocalChange, second: LocalChange, checks: Map<String,String?>): Boolean {
        require(first.key != second.key)
        return transaction(listOf(first,second)+checks.map { LocalChange(it.key,it.value,it.value) })
    }

    private suspend fun transaction(changes: List<LocalChange>) = withContext(Dispatchers.IO) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (changes.any { load(db, it.key) != it.expected }) return@withContext false
            for ((key, expected, value) in changes) {
                if (expected == value) continue
                db.delete("parts", "k=?", arrayOf(key))
                if (value == null) continue
                val data = value.encodeToByteArray()
                val chunk = 256 * 1024
                for (offset in 0 until data.size.coerceAtLeast(1) step chunk) {
                    db.insertOrThrow("parts", null, ContentValues().apply {
                        put("k", key)
                        put("n", offset / chunk)
                        put("data", data.copyOfRange(offset, minOf(offset + chunk, data.size)))
                    })
                }
            }
            db.setTransactionSuccessful()
            true
        } finally {
            db.endTransaction()
        }
    }

    override suspend fun clear(prefix: String, retention: DraftRetention?) = withContext(Dispatchers.IO) {
        require(prefix.isNotEmpty())
        val db = writableDatabase
        if (retention == null) {
            db.delete("parts", "substr(k,1,length(?))=?", arrayOf(prefix, prefix))
            return@withContext
        }
        db.beginTransaction()
        try {
            if (load(db,"profile") != retention.profile) return@withContext
            db.delete("parts","substr(k,1,length(?))=?",arrayOf(prefix,prefix))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
}
