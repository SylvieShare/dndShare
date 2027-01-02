package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.*
import ru.dndshare.client.model.Character

class CollectionActionsTest {
    private val source = CharacterSheet("DND5",7,buildJsonObject {
        put("values",buildJsonObject { put("name","Ада") })
    },3,sourceId=1,sourceVersionId=10,sourceVersion="2014")
    private val row = Character(id=123,uuid="hero",data=source.data,userId=7,version=3)
    private val cards = CharactersReply(chars=listOf(row),sessionsByChar=mapOf("hero" to listOf(CharacterSession("table","Путь"))))

    @Test fun changingEditionChecksVersionAndUpdatesOnlyOwnedCard() = runTest {
        val writes = mutableListOf<String>()
        val api = Transport { path,method,raw ->
            when {
                path.endsWith("checkAuth") -> alice
                path=="/api/chars" -> Response(200,WireJson.encodeToString(cards))
                method=="GET" -> Response(200,WireJson.encodeToString(source))
                method=="PUT" -> {
                    writes += requireNotNull(raw)
                    assertEquals("/api/char/hero/edition",path)
                    Response(200,WireJson.encodeToString(source.copy(sourceVersionId=11,sourceVersion="2024",version=4)))
                }
                else -> { writes += method; Response(204) }
            }
        }
        val (client,workspace) = login(api,Memory())
        val repo = workspace.characters
        repo.list()
        val before = repo.open("hero")
        assertFailsWith<IllegalArgumentException> { repo.edition("hero",before,Edition(13,2,"RED")) }
        assertFailsWith<IllegalArgumentException> { repo.delete(row.copy(userId=8)) }
        val updated = repo.edition("hero",before,Edition(11,1,"2024"))
        assertEquals(4,updated.sheet.version)
        assertEquals(source.data,updated.sheet.data)
        assertEquals("2024",repo.cachedList()?.chars?.single()?.sourceVersion)
        assertEquals("""{"version":3,"sourceVersionId":11,"confirmed":true}""",writes.single())
        repo.delete(repo.cachedList()!!.chars.single())
        assertNull(repo.cached("hero"))
        assertTrue(repo.cachedList()!!.chars.isEmpty())
        assertTrue(repo.cachedList()!!.sessionsByChar.isEmpty())
        assertFalse(client.account.state.value.user!!.hasCharacters)
    }

    @Test fun noRemovalOrCopyWithUnconfirmedSheet() = runTest {
        val api = Transport { path,method,_ ->
            assertEquals("GET",method)
            when {
                path.endsWith("checkAuth") -> alice
                path=="/api/chars" -> Response(200,WireJson.encodeToString(cards))
                else -> Response(200,WireJson.encodeToString(source))
            }
        }
        val repo = login(api,Memory()).second.characters
        repo.list()
        val saved = repo.open("hero")
        val edited = repo.edit("hero",saved,listOf(SheetPatch(path=sheetPath("values","name"),value=JsonPrimitive("Алина"))))
        assertFailsWith<Problem> { repo.delete(row) }
        assertFailsWith<Problem> { repo.clone("hero") }
        assertFailsWith<Problem> { repo.edition("hero",edited,Edition(11,1,"2024")) }
        assertEquals(edited,repo.cached("hero"))
    }

