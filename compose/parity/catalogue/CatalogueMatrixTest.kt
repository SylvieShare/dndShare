package ru.dndshare.data

import java.io.File
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.model.*

class CatalogueMatrixTest {
    @Test fun downloadedEditionsReturnTheSameIdentifiersAsPostgres() {
        val vectors = requireNotNull(javaClass.getResourceAsStream("/legacy/catalogue-filters.json"))
            .bufferedReader().use { Json.parseToJsonElement(it.readText()).jsonArray.map { it.jsonObject } }
        val editions = Json.parseToJsonElement(File(System.getProperty("creation.matrix")).readText())
            .jsonObject.getValue("editions").jsonArray.map { it.jsonObject }
        assertEquals(setOf("2014","2024"),editions.map { it.text("version") }.toSet())
        for (edition in editions) {
            val version = edition.getValue("id").jsonPrimitive.long
            val rows = edition.getValue("items").jsonArray.map {
                WireJson.decodeFromJsonElement<CatalogueItem>(it)
            }
            val library = Library(HandbookMetadata(),rows.associateBy { it.id })
            val cases = vectors.filter { it.text("edition")==edition.text("version") }
            assertEquals(7,cases.size)
            for (case in cases) {
                assertEquals(version,case.getValue("version").jsonPrimitive.long)
                val type=case.getValue("type").jsonPrimitive.long
                val raw=case.getValue("filters").jsonObject
                val selected=catalogueFilters(raw.toString())
                assertEquals(raw.keys,selected.keys,"Filter lost in $raw")
                val actual=library.filter(version,type,"",filters=selected).map { it.id }.sorted()
                assertEquals(case.getValue("expected").jsonArray.map { it.jsonPrimitive.long },actual,"$version $raw")
            }
        }
    }
}
