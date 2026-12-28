package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.model.*

class WordSubmissionTest {
    private val icon="""<svg viewBox="0 0 24 24"><circle cx="10" cy="12" r="6"/></svg>"""
    private val form=WordForm("Звезда",svg=icon)
    private val user=User(7,"Игрок")

    @Test fun unchangedWordFormKeepsExistingDraftFormat() {
        val fields=WireJson.encodeToJsonElement(WordForm("Тест")).jsonObject
        assertEquals(setOf("value","code","color","desc"),fields.keys)
        assertEquals(form,WireJson.decodeFromString<WordForm>(WireJson.encodeToString(form)))
    }

    @Test fun onlySafeGeometryIsWrittenAndRenderingRoundTrips() {
        val safe=assertNotNull(DictionaryGlyph.from(icon.replace("<circle","<circle data-other='test'")))
        assertFalse("data-other" in safe.source)
        assertEquals(safe.source,DictionaryGlyph.from(safe.source)?.source)
        assertTrue("currentColor" in safe.source)
        assertTrue("path" in safe.source)
        assertNull(DictionaryGlyph.from(icon.replace("<circle","<circle onclick='event'")))
        assertNull(DictionaryGlyph.from(icon.replace("<circle","<script/><circle")))
        assertNull(DictionaryGlyph.from(icon.replace("r=\"6\"","r=\"-1\"")))
    }

    private class Fixture {
        var current:Suggest?=null
        var uploadStatus=200
        var writeStatus=200
        var loseReply=false
        var staleReply=false
        var creates=0
        var puts=0
        var uploads=0
        private val http=Transport { path,method,raw ->
            when {
                method=="GET" -> {
                    assertEquals("/api/suggest/1",path)
                    Response(200,buildJsonObject { put("items",WireJson.encodeToJsonElement(listOfNotNull(current))) }.toString())
                }
                path.startsWith("/api/handbook/creations/") -> {
                    assertEquals("PUT",method)
                    assertTrue(path.matches(Regex("/api/handbook/creations/[0-9a-f-]{36}/suggest/1")))
                    creates++
                    current=Suggest(8,1,"Звезда",userId=7)
                    Response(200,WireJson.encodeToString(current))
                }
                else -> {
                    assertEquals("PUT",method)
                    assertEquals("/api/suggest/1/8",path)
                    puts++
                    val payload=WireJson.parseToJsonElement(requireNotNull(raw)).jsonObject
                    assertEquals(JsonPrimitive(true),payload["svgChanged"])
                    assertFalse("svg" in payload)
                    if(writeStatus!=200) Response(writeStatus)
                    else {
                        val previous=current
                        val svgId=payload["svgId"]!!.jsonPrimitive.longOrNull
                        current=current!!.copy(svgId=svgId,svg=if(svgId==null)null else "attached")
                        if(loseReply)Response(0) else Response(200,WireJson.encodeToString(if(staleReply)previous else current))
                    }
                }
            }
        }
        fun service(user:User)=CatalogueEdits(http,Catalogue(http,Memory()),user,Photos(PhotoUpload { bytes,target ->
            assertTrue(target.svg)
            assertEquals("/api/suggest/1/8/svg",target.path)
            assertNotNull(DictionaryGlyph.from(bytes.decodeToString()))
            uploads++
            Response(uploadStatus,"""{"svg_id":15}""")
        }))
    }

    @Test fun retryDoesNotRecreateOrRepeatConfirmedUpload()=runTest {
        val fixture=Fixture()
        val service=fixture.service(user)
        val change=WordSubmission(1,null,form)
        var committed=0
        fixture.uploadStatus=503
        assertFailsWith<Problem> { change.submit(service) {committed++} }
        assertEquals(8L,change.savedId)
        assertTrue(change.pendingIcon)
        fixture.uploadStatus=200
        fixture.writeStatus=503
        assertFailsWith<Problem> { change.submit(service) {committed++} }
        fixture.writeStatus=200
        assertEquals(15L,change.submit(service).svgId)
        assertEquals(15L,change.submit(service).svgId)
        assertEquals(1,committed)
        assertEquals(1,fixture.creates)
        assertEquals(2,fixture.uploads)
        assertEquals(2,fixture.puts)
        assertFalse(change.pendingIcon)
    }

    @Test fun anOldResponseIsCheckedAgainstTheStoredWordBeforeCompleting()=runTest {
        val fixture=Fixture()
        fixture.staleReply=true
        val change=WordSubmission(1,null,form)
        assertEquals(15L,change.submit(fixture.service(user)).svgId)
        assertEquals(1,fixture.puts)
        assertEquals(1,fixture.uploads)
    }

    @Test fun lostAttachmentReplyIsRecognizedAndClearNeverUploads()=runTest {
        val fixture=Fixture()
        val service=fixture.service(user)
        val change=WordSubmission(1,null,form)
        fixture.loseReply=true
        assertFailsWith<Problem> { change.submit(service) }
        val added=change.submit(service)
        assertEquals(15L,added.svgId)
        assertEquals(1,fixture.puts)
        fixture.loseReply=false
        assertEquals(409,assertFailsWith<Problem> { WordSubmission(1,added,form.copy(svg="")).submit(service) }.status)
        assertNull(WordSubmission(1,added,form.copy(svg="",previousSvgId=added.svgId)).submit(service).svgId)
        assertEquals(1,fixture.uploads)
        assertEquals(2,fixture.puts)
    }

    @Test fun rejectInvalidOrUnauthorizedReplacementBeforeAnyUpload()=runTest {
        val fixture=Fixture()
        val service=fixture.service(user)
        assertFailsWith<Problem> { WordSubmission(1,null,form.copy(svg="no")).submit(service) }
        val foreign=Suggest(8,1,"Чужая",userId=9)
        assertFailsWith<IllegalArgumentException> { WordSubmission(1,foreign,form).submit(service) }
        assertFailsWith<Problem> { WordSubmission(1,foreign.copy(userId=7),form.copy(color="no")).submit(service) }
        assertEquals(0,fixture.creates+fixture.uploads+fixture.puts)
    }
}