    @Test fun mapsUseRevisionAndRetainUnsentDrafts() = runTest {
        val calls = mutableListOf<String>()
        val row = MapSummary("room","Дом",0,0,10.0,8.0,true,false,revision=3)
        val api = Transport { path,method,body ->
            if (method=="GET") Response(200,buildJsonObject {
                put("id","room");put("owned",true);put("revision",3);put("document",newMapDocument(10,8))
            }.toString()) else { calls += "$method $path " + body.orEmpty(); Response(200,"{}") }
        }
        val repo = Maps(api,Memory())
        val saved = repo.open(row.id)
        val tagged = saved.copy(draft=saved.draft.tags(listOf("  Море ","море","  Тихая   гавань")))
        assertEquals(listOf("Море","Тихая гавань"),tagged.draft.document["tags"].arrayValue().map { it.jsonPrimitive.content })
        repo.stage(saved,tagged)
        assertFailsWith<Problem> { repo.delete(row) }
        assertFailsWith<Problem> { repo.publish(row) }
        assertFailsWith<Problem> { repo.copy(row.id) }
        assertTrue(calls.isEmpty())
        repo.discard(tagged)
        repo.publish(row)
        assertEquals("""POST /api/maps/room/publish {"revision":3}""",calls.single())
        assertNull(repo.cached(row.id))
        val shared = row.copy(owned=false,publishedAt="2026-01-02")
        assertFailsWith<IllegalArgumentException> { repo.delete(shared) }
        assertFailsWith<IllegalArgumentException> { repo.rate(shared,6) }
        repo.rate(shared,5)
        repo.rate(shared,0)
        assertEquals("""PUT /api/maps/ratings/room {"rating":5}""",calls[1])
        assertEquals("DELETE /api/maps/ratings/room ",calls[2])
    }

    @Test fun sessionUsesOnlyAnOwnedMapOrSubscribedPublicationAndOpensItsNewSnapshot()=runTest {
        val master=SessionView(Campaign("table","Порт","active"),"gm")
        val own=MapSummary("room","Дом",0,0,10.0,8.0,true,false,revision=3)
        val public=own.copy(owned=false,publishedAt="2026-01-01")
        var count=0
        val repo=Sessions(Transport { path,method,raw ->
            assertEquals("/api/sessions/table/maps",path)
            assertEquals("POST",method)
            assertEquals("""{"mapId":"room"}""",raw)
            count++
            Response(200,"""{"id":"copy-$count","source":{"id":"room"}}""")
        },null)
        assertFailsWith<IllegalArgumentException>{repo.addMap(master.copy(myRole="player"),own)}
        assertFailsWith<IllegalArgumentException>{repo.addMap(master,public)}
        assertFailsWith<IllegalArgumentException>{repo.addMap(master,public.copy(subscribed=true,publishedAt=null))}
        assertEquals("copy-1",repo.addMap(master,own))
        assertEquals("copy-2",repo.addMap(master,own.copy(publishedAt="2026-01-01")))
        assertEquals("copy-3",repo.addMap(master,public.copy(subscribed=true)))
        assertEquals(3,count)
        val wrong=Sessions(Transport { _,_,_->Response(200,"""{"id":"copy","source":{"id":"different"}}""") },null)
        assertEquals(502,assertFailsWith<Problem>{wrong.addMap(master,own)}.status)
    }

    @Test fun modelDefinitionsAreNeverWrittenAsMapIdentifiers() = runTest {
        val uuid = "00000000-0000-0000-0000-000000000022"
        val api = Transport { path,_,_ ->
            val key = if (path.startsWith("/api/public/")) uuid.dropLast(1) + "3" else uuid
            Response(200,"""[{"id":"floor-var-03","uuid":"$key","name":"Пол","tileType":"floor","width":1,"height":1,
             "code":"FL","variantCode":"03","hasDecor":true,"behaviour":{"defaultLights":[{"enabled":false}]}}]""")
        }
        val service = Maps(api,Memory())
        val model = service.models().single()
        assertEquals(uuid,model.id)
        assertEquals("floor-var-03",model.definitionId)
        assertEquals("03",model.variantCode)
        assertEquals(1,model.lightCount)
        assertTrue(model.hasDecor)
        assertEquals(model,service.cachedModels()?.single())
        assertNotEquals(uuid,PublicScreens(api).mapModels("DEMO").single().id)
        assertEquals(uuid,service.cachedModels()?.single()?.id)
        val draft = MapDraft(buildJsonObject {
            put("id","room");put("revision",1);put("owned",true);put("document",newMapDocument(10,8))
        }).place(model,mapOf(model.id to model),1,1,0)
        assertEquals(uuid,draft.document.rows("tiles").single().text("modelId"))
        assertFailsWith<Problem> {
            Maps(Transport { _,_,_ -> Response(200,"""[{"id":"arch"}]""") },Memory()).models()
        }
    }
}
