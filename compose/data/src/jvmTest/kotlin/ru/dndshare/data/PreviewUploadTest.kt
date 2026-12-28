package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import ru.dndshare.client.maps.MapDraft
import kotlin.test.*

class PreviewUploadTest {
    @Test fun previewEligibilityAndMetadataAreBoundToOwnerAndRevision() {
        val hash="1".repeat(64)
        val row=MapSummary("room","Порт",1,0,8.0,6.0,true,false,revision=3,previewSignature=hash)
        assertNull(row.copy(owned=false,subscribed=true).previewTarget())
        assertNull(row.copy(previewUrl="/old").previewTarget())
        assertNull(row.copy(previewSignature="").previewTarget())
        assertNotNull(row.copy(previewUrl="/old",previewStale=true).previewTarget())
        val base=buildJsonObject { put("id","room");put("owned",true);put("name","Порт");put("previewUrl","/old") }
        val metadata=buildJsonObject { put("id","room");put("revision",3);put("previewSignature",hash);put("owned",false) }
        val map=SavedMap(MapDraft(mapWithPreviewMetadata(base,metadata,3)))
        assertEquals(row.previewTarget(),map.previewTarget())
        assertNull(map.copy(conflict=true).previewTarget())
        assertNull(map.copy(title="Личные изменения").previewTarget())
        assertNull(mapWithPreviewMetadata(base,metadata,4)["previewSignature"])
        assertNull(mapWithPreviewMetadata(base,null,3)["previewUrl"])
    }

    @Test fun previewRejectsSupersededIncompleteAndCancelledWork()=runTest {
        val hash="a".repeat(64)
        val target=PreviewTarget("map-1",1,hash)
        val input="RIFF----WEBP".encodeToByteArray()
        var actual=hash
        var existing=""
        var sent=0
        val maps=Maps(Transport { path,_,_->
            assertEquals("/api/maps/map-1/preview-context",path)
            Response(200,"""{"signature":"$actual","models":[],"document":{},"previewUrl":"$existing"}""")
        },Memory())
        val photos=Photos(PhotoUpload { _,destination->
            sent++
            Response(200,"""{"previewUrl":"${destination.path}"}""")
        })
        assertNull(maps.updatePreview(target,photos) { null })
        actual="b".repeat(64)
        assertNull(maps.updatePreview(target,photos) { error("superseded") })
        actual=hash
        existing="/api/maps/map-1/preview?signature="+hash
        assertEquals(existing,maps.updatePreview(target,photos) { error("already stored") })
        existing=""
        val started=CompletableDeferred<Unit>()
        val pending=launch { maps.updatePreview(target,photos) { started.complete(Unit);awaitCancellation() } }
        started.await()
        pending.cancelAndJoin()
        assertEquals(0,sent)
        assertNotNull(maps.updatePreview(target,photos) { input })
        assertEquals(1,sent)
    }

    @Test fun previewRequiresExpectedSignatureAndWebp()=runTest {
        val signature="a".repeat(64)
        val input="RIFF----WEBP".encodeToByteArray()
        val path="/api/maps/map-1/preview?signature="+signature
        var sent=0
        val photos=Photos(PhotoUpload { bytes,destination->
            assertTrue(destination.webp)
            assertContentEquals(input,bytes)
            assertEquals(path,destination.path)
            sent++
            Response(200,"""{"previewUrl":"$path"}""")
        })
        assertFailsWith<IllegalArgumentException>{photos.mapPreview("../other",signature,input)}
        assertFailsWith<IllegalArgumentException>{photos.mapPreview("map-1","bad",input)}
        assertFailsWith<IllegalArgumentException>{photos.mapPreview("map-1",signature,"other".encodeToByteArray())}
        assertEquals(path,photos.mapPreview("map-1",signature,input))
        assertEquals(1,sent)
        val stale=Photos(PhotoUpload { _,_->Response(409) })
        assertEquals(409,assertFailsWith<Problem>{stale.mapPreview("map-1",signature,input)}.status)
        val bad=Photos(PhotoUpload { _,_->Response(200,"""{"previewUrl":"https://other.invalid"}""") })
        assertEquals(502,assertFailsWith<Problem>{bad.mapPreview("map-1",signature,input)}.status)
    }
}
