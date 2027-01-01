package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class SessionMediaTest {
    private val dm=SessionView(Campaign("table","Побережье","active"),"gm")
    private fun json(raw:String)=Json.parseToJsonElement(raw).jsonObject
    private val note=json("""{"id":7,"name":"Записка","kind":"note","content":"Огонь погас","noteStyle":"letter"}""")

    @Test fun uploadResponsesMustMatchTheSelectedPurposeAndAllowedStorage() = runTest {
        assertTrue(UploadKind.Audio.accepts("audio/ogg"))
        assertTrue(UploadKind.Video.accepts("video/webm"))
        assertFalse(UploadKind.Image.accepts("video/mp4"))
        assertFalse(UploadKind.Image.accepts("image/png\r\nX-Header"))
        assertEquals(15*1024*1024,UploadKind.Image.limitBytes)
        assertEquals(100*1024*1024,UploadKind.Video.limitBytes)
        val canceled=UploadPicker { Response(204) }
        assertNull(canceled.attachment(UploadKind.Video))
        assertFailsWith<IllegalArgumentException> { canceled.attachment(UploadKind.Audio) }
        for (invalid in listOf("""{}""","""{"upload_id":0,"url":"/api/storage/images/0"}""",
            """{"upload_id":9,"url":"/api/storage/images/10"}""","""{"upload_id":9,"url":"/api/storage/videos/9"}""",
            """{"upload_id":9,"url":"https://storage.yandexcloud.net.evil.test/dndshare/file"}""",
            """{"upload_id":9,"url":"https://storage.yandexcloud.net/dndshare/../other/file"}""")) {
            val picker=UploadPicker { Response(200,invalid) }
            assertEquals(502,assertFailsWith<Problem> { picker.attachment(UploadKind.Image) }.status)
        }
        val url="https://storage.yandexcloud.net/dndshare/session-videos/clip.webm"
        val picker=UploadPicker { Response(200,"""{"upload_id":12,"url":"$url"}""") }
        assertEquals(Attachment(12,url),picker.attachment(UploadKind.Video))
        assertEquals(413,assertFailsWith<Problem> { UploadPicker { Response(413) }.attachment(UploadKind.Image) }.status)
    }

    @Test fun storageLinksHaveDistinctPurposes() {
        val root="https://dndshare.ru/api/storage/"
        assertEquals(root+"images/3",presentationAsset(root+"images/3"))
        assertEquals(root+"videos/8",presentationAsset(root+"videos/8"))
        assertNull(presentationAsset("/api/storage/videos/8"))
        assertNull(presentationAsset(root+"images/3/%2e%2e/account"))
        assertNull(printImageAddress(root+"videos/8"))
        assertFalse(bucketAsset("https://storage.yandexcloud.net/dndshare/"))
        assertFalse(bucketAsset("https://storage.yandexcloud.net/dndshare/images/%2e%2e/test"))
        assertTrue(bucketAsset("https://storage.yandexcloud.net/dndshare/images/id.png?signature=abc%2Fdef"))
    }

    @Test fun attachmentAndNoteEditsRemoveIncompatibleFieldsAndKeepRelations() {
        val fields=json("""{"assetId":41,"content":"Записка","noteStyle":"parchment","kind":"video","relations":[{"id":12,"type":"npc"}]}""")
        val media=materialBody(fields)
        assertEquals(JsonNull,media["content"])
        assertEquals(JsonNull,media["noteStyle"])
        assertEquals(fields["assetId"],media["assetId"])
        assertEquals(fields["relations"],media["relations"])
        val text=materialBody(JsonObject(fields+("kind" to JsonPrimitive("text"))))
        assertEquals(JsonNull,text["assetId"])
        assertEquals(JsonNull,text["noteStyle"])
        for (bad in listOf("""{"kind":"note","content":"Текст"}""","""{"kind":"image"}""","""{"kind":"map","assetId":0}"""))
            assertFailsWith<Problem> { materialBody(json(bad)) }
    }

    @Test fun directBroadcastPreservesDisplayChoicesAndRejectsChangedContentOrPlayers()=runTest {
        var current=JsonObject(note+("editVersion" to JsonPrimitive("m7")))
        val writes=mutableListOf<JsonObject>()
        val display=json("""{"mode":"combat","visible":false,"broadcastMusic":true,"displayScale":110,
            "effect":"snow","transition":"fade","revision":9}""")
        val service=Sessions(Transport { path,method,body ->
            when (path) {
                "/api/sessions/table/materials" -> Response(200,"""{"materials":[$current]}""")
                "/api/sessions/table/presentation" -> {
                    if (method=="PUT") writes+=json(requireNotNull(body))
                    Response(200,display.toString())
                }
                else -> error(path)
            }
        },null)
        assertFailsWith<IllegalArgumentException> { service.showMaterial(dm.copy(myRole="player"),note) }
        service.showMaterial(dm,note)
        val sent=writes.single()
        assertEquals(JsonPrimitive("material"),sent["mode"])
        assertEquals(JsonPrimitive(true),sent["visible"])
        assertEquals(JsonPrimitive(7),sent["materialId"])
        assertNull(sent["revision"])
        assertEquals(JsonPrimitive(9),sent["expectedRevision"])
        assertEquals(JsonPrimitive("m7"),sent["expectedMaterialVersion"])
        val showing=json("""{"mode":"material","visible":true,"materialId":7,"revision":9}""")
        assertFailsWith<Problem> { service.present(dm,showing,note) }
        assertFailsWith<Problem> { service.present(dm,showing,JsonObject(current+("id" to JsonPrimitive(8)))) }
        assertFailsWith<Problem> { service.present(dm,JsonObject(showing-"revision"),current) }
        for (key in listOf("broadcastMusic","displayScale","effect","transition")) assertEquals(display[key],sent[key])
        current=JsonObject(note+("content" to JsonPrimitive("Секрет")))
        assertEquals(409,assertFailsWith<Problem> { service.showMaterial(dm,note) }.status)
        assertEquals(1,writes.size)
    }

    @Test fun quickDisplayCommandsHoldSeparateVersionsForTheScreenAndMaterial()=runTest {
        val sent=mutableListOf<JsonObject>()
        val service=Sessions(Transport { path,method,body ->
            assertEquals("/api/sessions/table/presentation",path)
            assertEquals("PUT",method)
            sent+=json(requireNotNull(body))
            Response(200,"{}")
        },null)
        val before=json("""{"revision":7,"mode":"material","visible":true,"materialId":41,
            "material":{"id":41,"editVersion":"letter-41"},"effect":"snow","displayScale":110,
            "transition":"cut","broadcastMusic":true,"showHealth":false}""")
        service.presentationCommand(dm,before,PresentationCommand.Blackout)
        val hidden=JsonObject(before+mapOf("visible" to JsonPrimitive(false),"revision" to JsonPrimitive(8)))
        service.presentationCommand(dm,hidden,PresentationCommand.Resume)
        service.presentationCommand(dm,hidden,PresentationCommand.RemoveMaterial)
        assertEquals(JsonPrimitive(7),sent[0]["expectedRevision"])
        assertEquals(JsonPrimitive(false),sent[0]["visible"])
        assertEquals(JsonPrimitive(41),sent[0]["materialId"])
        assertNull(sent[0]["expectedMaterialVersion"])
        assertEquals(JsonPrimitive(8),sent[1]["expectedRevision"])
        assertEquals(JsonPrimitive("letter-41"),sent[1]["expectedMaterialVersion"])
        assertEquals(JsonPrimitive(true),sent[1]["visible"])
        assertEquals(JsonPrimitive("idle"),sent[2]["mode"])
        assertEquals(JsonNull,sent[2]["materialId"])
        assertEquals(JsonPrimitive("none"),sent[2]["effect"])
        assertEquals(JsonPrimitive("fade"),sent[2]["transition"])
        for (command in sent) {
            assertEquals(JsonPrimitive(110),command["displayScale"])
            assertEquals(JsonPrimitive(true),command["broadcastMusic"])
            assertEquals(JsonPrimitive(false),command["showHealth"])
        }
        assertEquals(409,assertFailsWith<Problem> {
            service.presentationCommand(dm,JsonObject(hidden-"material"),PresentationCommand.Resume)
        }.status)
        assertEquals(3,sent.size)
    }

    @Test fun imageAndVideoUseExistingServerIdsAndNoPrivateUrls()=runTest {
        val sent=mutableListOf<JsonObject>()
        val story=Story(Transport { path,method,body ->
            assertEquals("/api/sessions/table/materials",path)
            assertEquals("POST",method)
            sent+=json(requireNotNull(body))
            Response(200,"""{"id":73}""")
        },dm)
        for (type in listOf("image","map","video")) {
            val record=json("""{"kind":"$type","name":"Маяк","assetId":21,"assetUrl":"/api/storage/images/21",
               "content":"Черновой текст","noteStyle":"arcane"}""")
            assertEquals(73L,story.save(StoryKind.Material,null,null,record))
            val payload=sent.last()
            assertEquals(JsonPrimitive(21),payload["assetId"])
            assertNull(payload["assetUrl"])
            assertEquals(JsonNull,payload["content"])
        }
    }

    @Test fun renameKeepsLatestCaptionButReplacingContentNeedsReview()=runTest {
        val old=json("""{"id":7,"name":"Письмо","kind":"image","assetId":41,"caption":"Старая подпись"}""")
        var remote=json("""{"id":7,"name":"Письмо","kind":"note","content":"Знак","noteStyle":"letter","caption":"Новая подпись","editVersion":"current-7"}""")
        val sent=mutableListOf<JsonObject>()
        val story=Story(Transport { path,method,body ->
            if (method=="GET") Response(200,"""{"materials":[$remote]}""")
            else {
                assertTrue(path.endsWith("/materials/7?expectedVersion=current-7"),path)
                sent+=json(requireNotNull(body))
                Response(200)
            }
        },dm)
        story.save(StoryKind.Material,null,old,json("""{"name":"От капитана"}"""))
        assertEquals(remote["caption"],sent.single()["caption"])
        assertEquals(remote["content"],sent.single()["content"])
        remote=JsonObject(old+("caption" to JsonPrimitive("Исправление")))
        val text=json("""{"kind":"text","content":"Письмо из порта"}""")
        assertEquals(409,assertFailsWith<Problem> { story.save(StoryKind.Material,null,old,text) }.status)
        assertEquals(1,sent.size)
    }

    @Test fun anOldPickerCannotAttachFilesAfterAuthChanges()=runTest {
        val db=Memory()
        val (client,_)=login(Transport { path,_,_ ->
            if (path.endsWith("checkAuth")) alice else error(path)
        },db)
        var calls=0
        val picker=UploadPicker { calls++;Response(204) }
        assertNull(client.bindUploads(picker,AccountState()))
        val state=client.account.state.value
        val selected=requireNotNull(client.bindUploads(picker,state))
        assertEquals(204,selected.upload(UploadKind.Audio).status)
        client.account.rejected(state.revision)
        assertFailsWith<kotlinx.coroutines.CancellationException> { selected.upload(UploadKind.Video) }
        assertEquals(1,calls)
    }
}
