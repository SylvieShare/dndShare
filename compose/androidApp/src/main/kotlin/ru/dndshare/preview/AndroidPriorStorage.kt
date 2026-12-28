package ru.dndshare.preview

import android.content.Context
import java.security.MessageDigest
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import kotlinx.coroutines.*
import ru.dndshare.data.*

/** Only the existing same-package Capacitor database is eligible. No paths from files or intents. */
internal class AndroidPriorStorage(context: Context) : PriorStorage {
    private val file = context.applicationContext.getDatabasePath("dndshare-web.db")

    override suspend fun read(account: Long): List<PriorRecord> = withContext(Dispatchers.IO) {
        if (!file.isFile) return@withContext emptyList()
        val rows = mutableListOf<PriorRecord>()
        try {
            SQLiteDatabase.openDatabase(file.path,null,SQLiteDatabase.OPEN_READONLY).use { db ->
                var bytes = 0L
                for (prefix in priorPrefixes(account)) {
                    // Avoid Android CursorWindow truncation by copying bounded BLOB slices.
                    val sql = "SELECT key,length(CAST(value AS BLOB)) FROM records " +
                        "WHERE key>=? AND key<? ORDER BY key LIMIT 101"
                    db.rawQuery(sql,arrayOf(prefix,prefix + "\uffff")).use { cursor ->
                        while (cursor.moveToNext()) {
                            ensureActive()
                            val key = cursor.getString(0)
                            if (!key.startsWith(prefix)) continue
                            val size = cursor.getLong(1)
                            bytes += size
                            if (size !in 1..12L*1024*1024 || bytes > 32L*1024*1024 || rows.size == 100)
                                throw Problem(413,"Очередь слишком большая для переноса за один раз.")
                            val out = ByteArray(size.toInt())
                            var offset = 0
                            while (offset < out.size) {
                                ensureActive()
                                db.rawQuery("SELECT substr(CAST(value AS BLOB),?,131072) FROM records WHERE key=?",
                                    arrayOf((offset+1).toString(),key)).use { part ->
                                    if (!part.moveToFirst()) throw Problem(409,"Исходная очередь изменилась.")
                                    val data = part.getBlob(0)
                                    if (data.isEmpty() || data.size > out.size - offset) throw Problem(409,"Исходная очередь изменилась.")
                                    data.copyInto(out,offset)
                                    offset += data.size
                                }
                            }
                            rows += PriorRecord(key,out.decodeToString(throwOnInvalidSequence=true),
                                MessageDigest.getInstance("SHA-256").digest(out).toHexString())
                        }
                    }
                }
            }
        } catch (_: SQLiteException) { throw Problem(400,"Не удалось открыть журнал прежнего клиента.") }
        rows
    }
}
