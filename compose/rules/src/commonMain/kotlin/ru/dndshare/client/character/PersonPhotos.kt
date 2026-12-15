package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import kotlin.uuid.Uuid

private val galleryPath=sheetPath("values","person_photos")

fun galleryEntry(name:String,full:JsonObject,thumbnail:JsonObject):JsonObject=buildJsonObject {
    fun resource(source:JsonObject,id:String,url:String) {
        val key=requireNotNull(source.text("upload_id").toLongOrNull()?.takeIf { it>0 })
        require(source.text("url").isNotBlank())
        put(id,key)
        put(url,source.text("url"))
    }
    put("uid",Uuid.random().toString())
    put("name",name.substringAfterLast('/').substringAfterLast('\\').filterNot { it.isISOControl() }.trim())
    resource(full,"imageId","url")
    resource(thumbnail,"thumbnailId","thumbnailUrl")
}

private fun JsonObject.photoPath():List<JsonElement> {
    val uid=text("uid")
    require(uid.isNotBlank()) { "У фотографии нет идентификатора." }
    return galleryPath+sheetSelector("uid",JsonPrimitive(uid))
}

/** The first write on older sheets establishes the collection. All subsequent
 * writes address a single stable ID, regardless of sorting or other attachments. */
fun CharacterSheet.addPhotos(entries:List<JsonObject>):List<SheetPatch> {
    require(templateName=="DND5" && entries.isNotEmpty())
    val photos=values["person_photos"]
    require(photos==null || photos==JsonNull || photos is JsonArray) { "Неизвестный формат галереи." }
    val seen=photos.arrayValue().mapTo(mutableSetOf()) { it.objectValue().text("uid") }
    for (entry in entries) {
        require(entry.text("uid").isNotBlank() && seen.add(entry.text("uid"))) { "Фотография уже есть в галерее." }
        require(entry.text("url").isNotBlank() && entry["imageId"].referenceId()?.let { it>0 }==true)
    }
    return if (photos !is JsonArray) listOf(SheetPatch(path=galleryPath,value=JsonArray(entries)))
    else entries.map { SheetPatch("insert",it.photoPath(),it) }
}

fun CharacterSheet.removePhoto(expected:JsonObject):SheetPatch {
    val path=expected.photoPath()
    require(templateName=="DND5" && sheetValue(data,path)==expected) {
        "Фотография изменилась. Откройте её заново."
    }
    return SheetPatch("remove",path)
}
