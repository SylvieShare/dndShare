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
        val facets=catalogueFacets(ItemType(5,"Записи",fields=fields))
        assertEquals(listOf("identity.size","classes.id"),facets.map { it.path })
        assertEquals(19L,facets[0].dictionary)
        assertTrue(facets[0].grouped)
        assertEquals(JsonPrimitive(23L),facets[1].options(emptyList(),listOf(CatalogueItem(23,9,"Бард"))).single().first)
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
}
