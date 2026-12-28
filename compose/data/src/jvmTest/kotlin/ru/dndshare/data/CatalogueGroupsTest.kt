package ru.dndshare.data

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.model.*

class CatalogueGroupsTest {
    private fun item(id: Long, values: String) = CatalogueItem(id,5L,"Запись $id",
        data=Json.parseToJsonElement(values).jsonObject)
    private fun group(path:String,type:String="string")=CatalogueFacet(path,buildJsonObject { put("type",type) })

    @Test fun independentSchemaControlsAndVirtualFilterPath() {
        val fields=Json.parseToJsonElement("""[{"key":"combat","type":"object","fields":[
          {"key":"cr","group":true},{"key":"name","filter":true},
          {"key":"hit_die","type":"dice","group":true,"filter":true,"filter_path":"hit_die.id"}]}]""")
        val controls=catalogueControls(ItemType(6,"Существа",fields=fields))
        assertEquals(listOf("combat.name","hit_die.id"),controls.filters.map { it.path })
        assertEquals(listOf("combat.cr","combat.hit_die"),controls.groups.map { it.path })
    }

    @Test fun nestedRatingsSortFractionsNumericallyAndMissingLast() {
        val rows=listOf("10","1/2","1/4","2","0","1/8","—").mapIndexed { index,raw ->
            item(index.toLong(),"""{"combat":{"cr":"$raw"}}""")
        } + item(50,"{}")
        assertEquals(listOf("0","1/8","1/4","1/2","2","10","—","Не указано"),
            catalogueGroups(rows,group("combat.cr"),emptyList()).map { it.title })
    }

    @Test fun arraysUseFirstGroupWhileFiltersMatchAnyValue() {
        val rows=listOf(item(1,"""{"environment":[4,8]}"""),item(2,"""{"environment":[8,4]}"""),
            item(3,"""{"environment":[]}"""))
        val labels=listOf(JsonPrimitive(4) to "Лес",JsonPrimitive(8) to "Горы")
        val groups=catalogueGroups(rows,group("environment","suggest_array"),labels)
        assertEquals(listOf("Горы","Лес","Среда не указана"),groups.map { it.title })
        assertEquals(listOf(2L,1L,3L),groups.flatMap { it.entries }.map { it.id })
        assertTrue(rows.first().matchesFields(catalogueFilters("""{"environment":[8]}""")))
        assertEquals(rows,catalogueGroups(rows,null,emptyList()).single().entries)
    }

    @Test fun diceAreNormalizedWithoutConflatingUnknownValues() {
        val rows=listOf(item(1,"""{"die":"D10"}"""),item(2,"""{"die":{"sides":8}}"""),
            item(3,"""{"die":"d8"}"""),item(4,"""{"die":6}"""),item(5,"""{"die":"special"}"""))
        val groups=catalogueGroups(rows,group("die","dice"),emptyList())
        assertEquals(listOf("d6","d8","d10","special"),groups.map { it.title })
        assertEquals(listOf(2L,3L),groups[1].entries.map { it.id })
    }
}
