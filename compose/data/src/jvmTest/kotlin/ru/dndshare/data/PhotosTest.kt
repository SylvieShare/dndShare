package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class PhotosTest {
    private fun header(width: Int, height: Int): ByteArray = ByteArray(24).apply {
        byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10).copyInto(this)
        for (i in 0..3) {
            this[16 + i] = (width shr (24 - i * 8)).toByte()
            this[20 + i] = (height shr (24 - i * 8)).toByte()
        }
    }

    @Test fun invalidShapesNeverReachStorage() = runTest {
        val photos = Photos(PhotoUpload { _, _ -> error("unexpected request") })
        for (png in listOf(byteArrayOf(), header(900, 900), header(245, 246), header(-3, -3))) {
            assertFailsWith<Problem> { photos.upload(png, true) }
        }
        checkPortrait(header(256, 256), true)
        checkPortrait(header(1024, 1280), false)
    }

    @Test fun uploadIsBoundToCurrentUserAndCreationReceivesOnlyTheIconId() = runTest {
        val storage = Memory()
        var uploads = 0
        val client = Client(Transport { path, _, body ->
            when (path) {
                "/api/user/checkAuth" -> alice
                "/api/chars" -> {
                    val raw = Json.parseToJsonElement(body!!).jsonObject
                    assertEquals(91L, raw.getValue("iconImageUploadId").jsonPrimitive.long)
                    assertFalse(body.contains("secret"))
                    Response(200, """{"uuid":"hero"}""")
                }
                else -> Response(204)
            }
        }, storage, photos = PhotoUpload { _, icon ->
            assertTrue(icon)
            uploads++
            Response(200, """{"upload_id":91,"url":"/api/storage/images/91","key":"secret"}""")
        })
        val bytes = header(128, 128)
        assertFailsWith<Problem> { client.workspace(client.account.state.value).photos.upload(bytes, true) }
        client.account.restore()
        val space = client.workspace(client.account.state.value)
        val image = space.photos.upload(bytes, true)
        assertEquals(setOf("upload_id","url"), image.keys)
        space.characters.create(1L, 1L, JsonObject(emptyMap()), image["upload_id"]!!.jsonPrimitive.long)
        client.account.logout()
        assertFailsWith<kotlinx.coroutines.CancellationException> { space.photos.upload(bytes, true) }
        assertEquals(1, uploads)
    }
}
