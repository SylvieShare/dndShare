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
