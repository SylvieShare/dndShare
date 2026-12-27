package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.model.*

class CatalogueEditsTest {
    private val context = GameContext(1,"DND5e",2,"2024")
    private val player = User(11,"Гость")
    private val admin = player.copy(roles=listOf("ADMIN"))
    private val curator = player.copy(roles=listOf("HANDBOOK_ADMIN"))
    private val type = ItemType(3,"Способность")
    private val personal = CatalogueItem(81,3,"Воля",userId=11,data=buildJsonObject {
        put("extra",buildJsonObject { put("variant",3) })
    },changedAt="2026-01-03T02:04:00Z")
    private val shared = personal.copy(userId=null)

    private fun edits(user: User?,http: Transport) = CatalogueEdits(http,Catalogue(http,Memory()),user)

    @Test fun writesUseObservedVersionAndRecognizeALostAcknowledgement()=runTest {
        var current=personal
        var puts=0
        val service=edits(player,Transport { path,method,_ ->
            if (method=="GET") Response(200,buildJsonObject { put("items",WireJson.encodeToJsonElement(listOf(current))) }.toString())
            else {
                assertEquals("/api/items/81?expectedVersion=2026-01-03T02%3A04%3A00Z",path)
                puts++
                current=personal.copy(name="Новая",changedAt="2026-01-03T02:05:00Z")
                Response(0)
            }
        })
        val form=ItemForm.from(personal).copy(name="Новая")
        assertFailsWith<Problem> { service.save(context,type,personal,form) }
        assertEquals(81L,service.save(context,type,personal,form))
        assertEquals(1,puts)
        val conflict=assertFailsWith<EditConflict> {service.save(context,type,personal,form.copy(name="Другая"))}
        assertEquals(FieldDifference(listOf(JsonPrimitive("name")),JsonPrimitive("Другая"),JsonPrimitive("Новая")),conflict.differences.single())
        assertEquals(1,puts)
    }

    @Test fun writeCapabilitiesArePerRecordAndDifferentForDictionaries() = runTest {
        val never = Transport { _,_,_ -> error("no network") }
        val guest = edits(null,never)
        val mine = edits(player,never)
        val broad = edits(admin,never)
        val catalog = edits(curator,never)
        assertFalse(guest.canEdit(personal))
        assertTrue(mine.canEdit(personal))
        assertFalse(mine.canEdit(personal.copy(userId=13)))
        assertFalse(mine.canEdit(shared))
        assertTrue(broad.canEdit(shared))
        assertFalse(broad.canDelete(shared))
        assertTrue(catalog.canDelete(shared))
        assertTrue(catalog.canPublish(11))
        assertFalse(catalog.canPublish(null))
        val word = Suggest(42,1,"Кость")
        assertFalse(broad.canEdit(word))
        assertTrue(catalog.canEdit(word))
        assertFailsWith<IllegalArgumentException> { mine.delete(shared) }
        assertFailsWith<IllegalArgumentException> { mine.publish(personal) }
        assertFailsWith<IllegalArgumentException> { mine.word(1,word,WordForm("Другой вариант")) }
        assertFailsWith<IllegalArgumentException> { guest.save(context,type,null,ItemForm("Личная")) }
    }

    @Test fun cannotOverwriteNewerContentAndNeverSendsImplicitScopeChanges() = runTest {
        val bodies=mutableListOf<JsonObject>()
        var actual=personal
        val api=Transport { path,method,text ->
            if (method=="GET") {
                assertTrue(path.startsWith("/api/items/by-ids?ids=81"))
                Response(200,buildJsonObject { put("items",WireJson.encodeToJsonElement(listOf(actual))) }.toString())
            } else {
                bodies += WireJson.parseToJsonElement(requireNotNull(text)).jsonObject
                if (method=="POST") Response(200,"""{"id":97}""") else Response(204)
            }
        }
        val service=edits(player,api)
        val next=ItemForm.from(personal).copy(name="Сила")
        service.save(context,type,personal,next)
        assertEquals(personal.data,bodies.single()["data"])
        assertFalse("compatibility" in bodies.single() || "contentSourceIds" in bodies.single())
        actual=personal.copy(name="Новая версия")
        assertEquals(409,assertFailsWith<Problem> { service.save(context,type,personal,next) }.status)
        assertEquals(1,bodies.size)
        assertEquals(97L,service.save(context,type,null,next.copy(books=listOf(1))))
        assertTrue("compatibility" in bodies.last())
        assertFalse("contentSourceIds" in bodies.last())
    }
}
