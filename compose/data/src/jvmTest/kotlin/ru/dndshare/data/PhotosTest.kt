package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.model.*

class PhotosTest {
    private fun header(width: Int, height: Int): ByteArray = ByteArray(24).apply {
        byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10).copyInto(this)
        for (i in 0..3) {
            this[16 + i] = (width shr (24 - i * 8)).toByte()
            this[20 + i] = (height shr (24 - i * 8)).toByte()
        }
    }

    @Test fun catalogueRetriesOnlyUnconfirmedImagesAndRejectsConcurrentReplacement() = runTest {
        val game = GameContext(1,"DND5e",2,"2024")
        val type = ItemType(8,"Раса")
        var row = CatalogueItem(81,8,"Тест",userId=11,changedAt="v1")
        val writes = mutableListOf<String>()
        val http = Transport { path,method,_ ->
            when (method) {
                "GET" -> Response(200,buildJsonObject { put("items",WireJson.encodeToJsonElement(listOf(row))) }.toString())
                "PUT" -> { writes += path; Response(200,"""{"id":81}""") }
                else -> error("Unexpected write: " + method)
            }
        }
        var offline = true
        val photos = Photos(PhotoUpload { _,target ->
            writes += target.path
            if (target.path.substringBefore('?').endsWith("icon-image")) {
                row = row.copy(iconImageUrl="/api/storage/images/5",changedAt="v2")
                Response(200,"""{"iconImageId":5,"iconImageUrl":"/api/storage/images/5"}""")
            } else if (offline) Response(503)
            else Response(200,"""{"coverImageId":6,"coverImageUrl":"/api/storage/images/6"}""")
        })
        val edits = CatalogueEdits(http,Catalogue(http,Memory()),User(11,"Гость"),photos)
        val form = ItemForm.from(row)
        fun draft(width:Int) = CatalogueSubmission(game,type,null,form,
            mapOf(ItemImage.Cover to header(width,512),ItemImage.Icon to header(256,256)))
        assertFailsWith<Problem> { draft(2049).submit(edits) }
        assertTrue(writes.isEmpty())
        val submission = draft(640)
        assertFailsWith<Problem> { submission.submit(edits) }
        assertEquals(81L,submission.savedId)
        assertEquals(setOf(ItemImage.Cover),submission.pending)
        offline = false
        row = row.copy(coverImageUrl="/api/storage/images/99")
        assertEquals(409,assertFailsWith<Problem> { submission.submit(edits) }.status)
        row = row.copy(coverImageUrl=null)
        assertEquals(81L,submission.submit(edits))
        assertEquals(81L,submission.submit(edits))
        assertTrue(submission.pending.isEmpty())
        assertTrue(writes.first().matches(Regex("/api/handbook/creations/[0-9a-f-]{36}/items")))
        assertEquals(listOf(writes.first(),"/api/items/81/icon-image?expectedVersion=v1","/api/items/81/cover-image?expectedVersion=v2",
            "/api/items/81/cover-image?expectedVersion=v2"),writes)
    }

    @Test fun staleRemovalShowsWhichImageChangedAndNeverDeletesAgain() = runTest {
        val game=GameContext(1,"DND5e",2,"2024")
        val type=ItemType(8,"Раса")
        val original=CatalogueItem(81,8,"Гном",userId=11,changedAt="v1",coverImageUrl="/api/storage/images/1")
        var row=original
        var deletes=0
        val http=Transport { path,method,_ ->
            if (method=="GET") Response(200,buildJsonObject { put("items",WireJson.encodeToJsonElement(listOf(row))) }.toString())
            else {
                assertEquals("DELETE",method)
                assertEquals("/api/items/81/cover?expectedVersion=v1",path)
                deletes++
                row=original.copy(changedAt="v2",coverImageUrl="/api/storage/images/2")
                Response(409,"{}")
            }
        }
        val edits=CatalogueEdits(http,Catalogue(http,Memory()),User(11,"Гость"))
        val submission=CatalogueSubmission(game,type,original,ItemForm.from(original),mapOf(ItemImage.Cover to null))
        repeat(2) {
            val conflict=assertFailsWith<ItemImageConflict> { submission.submit(edits) }
            assertEquals(ItemImage.Cover,conflict.slot)
            assertTrue(conflict.replacement)
            assertFalse(submission.partiallySaved)
        }
        assertEquals(1,deletes)
        row=original.copy(userId=12)
        val owner=assertFailsWith<ItemImageConflict> { submission.submit(edits) }
        assertFalse(owner.replacement)
        assertEquals(1,deletes)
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
            when {
                path=="/api/user/checkAuth" -> alice
                path.startsWith("/api/chars/creation/") -> {
                    val raw = Json.parseToJsonElement(body!!).jsonObject
                    assertEquals(91L, raw.getValue("iconImageUploadId").jsonPrimitive.long)
                    assertFalse(body.contains("secret"))
                    Response(200, """{"uuid":"hero"}""")
                }
                else -> Response(204)
            }
        }, storage, photos = PhotoUpload { _, target ->
            assertTrue(target.creationIcon)
            assertEquals("/api/storage/images",target.path)
            uploads++
            Response(200, """{"upload_id":91,"url":"/api/storage/images/91","key":"secret"}""")
        })
        val bytes = header(128, 128)
        assertFailsWith<Problem> { client.workspace(client.account.state.value).photos.upload(bytes, true) }
        client.account.restore()
        val space = client.workspace(client.account.state.value)
        val image = space.photos.upload(bytes, true)
        assertEquals(setOf("upload_id","url"), image.keys)
        val draft=ru.dndshare.client.character.creation.CreationDraft(editionId=1)
        val checkpoint=space.characters.openWizard(draft)
        checkpoint.save(draft)
        checkpoint.create(space.characters,draft,1,1,JsonObject(emptyMap()),image["upload_id"]!!.jsonPrimitive.long)
        client.account.logout()
        assertFailsWith<kotlinx.coroutines.CancellationException> { space.photos.upload(bytes, true) }
        assertEquals(1, uploads)
    }

    @Test fun changingIconReloadsVersionAndPreservesAccountBoundaries() = runTest {
        var version = 9
        var sent = 0
        val client = Client(Transport { path,method,_ ->
            when (path) {
                "/api/user/checkAuth" -> alice
                "/api/char/abc" -> Response(200,"""{"templateName":"DND5","userId":7,"data":{},"version":$version}""")
                "/api/char/abc/icon-image" -> {
                    assertEquals("DELETE",method)
                    version++
                    Response(200,"{}")
                }
                else -> error(path)
            }
        },Memory(),photos = PhotoUpload { _,target ->
            assertFalse(target.creationIcon)
            assertEquals("/api/char/abc/icon-image",target.path)
            version++
            sent++
            Response(200,"""{"iconImageId":5,"iconImageUrl":"/api/storage/images/5"}""")
        })
        client.account.restore()
        val repo = client.workspace(client.account.state.value).characters
        val before = repo.open("abc")
        val after = repo.icon("abc",before,header(203,203))
        assertEquals(10,after.sheet.version)
        assertEquals(after,repo.cached("abc"))
        assertFailsWith<Problem> { repo.icon("abc",before,header(180,180)) }
        assertEquals(11,repo.icon("abc",after,null).sheet.version)
        assertEquals(1,sent)
        assertFailsWith<IllegalArgumentException> { PhotoDestination.character("../admin") }
    }

    @Test fun catalogueSlotsUseDifferentEndpointsAndCheckPermissionsBeforeUploading() = runTest {
        val sent = mutableListOf<String>()
        val item = CatalogueItem(73,8,"Сказка",userId = 7,changedAt="v1")
        val client = Client(Transport { path,method,_ ->
            when (path) {
                "/api/user/checkAuth" -> alice
                "/api/items/by-ids?ids=73" -> Response(200,"""{"items":[${WireJson.encodeToString(item)}]}""")
                else -> { sent.add("$method $path");Response(204) }
            }
        },Memory(),photos = PhotoUpload { _,target ->
            assertFalse(target.creationIcon)
            sent.add("POST " + target.path)
            val slot = if (target.path.substringBefore('?').endsWith("cover-image")) "cover" else "icon"
            Response(200,"""{"${slot}ImageId":5,"${slot}ImageUrl":"/api/storage/images/5"}""")
        })
        val guest = client.workspace(client.account.state.value)
        assertFailsWith<IllegalArgumentException> { guest.catalogueEdits.artwork(item,true,null) }
        client.account.restore()
        val repo = client.workspace(client.account.state.value).catalogueEdits
        assertFailsWith<Problem> { repo.artwork(item.copy(iconImageUrl="/api/storage/images/3"),false,null) }
        assertFailsWith<Problem> { repo.artwork(item,true,header(2100,300)) }
        for (cover in listOf(true,false)) {
            repo.artwork(item,cover,header(640,350))
            repo.artwork(item,cover,null)
        }
        assertEquals(listOf("POST /api/items/73/cover-image?expectedVersion=v1","DELETE /api/items/73/cover?expectedVersion=v1",
            "POST /api/items/73/icon-image?expectedVersion=v1","DELETE /api/items/73/icon?expectedVersion=v1"),sent)
    }

    @Test fun customDecalRequiresValidUploadAndAnOwnedCatalogueImagePath() = runTest {
        val token="11111111-2222-4333-8444-555555555555"
        var attempts=0
        val photos=Photos(PhotoUpload { _,target ->
            assertEquals("/api/maps/decals",target.path)
            assertEquals("Метка",target.decalName)
            attempts++
            val url=if (attempts==1) "/api/map-decal-images/$token" else "https://example.invalid/any.png"
            Response(201,"""{"id":"$token","name":"Метка","category":"custom","pixelWidth":200,"pixelHeight":100,"imageUrl":"$url"}""")
        })
        assertFailsWith<Problem> { photos.decal(header(2049,10),"Метка") }
        assertFailsWith<IllegalArgumentException> { photos.decal(header(2,2),"  ") }
        assertEquals(2f,photos.decal(header(200,100)," Метка ").aspect)
        assertFailsWith<Problem> { photos.decal(header(200,100),"Метка") }
        assertEquals(2,attempts)
    }
}
