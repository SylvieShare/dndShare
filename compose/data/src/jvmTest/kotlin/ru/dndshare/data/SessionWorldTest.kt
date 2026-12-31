package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class SessionWorldTest {
    private val dm=SessionView(Campaign("table","Побережье","active"),"gm")
    private val root=WorldRef(StoryKind.Location,7)
    private val person=WorldRef(StoryKind.Npc,7)
    private fun json(raw:String)=Json.parseToJsonElement(raw).jsonObject
    private val world=json("""{
        "locations":[{"id":7,"name":"Порт","sortOrder":2},
          {"id":10,"name":"Таверна","parentLocationId":7},
          {"id":20,"name":"Кухня","description":"Дубовый стол","parentLocationId":10},
          {"id":6,"name":"Маяк","sortOrder":1},{"id":42,"name":"Склад","sortOrder":3}],
        "npcs":[{"id":7,"name":"Мирра","role":"Страж","relations":[{"type":"location","id":7}]}],
        "quests":[{"id":7,"name":"Пропажа","reward":"Пять монет","notes":"Важная улика"}]
    }""")
    private val catalogue=WorldCatalogue(world,json("""{"materials":[{"id":7,"name":"Письмо","kind":"note"}]}"""))

    @Test fun blockTargetsUseTheRightNamespaceAndIgnoreBrokenLinks() {
        for ((type,kind) in mapOf("npc" to StoryKind.Npc,"location" to StoryKind.Location,"quest" to StoryKind.Quest,
            "material" to StoryKind.Material,"image" to StoryKind.Material)) {
            val row=json("""{"type":"$type","data":{"referenceId":7},"materialId":13}""")
            assertEquals(WorldRef(kind,if(kind==StoryKind.Material) 13L else 7L),WorldRef.fromBlock(row))
        }
        assertNull(WorldRef.fromBlock(json("""{"type":"text","data":{"referenceId":7}}""")))
        assertNull(WorldRef.fromBlock(json("""{"type":"npc","data":{"referenceId":0}}""")))
        assertNull(WorldRef.fromBlock(json("""{"type":"image","data":{"referenceId":7}}""")))
    }

    @Test fun sceneUsagesAreResolvedGroupedAndSortedAcrossArcs() {
        val records=WorldCatalogue(json("""{"scenes":[
            {"id":9,"name":"Шторм","arcOrder":1,"chapterNumber":"10"},
            {"id":2,"name":"Рынок","arcOrder":1,"arcName":"Берег","chapterNumber":"2","chapterName":"Порт"},
            {"id":4,"name":"Архив","arcOrder":0,"chapterNumber":"20"}],
            "npcs":[{"id":7,"scenarioUsages":[{"sceneId":9,"blockCount":1},{"sceneId":2,"blockCount":2},
              {"sceneId":4,"blockCount":1},{"sceneId":2,"blockCount":3},{"sceneId":99},{"blockCount":7}]}]}"""),json("{}"))
        val links=records.usages(records.index.getValue(person))
        assertEquals(listOf(4L,2L,9L),links.map { it.id })
        assertEquals("Берег · 2 · Порт",links[1].context)
        assertEquals(5,links[1].blocks)
        assertTrue(catalogue.usages(catalogue.index.getValue(root)).isEmpty())
    }

    @Test fun orderFilteringBreadcrumbsCyclesAndSameNumericId() {
        assertEquals(8,catalogue.index.size)
        assertEquals(root,catalogue.index.getValue(person).links.single().first)
        fun lines(term:String="",expanded:Set<Long> = emptySet())=
            catalogue.lines(StoryKind.Location,expanded,term).map { it.row.ref.id }
        assertEquals(listOf(6L,7L,42L),lines())
        assertEquals(listOf(6L,7L,10L,42L),lines(expanded=setOf(7)))
        assertEquals(listOf(7L,10L,20L),lines("  дубовЫЙ "))
        assertEquals(listOf(7L,10L),catalogue.ancestors(20).map { it.ref.id })
        assertEquals("Пропажа",catalogue.lines(StoryKind.Quest,emptySet(),"улика").single().row.name)
        assertEquals("Мирра",catalogue.lines(StoryKind.Npc,emptySet(),"страж").single().row.name)
        assertNull(catalogue.placement(7,20,LocationDrop.Inside))
        assertNull(catalogue.placement(7,7,LocationDrop.Before))
        assertEquals(LocationMove(7,null),catalogue.placement(42,7,LocationDrop.Inside))
        assertEquals(LocationMove(null,42),catalogue.placement(6,7,LocationDrop.After))
        assertEquals(LocationMove(null,null),catalogue.placement(20,null,LocationDrop.Inside))
        val bad=WorldCatalogue(json("""{"locations":[{"id":1,"parentLocationId":2},{"id":2,"parentLocationId":1}]}"""),json("{}"))
        assertEquals(1,bad.ancestors(2).size)
        assertTrue(bad.lines(StoryKind.Location,setOf(1,2),"").isEmpty())
    }

    @Test fun relationTrailIsBoundedSkipsDeletedEntriesAndDoesNotSaveText() = runTest {
        val memory=Memory()
        val positions=WorldPositions(memory)
        var mark=WorldBookmark().select(root.kind,root).toggle(7)
        for (i in 1..13) mark=mark.follow(person.copy(id=i.toLong()))
        assertEquals(10,mark.trail.size)
        positions.save(dm,mark)
        assertEquals(mark,positions.read(dm))
        assertFalse(memory.rows.values.single().contains("Мирра"))
        assertEquals(person,mark.back(catalogue.index.keys).focus)
        assertTrue(mark.select(person.kind,person).trail.isEmpty())
        assertEquals(WorldBookmark(),positions.read(dm.copy(session=dm.session.copy(uuid="other"))))
        assertFailsWith<IllegalArgumentException> { positions.read(dm.copy(myRole="player")) }
        memory.rows[memory.rows.keys.first()]="broken"
        assertEquals(WorldBookmark(),positions.read(dm))
    }

    @Test fun previousWorkspaceIsRestrictedToTheMasterAndTheCurrentSession() = runTest {
        val memory=Memory()
        var reads=0
        val prior=PriorSession(PriorSessionStorage { owner,session,field ->
            assertEquals(7L,owner)
            assertEquals("table",session)
            reads++
            when(field) {
                SessionPreference.View -> "npcs"
                SessionPreference.History -> """[{"type":"location","id":7,"title":"private"},{"type":"bad","id":2}]"""
                SessionPreference.Locations -> """[7,-1,7,{},null,"8"]"""
                SessionPreference.Journal -> "42"
                SessionPreference.Arc,SessionPreference.Workspace,SessionPreference.Timers -> null
            }
        },7)
        val positions=WorldPositions(memory,prior)
        val player=dm.copy(myRole="player")
        val schedule=Schedule(Transport { _,_,_ -> error("no network") },memory,prior)
        assertFailsWith<IllegalArgumentException> { positions.read(player) }
        assertFailsWith<IllegalArgumentException> { schedule.selected(player) }
        assertEquals(0,reads)
        val saved=positions.read(dm)
        assertEquals(StoryKind.Npc,saved.section)
        assertEquals(listOf(root),saved.trail)
        assertEquals(setOf(7L,8L),saved.expanded)
        assertFalse(memory.rows.values.single().contains("private"))
        assertEquals(42L,schedule.selected(dm))
        positions.save(dm,WorldBookmark(primary="music"))
        schedule.rememberSelection(dm,19)
        assertEquals("music",positions.read(dm).primary)
        assertEquals(19L,schedule.selected(dm))
        assertEquals(4,reads)
    }

    @Test fun editsMergeFreshUnrelatedFieldsAndRejectAStaleNameOrDeletion() = runTest {
        val original=catalogue.index.getValue(person).value
        var latest=JsonObject(original+mapOf("role" to JsonPrimitive("Капитан"),"editVersion" to JsonPrimitive("fresh")))
        val writes=mutableListOf<JsonObject>()
        val story=Story(Transport { path,method,body ->
            if (method=="GET") {
                assertEquals("/api/sessions/table/world",path)
                Response(200,buildJsonObject { put("npcs",JsonArray(listOf(latest))) }.toString())
            } else {
                assertEquals("PATCH",method)
                assertEquals("/api/sessions/table/npcs/7?expectedVersion=fresh",path)
                writes.add(json(requireNotNull(body)))
                Response(200)
            }
        },dm)
        val changes=json("""{"name":"Ина"}""")
        story.save(person.kind,null,original,changes)
        val sent=writes.single()
        assertEquals(JsonPrimitive("Капитан"),sent["role"])
        assertEquals(original["relations"],sent["relations"])
        latest=JsonObject(latest+("name" to JsonPrimitive("Лина")))
        assertEquals(409,assertFailsWith<Problem> { story.save(person.kind,null,original,changes) }.status)
        assertEquals(409,assertFailsWith<Problem> { story.deleteRecord(person.kind,original) }.status)
        assertEquals(1,writes.size)
    }

    @Test fun catalogueStartsBothRequestsAndNeverReturnsHalfOfAPrivateWorld()=runTest {
        val started=mutableSetOf<String>()
        val barrier=kotlinx.coroutines.CompletableDeferred<Unit>()
        var deny=false
        val story=Story(Transport { path,method,_ ->
            assertEquals("GET",method)
            started+=path
            if(started.size==2)barrier.complete(Unit)
            kotlinx.coroutines.withTimeout(1500){barrier.await()}
            when(path){
                "/api/sessions/table/world" -> Response(200,world.toString())
                "/api/sessions/table/materials" -> if(deny)Response(403) else Response(200,"""{"materials":[{"id":7,"name":"Письмо","kind":"note"}]}""")
                else -> error(path)
            }
        },dm)
        val all=story.catalogue()
        assertEquals("Мирра",all.index.getValue(person).name)
        assertEquals("Письмо",all.index.getValue(WorldRef(StoryKind.Material,7)).name)
        deny=true
        assertEquals(403,assertFailsWith<Problem>{ story.catalogue() }.status)
    }

    @Test fun portraitAndItsFocalPointMoveTogetherAcrossEditors()=runTest {
        val original=json("""{"id":7,"name":"Мирра","role":"Страж","imageId":9,"imageFocalX":0.2,"imageFocalY":0.8,
            "editVersion":"base","relations":[{"type":"location","id":7}]}""")
        var remote=JsonObject(original+json("""{"role":"Капитан","editVersion":"fresh"}"""))
        val writes=mutableListOf<JsonObject>()
        val story=Story(Transport { path,method,body ->
            if(method=="GET") Response(200,buildJsonObject { put("npcs",JsonArray(listOf(remote))) }.toString())
            else {
                assertEquals("/api/sessions/table/npcs/7?expectedVersion=fresh",path)
                writes+=json(requireNotNull(body))
                Response(200)
            }
        },dm)
        val change=worldImageChange(StoryKind.Npc,13)
        story.save(StoryKind.Npc,null,original,change)
        val sent=writes.single()
        assertEquals(JsonPrimitive("Капитан"),sent["role"])
        assertEquals(original["relations"],sent["relations"])
        assertEquals(JsonPrimitive(13),sent["imageId"])
        assertEquals(JsonPrimitive(.5),sent["imageFocalX"])
        assertEquals(JsonPrimitive(.5),sent["imageFocalY"])
        remote=JsonObject(remote+change)
        story.save(StoryKind.Npc,null,original,change)
        assertFailsWith<EditConflict>{story.save(StoryKind.Npc,null,original,json("""{"imageFocalY":0.6}"""))}
        remote=JsonObject(original+json("""{"imageFocalX":0.3,"editVersion":"fresh"}"""))
        assertFailsWith<EditConflict>{story.save(StoryKind.Npc,null,original,change)}
        assertFailsWith<EditConflict>{story.save(StoryKind.Npc,null,original,worldImageChange(StoryKind.Npc,null))}
        assertEquals(1,writes.size)
        assertEquals(json("""{"imageId":null}"""),worldImageChange(StoryKind.Location,null))
        assertFailsWith<IllegalArgumentException>{worldImageChange(StoryKind.Quest,1)}
        assertFailsWith<IllegalArgumentException>{worldImageChange(StoryKind.Npc,0)}
    }

    @Test fun questStatusPreservesNewRewardsAndLinksButRejectsConflictingStatus()=runTest {
        val original=json("""{"id":7,"name":"Огонь","goal":"Вернуть свет","status":"active","notes":"Секрет","reward":"Пять"}""")
        var remote=JsonObject(original+json("""{"reward":"Десять","relations":[{"type":"npc","id":7,"note":"Заказчик"}],"editVersion":"v2"}"""))
        val writes=mutableListOf<JsonObject>()
        val story=Story(Transport { path,method,body ->
            if(method=="GET") Response(200,buildJsonObject { put("quests",JsonArray(listOf(remote))) }.toString())
            else {
                assertEquals("/api/sessions/table/quests/7?expectedVersion=v2",path)
                writes+=json(requireNotNull(body))
                Response(200)
            }
        },dm)
        val finish=json("""{"status":"completed"}""")
        story.save(StoryKind.Quest,null,original,finish)
        assertEquals(JsonObject(remote.minus("id").minus("editVersion")+finish),writes.single())
        remote=JsonObject(remote+json("""{"status":"failed"}"""))
        assertFailsWith<EditConflict>{story.save(StoryKind.Quest,null,original,finish)}
        assertEquals(1,writes.size)
    }

    @Test fun changingMaterialKindRejectsRemoteContentAndMissingVersionPreventsLinkWrites() = runTest {
        val note=json("""{"id":7,"kind":"note","content":"А","name":"Письмо","noteStyle":"letter","relations":[]}""")
        val response="""{"materials":[{"id":7,"kind":"note","content":"Б","name":"Письмо","noteStyle":"letter","relations":[{"type":"npc","id":7}]}]}"""
        val story=Story(Transport { path,method,_ ->
            assertEquals("GET",method)
            assertEquals("/api/sessions/table/materials",path)
            Response(200,response)
        },dm)
        for (change in listOf(json("""{"kind":"text"}"""),buildJsonObject { put("relations",JsonArray(listOf(root.relation()))) })) {
            assertEquals(409,assertFailsWith<Problem> { story.save(StoryKind.Material,null,note,change) }.status)
        }
    }

    @Test fun changesToIndependentLinksMergeByKindAndIdAndRetryWithoutWritingAgain()=runTest {
        val note=json("""{"id":7,"kind":"note","content":"А","name":"Письмо","noteStyle":"letter",
            "relations":[{"type":"location","id":7},{"type":"quest","id":7,"note":"Снять"}]}""")
        var remote=json("""{"id":7,"kind":"note","content":"Б","name":"Письмо","noteStyle":"letter","editVersion":"v2",
            "relations":[{"type":"npc","id":7,"note":"Другая правка"},{"type":"quest","id":7,"note":"Снять"},
            {"type":"location","id":7,"note":null}]}""")
        var writes=0
        val story=Story(Transport { path,method,body ->
            if (method=="GET") Response(200,"""{"materials":[$remote]}""")
            else {
                assertEquals("/api/sessions/table/materials/7?expectedVersion=v2",path)
                writes++
                remote=JsonObject(remote+json(requireNotNull(body)))
                Response(200)
            }
        },dm)
        val changed=buildJsonObject { put("relations",JsonArray(listOf(root.relation("Моя заметка")))) }
        repeat(2) { assertEquals(7L,story.save(StoryKind.Material,null,note,changed)) }
        assertEquals(1,writes)
        assertEquals(JsonPrimitive("Б"),remote["content"])
        assertEquals(JsonArray(listOf(person.relation("Другая правка"),root.relation("Моя заметка"))),remote["relations"])
    }

    @Test fun reviewingOneLinkKeepsOtherEdgesAndChecksTheNextRemoteEdit() {
        val quest=WorldRef(StoryKind.Quest,61)
        fun record(note:String,other:String)=buildJsonObject {
            put("id",41)
            put("relations",JsonArray(listOf(person.relation(note),quest.relation(other))))
        }
        val original=record("A","X")
        val mine=record("Local","X")
        val remote=record("Remote","Y")
        val conflict=assertFailsWith<WorldNoteConflict> { mergeWorldLinks(original,mine,remote) }
        val reviewed=conflict.reviewedBase(original)
        assertEquals(record("Remote","X"),reviewed)
        assertEquals(record("Local","Y")["relations"],mergeWorldLinks(reviewed,mine,remote))
        assertFailsWith<WorldNoteConflict> { mergeWorldLinks(reviewed,mine,record("New","Y")) }
        val deleted=buildJsonObject { put("relations",JsonArray(emptyList())) }
        assertFalse(assertFailsWith<EditConflict> { mergeWorldLinks(reviewed,mine,deleted) } is WorldNoteConflict)
        assertFailsWith<IllegalArgumentException> { conflict.reviewedBase(remote) }
    }

    @Test fun sameTargetEditDeleteAndDuplicateCannotSilentlyOverwrite() {
        fun links(vararg notes:String)=buildJsonObject { put("relations",JsonArray(notes.map { person.relation(it) })) }
        for ((mine,theirs) in listOf(links() to links("Б"),links("Б") to links(),links("В") to links("Б"))) {
            val conflict=assertFailsWith<EditConflict> { mergeWorldLinks(links("А"),mine,theirs) }
            assertEquals(listOf(JsonPrimitive("relations"),JsonPrimitive("Персонаж №7")),conflict.differences.single().path)
        }
        assertEquals(JsonArray(emptyList()),mergeWorldLinks(links("А"),links(),links()))
        assertFailsWith<Problem> { mergeWorldLinks(links(),links("А","Б"),links()) }
    }

    @Test fun concurrentWriteAfterReadKeepsBothVersionsAndRetryIsSafe()=runTest {
        val original=catalogue.index.getValue(person).value
        var latest=JsonObject(original+("editVersion" to JsonPrimitive("v1")))
        var writes=0
        val story=Story(Transport { path,method,_ ->
            if (method=="GET") Response(200,buildJsonObject { put("npcs",JsonArray(listOf(latest))) }.toString())
            else {
                assertEquals("/api/sessions/table/npcs/7?expectedVersion=v1",path)
                writes++
                latest=JsonObject(latest+("name" to JsonPrimitive("Ира")))
                Response(409)
            }
        },dm)
        val changes=json("""{"name":"Ина"}""")
        val problem=assertFailsWith<EditConflict> {story.save(person.kind,null,original,changes)}
        assertEquals(FieldDifference(listOf(JsonPrimitive("name")),JsonPrimitive("Ина"),JsonPrimitive("Ира")),problem.differences.single { it.path==listOf(JsonPrimitive("name")) })
        latest=JsonObject(latest+changes)
        assertEquals(7L,story.save(person.kind,null,original,changes))
        assertEquals(1,writes)
    }

    @Test fun staleDeleteIsGuardedAndCannotSilentlyDowngradeToUnconditional()=runTest {
        val original=catalogue.index.getValue(person).value
        var latest=original
        var deletes=0
        val story=Story(Transport { path,method,_ ->
            if (method=="GET") Response(200,buildJsonObject { put("npcs",JsonArray(listOf(latest))) }.toString())
            else {
                assertEquals("DELETE",method)
                assertEquals("/api/sessions/table/npcs/7?expectedVersion=abc",path)
                deletes++
                latest=JsonObject(latest+("name" to JsonPrimitive("Капитан")))
                Response(409)
            }
        },dm)
        assertEquals(409,assertFailsWith<Problem> { story.deleteRecord(person.kind,original) }.status)
        assertEquals(0,deletes)
        latest=JsonObject(original+("editVersion" to JsonPrimitive("abc")))
        val conflict=assertFailsWith<EditConflict> { story.deleteRecord(person.kind,original) }
        assertEquals(1,deletes)
        assertEquals(JsonPrimitive("Капитан"),conflict.differences.single().server)
    }

    @Test fun locationMoveSendsOnlyParentAndInsertionAnchor()=runTest {
        var calls=0
        val story=Story(Transport { path,method,body ->
            assertEquals("/api/sessions/table/locations/7/move",path)
            assertEquals("PATCH",method)
            assertEquals(json("""{"parentLocationId":null,"beforeLocationId":42}"""),json(requireNotNull(body)))
            calls++
            Response(200)
        },dm)
        story.moveLocation(7,LocationMove(null,42))
        assertFailsWith<IllegalArgumentException> { story.moveLocation(7,LocationMove(7,null)) }
        assertEquals(1,calls)
    }
}
