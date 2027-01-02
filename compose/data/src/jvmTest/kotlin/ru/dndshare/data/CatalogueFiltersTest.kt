package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class CatalogueFiltersTest {
    @Test fun optionsUseCatalogueValueTypes() {
        val fields=Json.parseToJsonElement("""[{"key":"identity","fields":[
            {"key":"size","name":"Размер","filter":true,"suggestTypeId":19,"type":"suggest_array","group":"true"}]},
            {"key":"classes","filter":true,"filter_item_type":9,"filter_path":"classes.id","type":"object_array"}]""")
        val controls=catalogueControls(ItemType(5,"Записи",fields=fields))
        val facets=controls.filters
        assertEquals(listOf("identity.size","classes.id"),facets.map { it.path })
        assertEquals(19L,facets[0].dictionary)
        assertEquals(listOf("identity.size"),controls.groups.map { it.path })
        assertEquals(JsonPrimitive(23L),facets[1].options(emptyList(),listOf(CatalogueItem(23,9,"Бард"))).single().first)
    }

    @Test fun referenceOptionsKeepLegacyEditionPolicyInBothCatalogueModes() = runTest {
        val edition = GameContext(1,"DND5e",1799,"2024")
        val classes = CatalogueFacet("classes.id",buildJsonObject { put("filter_item_type",9) })
        fun bard(id:Long,status:String,book:Long) = CatalogueItem(
            id,9,"Бард",contentSources=listOf(Book(book,"Книга №$book")),
            compatibility=listOf(Compatibility(edition.sourceVersionId,status))
        )
        val old = bard(4016,"legacy",1)
        val current = bard(6629,"native",2)
        val library = Library(HandbookMetadata(),listOf(old,current).associateBy { it.id })
        val calls = mutableListOf<String>()
        val repo = Catalogue(Transport { path,_,_ ->
            calls+=path
            val rows=if ("allowLegacy=true" in path) listOf(old,current) else listOf(current)
            Response(200,WireJson.encodeToString(buildJsonObject {
                put("items",WireJson.encodeToJsonElement(rows))
            }))
        },Memory())
        for (allowLegacy in listOf(false,true)) {
            val online = catalogueOptions(repo,edition,listOf(classes),null,allowLegacy).getValue(classes.path)
            val offline = catalogueOptions(repo,edition,listOf(classes),library,allowLegacy).getValue(classes.path)
            val expected = if (allowLegacy) setOf(old.id,current.id) else setOf(current.id)
            assertEquals(expected,online.map { it.first.long }.toSet())
            assertEquals(online,offline)
            assertEquals(online.size,online.map { it.second }.distinct().size)
        }
        assertEquals(2,calls.size)
        assertTrue(calls.all { "typeId=9" in it && "sourceVersionId=1799" in it && "contentSourceIds" !in it })
        assertFalse("allowLegacy" in calls.first())
        assertTrue("allowLegacy=true" in calls.last())
    }

    @Test fun legacyScalarAndBooleanFiltersHaveOneEditableRepresentation() {
        val parsed = catalogueFilters("""{"race":123,"class":"456","lvl":0,"kind":"basic","ritual":[null,false],"classes.id":[1,null,2]}""")
        assertEquals(Json.parseToJsonElement("""{"race":[123],"class":["456"],"lvl":[0],"kind":["basic"],"ritual":false,"classes.id":[1,2]}"""),parsed)
        assertEquals(parsed,catalogueFilters(parsed.toString()))
        assertTrue(catalogueFilters("""{"4bad":1,"a.0":3,"path":null,"x":[null],"y":[{}]}""").isEmpty())
    }

    @Test fun arraysUseTypedContainmentAndOnlyOwnerPathsWalkAcrossObjects() {
        val filter = catalogueFilters("""{"k":[7],"owner.id":[3],"flags.set":false}""")
        assertTrue(entry(1,5,"""{"k":"7","owner":[{"id":"3"}]}""").matchesFields(filter))
        assertTrue(entry(1,5,"""{"k":[7],"owner":[{"id":3}]}""").matchesFields(filter))
        assertFalse(entry(1,5,"""{"k":["7"],"owner":[{"id":3}]}""").matchesFields(filter))
        assertFalse(entry(1,5,"""{"k":[7],"owner":{"id":3}}""").matchesFields(filter))
        assertFalse(entry(1,5,"""{"data":[{"key":7}]}""").matchesFields(catalogueFilters("""{"data.key":[7]}""")))
    }

    @Test fun sameNestedSelectionOfflineAndOnline()=runTest {
        val query=catalogueFilters("""{"identity.size":[7,9],"classes.id":[42],"legendary":false,"lvl":[0]}""")
        val row=CatalogueItem(1,5,"Свет",data=Json.parseToJsonElement(
            """{"identity":{"size":[9]},"classes":[{"id":42}],"lvl":0}""").jsonObject)
        assertTrue(row.matchesFields(query))
        assertFalse(row.matchesFields(catalogueFilters("""{"classes.id":[55]}""")))
        assertFalse(row.matchesFields(catalogueFilters("""{"legendary":true}""")))
        assertTrue(catalogueFilters("""{"bad&x":["q"],"a":{},"b":[],"c":[{}]}""").isEmpty())
        var seen=false
        val repository=Catalogue(Transport { path,_,_->
            assertTrue(path.contains("contentSourceIds=2,4"))
            assertTrue(path.contains("filters="+encodeQueryValue(query.toString())))
            seen=true
            Response(200,"""{"items":[]}""")
        },Memory())
        repository.page(GameContext(1,"DND5e",2,"2024"),5,"",null,0,books=setOf(4,2),filters=query)
        assertTrue(seen)
    }

    private val context = GameContext(1, "DND5e", 1, "2014")
    private val edition = listOf(Compatibility(1,"native"))
    private fun entry(id: Long, type: Long, raw: String = "{}") = CatalogueItem(
        id, type, "Запись $id", data = Json.parseToJsonElement(raw).jsonObject, compatibility = edition
    )

    @Test fun pickerCombinesEditionAndAllowedBooksWithNestedFilters() = runTest {
        val scope = CatalogueScope(setOf(7, 9), allowLegacy = true)
        val fields = catalogueFilters("""{"combat.range":[20]}""")
        fun row(id: Long, status: String, book: Long, range: Int = 20) =
            entry(id, 5, """{"combat":{"range":$range}}""").copy(
                compatibility = listOf(Compatibility(1, status)), contentSources = listOf(Book(book, "Том $book")))
        val entries = listOf(row(1,"native",7), row(2,"legacy",7), row(3,"requires_adaptation",7),
            row(4,"unknown",7), row(5,"compatible",9), row(6,"legacy",8), row(7,"native",7,40),
            row(8,"compatible",8).copy(userId=60), row(9,"legacy",8).copy(contentSources=emptyList()))
        val library = Library(HandbookMetadata(), entries.associateBy { it.id })
        fun find(s: CatalogueScope, vararg books: Long) =
            library.filter(1,5,"",books=books.toSet(),filters=fields,sources=s).map { it.id }.toSet()
        assertEquals(setOf(1L,2L,3L,8L,9L), find(scope,7,8))
        assertEquals(setOf(1L,5L,8L), find(scope.copy(allowLegacy=false)))
        assertEquals(setOf(8L,9L), find(scope,8))
        val calls = mutableListOf<String>()
        val repo = Catalogue(Transport { path,_,_-> calls.add(path); Response(200,"""{"items":[]}""") },Memory())
        repo.page(context,5,"",null,0,books=setOf(7,8),filters=fields,sources=scope)
        repo.page(context,5,"test",null,0,books=setOf(8),sources=scope)
        repo.page(context,5,"",null,0)
        assertTrue(calls[0].contains("&contentSourceIds=7&allowLegacy=true&filters="))
        assertTrue(calls[1].contains("&contentSourceIds=&allowLegacy=true"))
        assertFalse(calls.last().contains("contentSourceIds") || calls.last().contains("allowLegacy"))
    }

    @Test fun settingsPatchPreservesExistingSheetAndUnknownOptions() {
        val scope = CatalogueScope(emptySet(),true)
        for (raw in listOf("""{"values":{"level":2}}""",
            """{"settings":{"other":3,"contentSources":{"future":1}},"values":{"level":2}}""")) {
            val before = Json.parseToJsonElement(raw).jsonObject
            val after = applySheetPatches(before, catalogueScopePatch(before,scope))
            assertEquals(before["values"], after["values"])
            val settings = after.getValue("settings").jsonObject
            val selected = settings.getValue("contentSources").jsonObject
            assertEquals(scope,selected.catalogueScope())
            assertEquals(before["settings"].objectValue()["other"], settings["other"])
            assertEquals(before["settings"].objectValue()["contentSources"].objectValue()["future"], selected["future"])
            assertTrue(catalogueScopePatch(after,scope).isEmpty())
        }
    }

    @Test fun offlinePublicationsIncludeUnpublishedAndPersonalItemsButRespectEdition() {
        val other = listOf(Book(7,"Другая книга"))
        val entries = listOf(entry(1,5),entry(2,5).copy(contentSources=other),
            entry(3,5).copy(userId=4,contentSources=other),entry(4,5).copy(hidden=true),
            entry(5,5).copy(compatibility=listOf(Compatibility(2,"native"))),
            entry(6,5).copy(contentSources=listOf(Book(8,"Выбранная"))))
        val library = Library(HandbookMetadata(),entries.associateBy { it.id })
        assertEquals(listOf(1L,3L,6L),library.filter(1,5,"",books=setOf(8)).map { it.id })
        assertEquals(library.filter(1,5,"",book=8), library.filter(1,5,"",books=setOf(8)))
    }

    @Test fun offlineEffectSourcesFollowBothFormsOfReferences() {
        val rows = listOf(entry(1,5),entry(2,10),entry(3,19),
            entry(11,15,"""{"code":"blinded"}"""),
            entry(12,15,"""{"application_sources":[{"item":1},{"item":{"id":2}}]}"""),
            entry(13,15,"""{"application_sources":[{"item":{"id":3}}]}"""),
            entry(14,15,"""{"application_sources":[{"item":999}]}"""))
        val library = Library(HandbookMetadata(),rows.associateBy { it.id })
        fun find(vararg groups:String) = library.filter(1,15,"",filters=buildJsonObject {
            put("effect_source",JsonArray(groups.map(::JsonPrimitive)))
        }).map { it.id }
        assertEquals(listOf(11L),find("basic"))
        assertEquals(listOf(12L),find("potion"))
        assertEquals(listOf(12L,13L),find("spell","magic_item"))
    }

    @Test fun quickResultsMatchPostgresBeforeTakingEight() {
        val records = listOf(
            entry(15,9).copy(name="Ежовый щит"),
            entry(11,9).copy(name="Ёжовый щит"),
            entry(12,9).copy(name="Ежовый шлем",nameEn="Ward_100%"),
            entry(13,9).copy(name="Ёжовый посох",hidden=true),
            entry(14,9).copy(name="Ежовый жезл",compatibility=listOf(Compatibility(2,"native"))),
            entry(16,9).copy(name="Копьё",nameEn="WardB1000"),
            entry(21,9).copy(name="Ёжовый амулет",userId=101),
            entry(2,7).copy(name="Ёжовый плащ"),
        )
        val words = listOf(Suggest(3,4,"Ёжовый щит",code="light_armor"),
            Suggest(1,4,"Ежовый шлем",code="lightXarmor"),Suggest(2,4,"Ёжовый плащ",code="light_armor_own",userId=101))
        val meta = HandbookMetadata(types=listOf(ItemType(9,"Класс")),suggests=mapOf("4" to words))
        val library = Library(meta,records.associateBy { it.id })
        assertEquals(listOf(21L,11L,12L,15L),library.quickItems(1,"  ёЖОВЫЙ  ").map { it.id })
        assertEquals(listOf(21L,12L,11L,15L),library.filter(1,9,"еЖовый").map { it.id })
        for (term in listOf("100%","WARD_")) assertEquals(12L,library.quickItems(1,term).single().id)
        assertEquals(16L,library.quickItems(1,"КОПЬЕ").single().id)
        assertEquals(listOf(2L,3L),library.quickWords("LIGHT_").map { it.id })
        assertEquals(listOf(2L,1L,3L),library.quickWords(" ежовый ").map { it.id })
        val many = (50L downTo 30L).map { entry(it,9).copy(name="Тест",userId=if(it==50L)101L else null) }
        val crowded = Library(meta.copy(suggests=mapOf("4" to many.map { Suggest(it.id,4,it.name) })),many.associateBy { it.id })
        assertEquals(listOf(50L)+(30L..36L),crowded.quickItems(1,"тест").map { it.id })
        assertEquals((30L..37L).toList(),crowded.quickWords("тест").map { it.id })
    }

    @Test fun sameNameReferencesRemainDistinctAndFindable() {
        val field=CatalogueFacet("classes.id",buildJsonObject { put("filter_item_type",9) })
        val options=field.options(emptyList(),listOf(entry(1,9).copy(name="Бард"),entry(2,9).copy(name="Бард")))
        assertEquals(2,options.map { it.second }.distinct().size)
        assertTrue(Suggest(1,3,"Лёгкая броня",code="light_armor").matchesSearch(" легкая "))
        assertTrue(Suggest(1,3,"Лёгкая броня",code="light_armor").matchesSearch("Armor"))
    }

    @Test fun fullSearchExpandsOnlySaturatedQueriesAndPaginatesEachFamily() = runTest {
        val db=Memory()
        db.cache("index:1",Index(listOf(ItemType(5,"Магия"),ItemType(9,"Классы")),emptyList(),emptyList()))
        val calls=mutableListOf<String>()
        val catalogue=Catalogue(Transport { path,_,_ ->
            calls+=path
            val ids = when {
                path.contains("search-multi") -> if (path.contains("q=short")) 1..8 else 1..30
                path.contains("typeId=9") -> 501..509
                path.contains("offset=500") -> 501..501
                else -> 1..500
            }
            val rows=ids.map { entry(it.toLong(),5) }
            Response(200,WireJson.encodeToString(mapOf("items" to rows)))
        },db)
        assertEquals(8,catalogue.allMatches(context,"short",setOf(7)).size)
        assertEquals(1,calls.size)
        val all=catalogue.allMatches(context,"long",setOf(7))
        assertEquals(509,all.size)
        assertEquals(509,all.distinctBy { it.id }.size)
        assertTrue(calls.any { it.contains("offset=500") })
        assertTrue(calls.all { it.contains("sourceVersionId=1") && it.contains("contentSourceIds=7") })
        catalogue.saveBooks(1,setOf(7,8))
        assertEquals(setOf(7L,8L),catalogue.selectedBooks(1))
        assertTrue(catalogue.selectedBooks(2).isEmpty())
    }
}
