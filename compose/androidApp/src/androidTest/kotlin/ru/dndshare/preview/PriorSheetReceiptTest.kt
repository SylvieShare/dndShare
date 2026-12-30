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
    private fun priorFile(app:Context,file:File):AndroidPriorStorage {
        val isolated=object:ContextWrapper(app) {
            override fun getApplicationContext():Context=this
            override fun getDatabasePath(name:String):File {
                require(name=="dndshare-web.db")
                return file
            }
        }
        return AndroidPriorStorage(isolated)
    }

    @Test fun redRollUsesOriginalPacketAfterDatabaseReopen()=runBlocking {
        val app=InstrumentationRegistry.getInstrumentation().targetContext
        check(app.packageName=="ru.dndshare.preview.smoke")
        val file=File.createTempFile("prior-red",".db",app.cacheDir)
        val prior=priorFile(app,file)
        val id=java.util.UUID.randomUUID().toString()
        val key="account:7285:red-roll:$id"
        val command="""{"actionId":"${java.util.UUID.randomUUID()}","kind":"initiative","version":12,"title":"Инициатива"}"""
        var sends=0
        var account=7285
        val network=Transport { path,_,body ->
            when(path){
                "/api/user/checkAuth" -> Response(200,"""{"auth":true,"user":{"id":$account,"login":"test"}}""")
                "/api/char/$id/history?before=1" -> Response(200,"""{"changes":[]}""")
                "/api/char/$id" -> Response(200,"""{"data":{"system":"cyberpunk-red","values":{"identity":{"handle":"Астра"}}}}""")
                "/api/char/$id/red-roll" -> {
                    assertEquals(command,body)
                    if(++sends==1)Response(0) else if(sends==2)Response(409) else Response(200,"""{"version":13,"roll":{"total":15}}""")
                }
                else -> error(path)
            }
        }
        try {
            SQLiteDatabase.openOrCreateDatabase(file,null).use { db ->
                db.execSQL("CREATE TABLE records (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
                db.execSQL("INSERT INTO records VALUES(?,?)",arrayOf(key,command))
            }
            for((step,user) in listOf(7285,7286,7285,7286,7285,7286,7285).withIndex()){
                account=user
                AndroidStorage(app).use { storage ->
                    val client=Client(network,storage,prior=prior)
                    client.account.restore()
                    val service=client.workspace(client.account.state.value).recovery
                    if(user!=7285)assertTrue(service.list().isEmpty())
                    else {
                        val item=service.list().single()
                        assertEquals("Астра",item.actor)
                        when(step){
                            0,2 -> try { service.synchronize(item);fail("Expected incomplete recovery") } catch (e:Problem) {
                                assertEquals(if(step==0)0 else 409,e.status)
                                assertTrue(e.message.orEmpty().contains(if(step==0)"Повторите проверку" else "Сверьте лист"))
                                assertTrue(service.list().single().available)
                            }
                            4 -> assertEquals(JsonPrimitive(15),service.synchronize(item)?.get("total"))
                            6 -> assertTrue(item.synchronized)
                            else -> error("unexpected step")
                        }
                    }
                }
            }
            assertEquals(3,sends)
            assertEquals(command,prior.read(7285).single().value)
        } finally { SQLiteDatabase.deleteDatabase(file) }
    }

    @Test fun mapKeepsOriginalMutationAcrossAccountSwitchAndDatabaseReopen()=checkMap(false)

    @Test fun sessionMapNeedsCurrentRoleToResumeSealedMutation()=checkMap(true)

    private fun checkMap(session:Boolean)=runBlocking {
        val app=InstrumentationRegistry.getInstrumentation().targetContext
        check(app.packageName=="ru.dndshare.preview.smoke")
        val file=File.createTempFile("prior-map",".db",app.cacheDir)
        val prior=priorFile(app,file)
        val owner=7285
        var account=owner
        val id="room-"+java.util.UUID.randomUUID()
        val key=priorPrefix+if(session) "$owner:session-map:room:$id" else "$owner:map:$id"
        val endpoint=if(session) "/api/sessions/room/maps/$id" else "/api/maps/$id"
        var role="gm"
        val changes="""[{"op":"set","path":["name"],"value":"Башня"}]"""
        val journal="""{"version":4,"base":{"name":"Дом","document":{}},
            "queue":[{"patches":$changes,"metadata":{}}]}"""
        val packets=mutableListOf<JsonObject>()
        val network=Transport { path,method,body ->
            when(path) {
                "/api/user/checkAuth" -> Response(200,"""{"auth":true,"user":{"id":$account,"login":"fixture"}}""")
                "/api/sessions/room" -> {
                    assertTrue(session)
                    assertEquals("GET",method)
                    assertEquals(owner,account)
                    Response(200,"""{"session":{"uuid":"room"},"myRole":"$role"}""")
                }
                "/api/sessions/room/maps" -> {
                    assertTrue(session)
                    assertEquals("gm",role)
                    assertEquals("GET",method)
                    Response(200,"""{"maps":[{"id":"$id","revision":4,"document":{},"name":"Дом"}]}""")
                }
                endpoint -> {
                    assertEquals("gm",role)
                    assertEquals(owner,account)
                    if(method=="GET") Response(200,"""{"id":"$id","revision":4,"document":{},"name":"Дом","owned":true}""")
                    else {
                        assertEquals("PATCH",method)
                        val packet=Json.parseToJsonElement(requireNotNull(body)).jsonObject
                        packets.add(packet)
                        if(packets.size==1) Response(0) else
                            Response(200,"""{"fromVersion":4,"version":5,"mutationId":${packet["mutationId"]},"patches":$changes}""")
                    }
                }
                else -> error(path)
            }
        }
        try {
            SQLiteDatabase.openOrCreateDatabase(file,null).use { db->
                db.execSQL("CREATE TABLE records (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
                db.execSQL("INSERT INTO records VALUES(?,?)",arrayOf(key,journal))
            }
            for ((step,user) in listOf(owner,7286,owner,7286,owner).withIndex()){
                account=user
                AndroidStorage(app).use { storage ->
                    val client=Client(network,storage,prior=prior)
                    client.account.restore()
                    val recovery=client.workspace(client.account.state.value).recovery
                    if(user!=owner) assertTrue(recovery.list().isEmpty())
                    else {
                        if(step==2 && session){
                            role="player"
                            val denied=recovery.list().single()
                            assertFalse(denied.available)
                            assertTrue(denied.id.isBlank() && denied.fields.isEmpty())
                            assertEquals(1,packets.size)
                            role="gm"
                        }
                        val item=recovery.list().single()
                        when(step){
                            0 -> {
                                try { recovery.synchronize(item);fail("Expected network failure") } catch (_:Problem) {}
                                if(session){
                                    val checkpoint=requireNotNull(storage.read("account:$owner:recovery:attempt:$key"))
                                    assertFalse(checkpoint.contains("Башня"))
                                    assertFalse(checkpoint.contains(packets.single().getValue("mutationId").jsonPrimitive.content))
                                }
                            }
                            2 -> recovery.synchronize(item)
                            4 -> assertTrue(item.synchronized)
                        }
                    }
                }
            }
            assertEquals(2,packets.size)
            assertEquals(packets.first(),packets.last())
            assertEquals(journal,prior.read(owner.toLong()).single().value)
        } finally { SQLiteDatabase.deleteDatabase(file) }
        Unit
    }

    @Test fun replayAfterLaterEditUsesHistoryAndKeepsTheCapacitorJournal()=runBlocking {
        val app=InstrumentationRegistry.getInstrumentation().targetContext
        check(app.packageName=="ru.dndshare.preview.smoke")
        val file=File.createTempFile("prior-sheet",".db",app.cacheDir)
        val prior=priorFile(app,file)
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
