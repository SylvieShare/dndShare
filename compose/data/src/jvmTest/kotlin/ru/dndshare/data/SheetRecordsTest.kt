package ru.dndshare.data

import kotlin.test.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class SheetRecordsTest {
    @Test fun journalConflictComparesOnlyTheEditedEntryAndNeverReplaysThePatch() = runTest {
        val journal = Json.parseToJsonElement("""{"uuid":"book"}""").jsonObject
        val row = Json.parseToJsonElement("""{"id":11,"type":"event","changedAt":"old"}""").jsonObject
        val latest = """{"journal":{"uuid":"book","sections":[{"id":7,"events":[
            {"id":12,"type":"event","title":"Other"},
            {"id":11,"type":"event","title":"Remote","desc":"Text","changedAt":"new","author":"Someone"}]}]}}"""
        for (result in listOf(Response(200,latest),Response(403,"{}"),Response(200,latest.replace("book","other")),
            Response(200,latest.replace("11","99")),Response(200,latest.replace("event","quest")))) {
            val calls = mutableListOf<String>()
            val api = Journal(Transport { path,method,_ ->
                calls += "$method $path"
                if (method=="PATCH") Response(409,"{}") else result
            })
            val error = assertFailsWith<Problem> { api.event(journal,7,row,"event","Local","Text","") }
            assertEquals(409,error.status)
            assertEquals(listOf("PATCH /api/journals/book/entries/11","GET /api/journals/book"),calls)
            if (result.body==latest) {
                val difference = assertIs<EditConflict>(error).differences.single()
                assertEquals(listOf(JsonPrimitive("title")),difference.path)
                assertEquals(JsonPrimitive("Local"),difference.local)
                assertEquals(JsonPrimitive("Remote"),difference.server)
            } else assertFalse(error is EditConflict)
        }
    }

    @Test fun historyUsesExclusiveIdsAndIsNeverStoredWithTheSheet() = runTest {
        val db = Memory()
        val sheet = CharacterSheet("DND5",7,buildJsonObject { putJsonObject("values") {} }, 12)
        val requests = mutableListOf<String>()
        val network = Transport { path,_,_ ->
            requests += path
            when {
                path.endsWith("checkAuth") -> alice
                path=="/api/char/hero" -> Response(200,WireJson.encodeToString(sheet))
                path=="/api/char/viewer" -> Response(200,WireJson.encodeToString(sheet.copy(userId=13)))
                path=="/api/char/hero/history" -> Response(200,"""{"changes":[{"id":91,"version":12},{"id":60,"version":11}]}""")
                path=="/api/char/hero/history?before=60" -> Response(200,"""{"changes":[{"id":21,"secret":"history-only"}]}""")
                path=="/api/char/hero/history?before=21" -> Response(200,"""{"changes":[{"id":21}]}""")
                else -> error(path)
            }
        }
        val repo = login(network,db).second.characters
        repo.open("viewer")
        assertEquals(403,assertFailsWith<Problem> { repo.history("viewer") }.status)
        assertFalse(requests.any { it.contains("/viewer/history") })
        repo.open("hero")
        val first=repo.history("hero")
        assertEquals("60",first.last().text("id"))
        assertEquals("history-only",repo.history("hero",60).single().text("secret"))
        assertEquals(502,assertFailsWith<Problem>{repo.history("hero",21)}.status)
        assertFalse(db.rows.values.any { it.contains("history-only") })
    }

    @Test fun chooseRememberedThenTodayThenPreviousThenFirstFuture() {
        val sections=Json.parseToJsonElement("""[
            {"id":5,"occurrenceId":10,"date":"2026-03-05","number":3},
            {"id":7,"occurrenceId":11,"date":"2026-03-01","number":1},
            {"id":8,"occurrenceId":12,"date":"2026-03-05","number":2}]""").jsonArray.map { it.jsonObject }
        assertEquals(2,journalSelection(sections,null,"2026-03-05"))
        assertEquals(1,journalSelection(sections,null,"2026-03-03"))
        assertEquals(1,journalSelection(sections,99,"2026-02-01"))
        assertEquals(0,journalSelection(sections,null,"2026-04-01"))
        assertEquals(0,journalSelection(sections,5,"2026-03-03"))
        assertEquals(2,journalSelection(sections.map { JsonObject(it-"occurrenceId") },null,"2026-03-03"))
        assertEquals(-1,journalSelection(emptyList(),null,"2026-03-03"))
    }

    @Test fun dialogueAndCombatPreserveOtherPayloadAndUseWireFieldNames() = runTest {
        val previous=Json.parseToJsonElement("""{"id":32,"type":"dialog","changedAt":"2026-02-01T10:00:00Z",
            "payload":{"dialogue":[{"id":"a","speaker":"Зоя","text":"Стой!","color":"#abcd12","extra":8}],"hidden":4}}""").jsonObject
        val editor=dialogueForEditor(previous).single()
        assertEquals("Зоя",editor.text("left"))
        val changed=JsonObject(editor+("right" to JsonPrimitive("Куда?")))
        val journal=buildJsonObject { put("uuid","book") }
        val payloads=mutableListOf<JsonObject>()
        val api=Journal(Transport { _,_,body ->
            payloads+=WireJson.parseToJsonElement(requireNotNull(body)).jsonObject["payload"].objectValue()
            Response(200,"{}")
        })
        api.event(journal,1,previous,"dialog","","","",rows=listOf(changed))
        val line=payloads.single()["dialogue"].arrayValue().single().jsonObject
        assertEquals("Куда?",line.text("text"))
        assertEquals(8,line["extra"].number())
        assertFalse("left" in line || "right" in line)
        val creature=buildJsonObject { put("id","bear");put("count",2);put("itemId",100) }
        api.event(journal,1,JsonObject(previous+("type" to JsonPrimitive("battle"))),"battle","","","",rows=listOf(creature))
        assertEquals(creature,payloads.last()["combatants"].arrayValue().single())
        assertEquals(4,payloads.last()["hidden"].number())
    }

    @Test fun questEditsKeepIdsExtensionsAndRevision() = runTest {
        val journal = Json.parseToJsonElement("""{"uuid":"book","graph":{"revision":8}}""").jsonObject
        val row = Json.parseToJsonElement("""{"id":11,"type":"quest","changedAt":"2026-02-01T10:00:00Z","payload":{
          "extra":5,"quest":{"reward":"Ключ","other":true,"objectives":[{"id":"a","text":"Дойти","done":false,"ref":9}]}}}""").jsonObject
        val quest = JournalQuest.read(row)
        assertFalse(quest.append().valid)
        assertFalse(quest.copy(goals=quest.goals+quest.goals).valid)
        val next = quest.replace(quest.goals.single().copy(done=true))
        val api = Journal(Transport { path,method,raw ->
            assertEquals("/api/journals/book/entries/11",path)
            assertEquals("PATCH",method)
            val sent = WireJson.parseToJsonElement(requireNotNull(raw)).jsonObject
            assertEquals(row["changedAt"],sent["expectedChangedAt"])
            val payload = sent["payload"].objectValue()
            assertEquals(5,payload["extra"].number())
            val saved=JournalQuest.read(sent)
            assertEquals("Ключ",saved.reward)
            assertEquals(1,saved.completed)
            assertEquals("a",saved.goals.single().id)
            assertEquals(9,saved.goals.single().extra["ref"].number())
            Response(200,"{}")
        })
        api.event(journal,1,row,"quest","Путь","","",quest=next)
    }

    @Test fun journalInitializationNeedsOwnershipAndAnExplicitEmptyResponse() = runTest {
        var posted=0
        var response="""{"journal":null,"canSelectSource":false}"""
        val repo=Journal(Transport { path,method,_ ->
            if(method=="GET") {
                assertEquals("/api/char/hero/journal",path)
                Response(200,response)
            } else {
                assertEquals("/api/char/hero/journals",path)
                posted++
                response="""{"journal":{"uuid":"personal"},"canSelectSource":true}"""
                Response(201,response)
            }
        })
        repo.forCharacter("hero",true)
        response="""{"journal":null,"canSelectSource":true}"""
        repo.forCharacter("hero",false)
        assertEquals(0,posted)
        assertEquals("personal",repo.forCharacter("hero",true)["journal"].objectValue().text("uuid"))
        repo.forCharacter("hero",true)
        assertEquals(1,posted)
    }
}
