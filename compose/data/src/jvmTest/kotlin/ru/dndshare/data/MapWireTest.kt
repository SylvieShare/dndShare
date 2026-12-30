package ru.dndshare.data

import kotlinx.serialization.json.*
import kotlin.test.Test
import java.nio.file.Files
import java.nio.file.Path
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.WireJson

class MapWireTest {
    private val floor = TileModel("floor", "Пол", "floor", 2, 1, canStand = true, mountDepth = .125f,
        supportSlots = listOf(Socket(0, 0, 1, 1, .75f, .05f, mapOf("arm" to .25f))),
        placementPoints = listOf(SurfacePoint(.2f, .5f, .5f, GridCell(0, 0))))
    private val wall = TileModel("wall", "Стена", "wall", 1, 1, mountDepth = .125f, mountProfile = "arm")
    private val table = TileModel("writing", "Стол", "object", 1, 1)
    private val base = MapDraft(buildJsonObject {
        put("document", newMapDocument(6, 4)); put("owned", true); put("revision", 2)
    })

    @Test fun exportForServerValidation() {
        val catalog = listOf(floor, wall, table).mapIndexed { i, m ->
            m.copy(id = "00000000-0000-0000-0000-00000000000" + (i + 1))
        }.associateBy { it.id }
        val (ground, high, prop) = catalog.values.toList()
        val scene = MapDraft(base.remote)
            .place(ground, catalog, 1, 1, 90, mirrored = true)
            .place(high, catalog, 1, 2, 0, 1)
            .placeObject("crate", 1, 2, 45, 1f, false, catalog, prop)
            .placeObject("torch", 3, 3, 45, 1f, true, catalog)
            .lighting(true).sun(245, 50, true)
            .light(1, 1, "torch", "#ff914c", 2f, 3f)
            .area("Кладовая", false, true, "#cccccc")
        val key = scene.document.rows("areas").single().getValue("id").jsonPrimitive.content
        val placed = scene.assign(key,"tiles",scene.document.tileViews(catalog).last().id)
        val target = DecalHit(DecalAnchor("tile",scene.document.tileViews(catalog).first().id),
            Vertex(0f,.5f,0f),Vertex(0f,1f,0f))
        val rune = Decal.create(builtinDecals.first { it.name=="Руна" },target)
        val marked = placed.change(placed.document.saveDecal(rune))
        val decorated = marked.change(marked.document.saveDecal(rune.copy(rotation=35f,opacity=.75f),true))
        val move=ModelMove(decorated.document,catalog,"tiles",decorated.document.tileViews(catalog).first().id)
        val draft=move.apply(decorated,GridCell(1,-1))
        val ids=draft.document.tileViews(catalog).map { it.id }.toSet()
        val chosen=ModelSelection(ids)
        val pasted=ModelCopy(draft.document,chosen,catalog).paste(draft,GridCell(4,1))
        val copied=pasted.draft.groupArea(pasted.selection,create="Второй этаж")
        val removed=GroupRemoval(copied.document,ModelSelection(setOf(pasted.selection.tiles.first())),catalog).apply(copied)
        check(removed.undo().document==copied.document)
        val transform=GroupTransform()
        val turned=transform.apply(draft,chosen,catalog,false)
        val mirrored=transform.apply(turned,chosen,catalog,true)
        val data = buildJsonObject {
            put("turn",turned.packet.payload().getValue("patches"))
            put("turned",turned.document)
            put("mirror",mirrored.packet.payload().getValue("patches"))
            put("mirrored",mirrored.document)
            put("copy",copied.packet.payload().getValue("patches"))
            put("copied",copied.document)
            val added=copied.document.tileViews(catalog).first { it.id in pasted.selection.tiles }
            put("surfaceHeight",added.surface(0,copied.document.tileViews(catalog).placements().getValue(added.id).elevation).elevation)
            put("remove",removed.packet.payload().getValue("patches"))
            put("removed",removed.document)
            put("before", draft.remote)
            put("patches", draft.packet.payload().getValue("patches"))
            put("models", WireJson.encodeToJsonElement(catalog))
            put("document", draft.document)
        }
        Files.createDirectories(Path.of("build/test-maps"))
        Files.writeString(Path.of("build/test-maps/structure.json"), data.toString())
        ru.dndshare.testing.verifyRules("map-groups", data)
    }
}
