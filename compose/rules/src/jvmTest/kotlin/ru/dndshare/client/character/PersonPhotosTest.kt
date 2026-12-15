package ru.dndshare.client.character

import kotlinx.serialization.json.*
import kotlin.test.*

class PersonPhotosTest {
    private val source=Json.parseToJsonElement("""{"url":"/api/storage/images/101","upload_id":101}""").jsonObject
    private val first=galleryEntry("A/a.png",source,source)
    private val next=galleryEntry("b.png",source,source)
    private fun sheet(vararg rows:JsonObject)=CharacterSheet("DND5",1,buildJsonObject {
        put("values",buildJsonObject { put("person_photos",JsonArray(rows.toList()));put("ava",source) })
    },3)

    @Test fun batchIsOrderedAndDoesNotReplaceThePortrait() {
        val current=sheet()
        val updates=current.addPhotos(listOf(first,next))
        assertEquals(listOf("insert","insert"),updates.map { it.op })
        val result=applySheetPatches(current.data,updates)
        assertEquals(sheet(first,next).data,result)
        assertNotEquals(first["uid"],next["uid"])
        assertEquals(JsonPrimitive("a.png"),first["name"])
        val old=current.copy(data=buildJsonObject { put("values",buildJsonObject { put("ava",source) }) })
        assertEquals(result,applySheetPatches(old.data,old.addPhotos(listOf(first,next))))
        assertFailsWith<IllegalArgumentException> { current.addPhotos(listOf(first,first)) }
        assertFailsWith<IllegalArgumentException> { current.copy(templateName="VTM20").addPhotos(listOf(first)) }
    }

    @Test fun staleRemovalCannotDeleteReplacementOrAnotherCopy() {
        val a=sheet(first,next)
        val edit=createSheetEdit(a.data,listOf(a.removePhoto(first)))
        val extra=galleryEntry("B",source,source)
        val remote=sheet(extra,next,first)
        val rebased=assertNotNull(rebaseSheetEdit(edit,remote.data))
        assertEquals(sheet(extra,next).data,applySheetPatches(remote.data,rebased.patches))
        val changed=JsonObject(first+("name" to JsonPrimitive("new")))
        assertNull(rebaseSheetEdit(edit,sheet(changed,next).data))
        assertFailsWith<IllegalArgumentException> { sheet(changed,next).removePhoto(first) }
        assertFailsWith<IllegalArgumentException> { sheet(first,first).removePhoto(first) }
    }
}
