package ru.dndshare.client

import java.io.File
import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*

class OriginMatrixTest {
    @Test fun replayEveryParentBranchAndFeatureLevel() {
        val path = System.getProperty("creation.origins")
        org.junit.Assume.assumeTrue("Requires -PwizardMatrix=baseline", path != null)
        fun read(file: String) = WireJson.parseToJsonElement(File(file).readText())
        val profiles = read(requireNotNull(path)).jsonArray.map { it.jsonObject }
        assertEquals(156, profiles.size)
        assertEquals(setOf("2014","2024"), profiles.map { it.text("version") }.toSet())
        val snapshot = read(System.getProperty("creation.matrix")).jsonObject
        for (edition in snapshot.getValue("editions").jsonArray.map { it.jsonObject }) {
            val version = edition.text("version")
            val rows = edition.getValue("items").jsonArray.map { WireJson.decodeFromJsonElement<CatalogueItem>(it) }
            val draft = CreationDraft(version=version, editionId=edition.getValue("id").jsonPrimitive.long)
            val context = CreationContext(draft, rows, HandbookMetadata(), JsonObject(emptyMap()))
            val groups = profiles.filter { it.text("version")==version }.groupBy { it.getValue("parent").jsonPrimitive.long }
            val parents = context.catalogue.filter { it.typeId == 8L || it.typeId == 9L }
            assertEquals(groups.keys, parents.map { it.id }.toSet(), version)
            assertEquals(22, parents.size)
            val start = System.nanoTime()
            var checks = 0
            for (parent in parents) {
                val race = parent.typeId == 8L
                val cases = groups.getValue(parent.id)
                val label = "$version · ${parent.name}"
                assertEquals(cases.mapNotNull { it["child"].referenceId() }, context.branches(parent).map { it.id }, label)
                for (case in cases) {
                    val child = case["child"].referenceId()
                    val expected = case.getValue("levels").jsonArray.associate { pair ->
                        pair.jsonArray[0].jsonPrimitive.int to pair.jsonArray[1].jsonArray.map { it.jsonPrimitive.long }
                    }
                    var ids = expected.getValue(1)
                    for (level in 1..20) {
                        ids = expected[level] ?: ids
                        assertEquals(ids, context.boundFeatures(race,parent.id,child,level).map { it.id }, "$label · $child · $level")
                        checks++
                    }
                }
            }
            assertEquals(if (version == "2014") 1440 else 1680, checks)
            println("origin replay $version: $checks checks in ${(System.nanoTime()-start)/1000000} ms")
        }
    }
}
