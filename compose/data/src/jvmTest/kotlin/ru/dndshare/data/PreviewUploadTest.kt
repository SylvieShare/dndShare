package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlin.test.*

class PreviewUploadTest {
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
