package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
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
