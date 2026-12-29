package ru.dndshare.preview

import android.content.Context
import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.dndshare.client.character.CharacterSheet
import ru.dndshare.client.model.WireJson
import ru.dndshare.data.*

@RunWith(AndroidJUnit4::class)
class PriorSheetReceiptTest {
    @Test fun replayAfterLaterEditUsesHistoryAndKeepsTheCapacitorJournal()=runBlocking {
        val app=InstrumentationRegistry.getInstrumentation().targetContext
        check(app.packageName=="ru.dndshare.preview.smoke")
        val file=File.createTempFile("prior-sheet",".db",app.cacheDir)
        val isolated=object:ContextWrapper(app) {
            override fun getApplicationContext():Context=this
            override fun getDatabasePath(name:String):File {
                require(name=="dndshare-web.db")
                return file
            }
        }
        val prior=AndroidPriorStorage(isolated)
        val key=priorPrefix+"character:7284:hero:queue:android"
        val changes="""[{"op":"set","path":["values","notes"],"value":"Запись игрока"}]"""
        val journal="""{"version":4,"base":{"values":{"notes":"До"}},"queue":[],
            "flight":{"groups":[{"patches":$changes,"metadata":{}}],
            "packet":{"baseVersion":4,"mutationId":"original","patches":$changes,"metadata":[{}]}}}"""
        val reads=mutableListOf<String>()
        val network=Transport { path,method,_ ->
            assertEquals("GET",method)
            reads.add(path)
            when(path) {
                "/api/user/checkAuth" -> Response(200,"""{"auth":true,"user":{"id":7284,"login":"fixture"}}""")
                "/api/char/hero" -> Response(200,WireJson.encodeToString(CharacterSheet("DND5",7284,
                    Json.parseToJsonElement("""{"values":{"notes":"Запись игрока","person_origin":"Проводник"}}""").jsonObject,6)))
                "/api/char/hero/history" -> Response(200,"""{"changes":[
                    {"id":25,"authorUserId":91,"fromVersion":5,"version":6,"mutationId":"other"},
                    {"id":24,"authorUserId":7284,"fromVersion":4,"version":5,"mutationId":"original","patches":$changes,"metadata":[{}]}]}""")
                else -> error(path)
            }
        }
        try {
            SQLiteDatabase.openOrCreateDatabase(file,null).use { db->
                db.execSQL("CREATE TABLE records (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
                db.execSQL("INSERT INTO records VALUES(?,?)",arrayOf(key,journal))
                db.execSQL("INSERT INTO records VALUES(?,?)",arrayOf(key.replace(":7284:",":72840:"),journal))
            }
            repeat(2) { pass ->
                AndroidStorage(app).use { storage ->
                    val client=Client(network,storage,prior=prior)
                    client.account.restore()
                    val recovery=client.workspace(client.account.state.value).recovery
                    val item=recovery.list().single()
                    assertEquals(key,item.key)
                    if(pass==0){
                        assertTrue(item.available)
                        recovery.synchronize(item)
                    } else assertTrue(item.synchronized)
                }
                assertEquals(journal,prior.read(7284).single().value)
            }
            assertEquals(1,reads.count { it.endsWith("/history") })
        } finally { SQLiteDatabase.deleteDatabase(file) }
        Unit
    }
}
