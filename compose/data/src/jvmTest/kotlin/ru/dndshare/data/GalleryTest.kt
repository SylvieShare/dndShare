package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class GalleryTest {
    private val raw=byteArrayOf(-119,80,78,71,13,10,26,10)+ByteArray(16).apply { this[11]=90;this[15]=110 }
    @Test fun allowedAddressesAndIndependentThumbnailSize()=runTest {
        var path="/api/storage/images/10"
        var calls=0
        val photos=Photos(PhotoUpload { _,target ->
            assertEquals("/api/storage/images",target.path)
            assertFalse(target.creationIcon)
            calls++
            Response(200,"""{"upload_id":10,"url":"$path"}""")
        })
        assertEquals(JsonPrimitive(10),photos.galleryImage(raw,true)["upload_id"])
        val large=raw.copyOf().apply { this[18]=8 }
        assertFailsWith<Problem> { photos.galleryImage(large,true) }
        assertEquals(1,calls)
        assertEquals(JsonPrimitive(path),photos.galleryImage(large,false)["url"])
        for (invalid in listOf("/api/storage/images/11","/api/user","https://example.com/image")) {
            path=invalid
            assertEquals(502,assertFailsWith<Problem> { photos.galleryImage(raw,false) }.status)
        }
    }

    @Test fun preserveCachedImageAndRejectUntrustedReferencesBeforeFetch()=runTest {
        val db=Memory()
        val media=ArtworkCache(db)
        var calls=0
        suspend fun load(url:String,small:Boolean) = media.photo(url,small,{ calls++;raw }) { it }
        for (small in listOf(true,false,true,false)) assertContentEquals(raw,load("/api/storage/images/10",small))
        assertEquals(2,calls)
        assertFailsWith<IllegalArgumentException> { load("/api/account",false) }
        assertEquals(2,calls)
        media.clear()
        assertTrue(db.rows.isEmpty())
    }
}
