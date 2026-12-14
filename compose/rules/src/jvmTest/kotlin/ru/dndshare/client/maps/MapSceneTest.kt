package ru.dndshare.client.maps

import kotlinx.serialization.json.*
import kotlin.test.*

class MapSceneTest {
    private val floor = TileModel("floor", "Пол", "floor", 2, 1, canStand = true, mountDepth = .125f,
        supportSlots = listOf(Socket(0, 0, 1, 1, .75f, .05f, mapOf("arm" to .25f))),
        placementPoints = listOf(SurfacePoint(.2f, .5f, .5f, GridCell(0, 0))))
    private val wall = TileModel("wall", "Стена", "wall", 1, 1, mountDepth = .125f, mountProfile = "arm")
    private val table = TileModel("writing", "Стол", "object", 1, 1)
    private val models = listOf(floor, wall, table).associateBy { it.id }
    private val base = MapDraft(buildJsonObject {
        put("document", newMapDocument(6, 4)); put("owned", true); put("revision", 2)
    }).place(floor, models, 1, 1, 90, mirrored = true)

    @Test fun rotatedSocketsFollowMirrorAndMountProfile() {
        val tile = base.document.tileViews(models).single()
        assertEquals(SurfacePoint(1.5f, 2.8f, .375f), tile.surface(0, 0f))
        assertFailsWith<IllegalArgumentException> { base.place(wall, models, 1, 1, 0, 1) }
        val tower = base.place(wall, models, 1, 2, 0, 1)
        val top = tower.document.tileViews(models).placements().values.last()
        assertEquals(.875f, top.elevation)
        assertEquals(setOf(tile.id), top.supports)
        assertFailsWith<IllegalArgumentException> { tower.erase("tiles", tile.id, models) }
    }

    @Test fun occupiedPointsAndAreaReferencesSurviveUndo() {
        val placed = base.placeObject("table", 1, 2, 0, 1f, false, models, table)
        val row = placed.document.rows("objects").single()
        val id = row.getValue("id").jsonPrimitive.content
        val tile = base.document.tileViews(models).single()
        assertEquals(2.8f, row.decimal("y"))
        assertFailsWith<IllegalArgumentException> { placed.placeObject("table", 1, 2, 0, 1f, false, models, table) }
        assertFailsWith<IllegalArgumentException> { placed.erase("tiles", tile.id, models) }
        val area = placed.area("Кладовая", false, true, "#cccccc")
        val key = area.document.rows("areas").single().getValue("id").jsonPrimitive.content
        val assigned = area.assign(key, "objects", id)
        assertFailsWith<IllegalArgumentException> { assigned.erase("objects", id, models) }
        assertEquals(area.document, assigned.undo().document)
        assertEquals(area.document, assigned.assign(key, "objects", id).erase("objects", id, models).undo().document)
    }

    @Test fun lightingLimitsAndInteractiveProps() {
        val scene = base.grid(false).lighting(true).sun(245, 50, true)
            .light(1, 1, "torch", "#ff914c", 2f, 3f)
            .placeObject("chest", 2, 2, 45, 2f, true, models)
        val id = scene.document.rows("objects").single().getValue("id").jsonPrimitive.content
        assertTrue(scene.document.flag("lightingEnabled"))
        assertFalse(scene.toggleObject(id).document.rows("objects").single().flag("open"))
        assertFailsWith<IllegalArgumentException> { scene.light(0, 0, "torch", "#ff914c", 33f, 0f) }
        assertFailsWith<IllegalArgumentException> { scene.sun(1, 90, false) }
    }

    private fun resource(name: String) = requireNotNull(javaClass.getResourceAsStream("/$name.glb")).use { it.readBytes() }

    @Test fun allBuiltInMeshesIncludeTransforms() {
        for (kind in props.keys) {
            val closed = assertNotNull(Geometry.read(resource("$kind-closed")), kind)
            assertTrue(closed.faces.size >= 12)
            if (kind in interactiveProps) assertNotEquals(closed, assertNotNull(Geometry.read(resource("$kind-open"))))
        }
        val stairs = Geometry.read(resource("stairs-closed"))!!.faces
        assertEquals(60, stairs.size)
        assertEquals(.5f, stairs.maxOf { maxOf(it.a.y, it.b.y, it.c.y) }, .00001f)
    }

    @Test fun noPartialOrOversizedMesh() {
        assertNull(Geometry.read(resource("chest-open").copyOf(540)))
        assertNull(Geometry.read(ByteArray(Geometry.MAX_BYTES + 1)))
        assertNull(Geometry.read(resource("maps/box-water-custom").copyOf(1000)))
        val broken = resource("table-closed")
        broken[12] = -1
        broken[15] = 127
        assertNull(Geometry.read(broken))
    }

    @Test fun meshoptGeometryAndQuantizedPositions() {
        for (name in listOf("box-meshopt","box-pbr-basis-lz","box-pbr-uastc","box-water-blend",
            "box-water-mask","maps/box-water-custom","box-unlit","box-lod-green","box-shadow-floor")) {
            val mesh = assertNotNull(Geometry.read(resource(name)),name)
            assertEquals(12,mesh.faces.size,name)
            val vertices = mesh.faces.flatMap { listOf(it.a,it.b,it.c) }
            assertTrue(vertices.all { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() })
            if (name in listOf("box-meshopt","maps/box-water-custom")) {
                for (vertex in vertices) {
                    assertEquals(.5f,kotlin.math.abs(vertex.x),.0001f)
                    assertEquals(.5f,kotlin.math.abs(vertex.y),.0001f)
                    assertEquals(.5f,kotlin.math.abs(vertex.z),.0001f)
                }
                for (face in mesh.faces) {
                    val normal = (face.b-face.a).cross(face.c-face.a)
                    assertEquals(1f,normal.dot(normal),.0001f)
                }
                assertEquals(name.contains("water"),mesh.approximate)
            }
        }
    }

    @Test fun meshDetailPreservesConnectedSurfaceAndBounds() {
        val faces = mutableListOf<Face>()
        for (x in 0..99) for (z in 0..99) {
            val a = Vertex(x.toFloat(),0f,z.toFloat())
            val b = Vertex(x+1f,0f,z.toFloat())
            val c = Vertex(x+1f,0f,z+1f)
            val d = Vertex(x.toFloat(),0f,z+1f)
            faces += Face(a,d,b,123)
            faces += Face(b,d,c,123)
        }
        val reduced = Mesh(faces).simplify(500)
        assertTrue(reduced.approximate)
        assertTrue(reduced.faces.size in 80..500)
        assertTrue(reduced.faces.all { it.a != it.b && it.b != it.c && it.c != it.a })
        assertTrue(reduced.faces.minOf { it.a.x } <= 4f)
        assertTrue(reduced.faces.maxOf { it.c.z } >= 95f)
    }
}
