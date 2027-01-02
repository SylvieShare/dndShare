package ru.dndshare.preview

import kotlinx.coroutines.*
import ru.dndshare.client.maps.*
import ru.dndshare.preview.maps.*
import kotlin.test.*

class ModelSourceTest {
    private val id="00000000-0000-0000-0000-000000000022"
    private val lod="/api/maps/models/$id/lod?sha="+"a".repeat(64)
    private val render=lod.replace("/lod?","/render?")
    private val model=TileModel(id,"Пол","floor",1,1,lodUrl=lod,renderUrl=render)
    @Test fun modelResolutionHasAStableKeyAndZoomBand() {
        assertFalse(detailedModels(71f,null,false))
        assertTrue(detailedModels(72f,null,false))
        assertTrue(detailedModels(64f,true,false))
        assertFalse(detailedModels(63f,true,false))
        assertFalse(detailedModels(79f,false,false))
        assertTrue(detailedModels(80f,false,false))
        assertFalse(detailedModels(300f,true,true))
        val doc=kotlinx.serialization.json.Json.parseToJsonElement("""{"tiles":[{"modelId":"$id"}]}""") as kotlinx.serialization.json.JsonObject
        assertEquals(listOf(lod,render),sceneSources(doc,mapOf(id to model),false)[lod])
        assertEquals(listOf(render,lod),sceneSources(doc,mapOf(id to model),true)[lod])
    }

    @Test fun reloadingTheCatalogueKeepsTheBrushUuidAndUsesTheCurrentModel() {
        val selected=BrushTool.Tile(model)
        val current=model.copy(name="Новый пол",width=2,lodUrl=lod.replace("a".repeat(64),"b".repeat(64)))
        assertEquals(BrushTool.Tile(current),selected.currentModel(mapOf(id to current)))
        assertNull(selected.currentModel(mapOf(id to current.copy(hidden=true))))
        assertNull(selected.currentModel(mapOf(id to current.copy(tileType="object"))))
        assertNull(selected.currentModel(emptyMap()))
    }

    @Test fun missingOrCorruptLodCanUseRenderButCancellationStopsLoading()=runBlocking {
        val sources=model.geometrySources()
        assertEquals(listOf(lod,render),sources)
        assertEquals(render,loadGeometry(sources) { if (it==lod) error("offline") else it })
        assertEquals(render,loadGeometry(sources) { if (it==lod) null else it })
        val calls=mutableListOf<String>()
        assertFailsWith<CancellationException> { loadGeometry<String>(sources) { calls+=it;throw CancellationException() } }
        assertEquals(listOf(lod),calls)
        assertEquals(listOf(render),model.copy(assetBytes=mapOf("lod" to 9000000L)).geometrySources())
        assertTrue(model.copy(lodUrl=lod.substringBefore('?'),renderUrl="https://other.invalid/file").geometrySources().isEmpty())
    }
}
