package ru.dndshare.client.maps

import java.nio.file.Files
import java.nio.file.Path
import kotlinx.serialization.json.*
import kotlin.test.*

class MapTagTest {
    @Test fun trimUnicodeWhitespaceAndCountCodePointsInsteadOfCodeUnits() {
        assertEquals(listOf("Лес","Тёмный зал"),normalizeMapTags(listOf(" Лес ","лес","", "Тёмный\u00a0  зал")))
        val icon="🌲".repeat(64)
        assertEquals(listOf(icon),normalizeMapTags(listOf(icon)))
        assertFailsWith<IllegalArgumentException> { normalizeMapTags(listOf(icon+"А")) }
        assertFailsWith<IllegalArgumentException> { normalizeMapTags((0..32).map(Int::toString)) }
    }

    @Test fun exportFilterCasesForVueComparison() {
        val maps=listOf("Башня" to listOf("Лес","подземелье"),"Поляна" to listOf("лес","улица"),
            "Пристань" to listOf("Побережье","Зал"))
        val samples=listOf("" to listOf("лес","подземелье"),"УЛИЦ" to emptyList(),
            " башня " to listOf("ЛЕС")," ЗАЛ" to listOf("побережье"),"лес" to listOf("Улица"),
            "  " to emptyList(),"Зал" to listOf("лес"),"лес подземелье" to emptyList())
        val tags=availableMapTags(maps.flatMap { it.second })
        assertEquals(listOf("Зал","Лес","Побережье","подземелье","улица"),tags)
        fun strings(values:List<String>)=JsonArray(values.map(::JsonPrimitive))
        val checks=buildJsonObject {
            put("maps",buildJsonArray {
                for ((name,entries) in maps) add(buildJsonObject { put("name",name);put("tags",strings(entries)) })
            })
            put("tags",strings(tags))
            put("samples",buildJsonArray {
                for ((q,selected) in samples) add(buildJsonObject {
                    put("query",q)
                    put("selected",strings(selected))
                    put("expected",strings(maps.filter { matchesMapTags(it.first,it.second,q,selected) }.map { it.first }))
                })
            })
        }
        val dir=Path.of("build/test-maps")
        Files.createDirectories(dir)
        Files.writeString(dir.resolve("tags.json"),checks.toString())
        ru.dndshare.testing.verifyRules("map-tags", checks)
    }
}
