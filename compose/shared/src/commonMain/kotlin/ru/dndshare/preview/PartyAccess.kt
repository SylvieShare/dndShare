package ru.dndshare.preview

import kotlinx.serialization.json.JsonObject
import ru.dndshare.client.character.objectValue
import ru.dndshare.client.model.*

/** Sheet and session UI share a selected session and one request for membership. */
internal data class PartyAccess(
    val character:String,
    val sessions:Request<List<CharacterSession>>,
    val selected:String?,
    val select:(String)->Unit,
    val detached:(String)->Unit,
    val ready:Boolean,
    val version:Long,
    val refresh:()->Unit,
)

internal fun JsonObject.participantName(): String {
    val fields = this["data"].objectValue()["values"].objectValue()
    return fields.text("name").ifBlank { fields.text("char_name") }
        .ifBlank { fields["identity"].objectValue().text("handle") }.ifBlank { text("name") }.ifBlank { "Персонаж" }
}

internal fun JsonObject.participantImage():String? =
    text("iconImageUrl").ifBlank {
        val fields = this["data"].objectValue()["values"].objectValue()
        fields["identity"].objectValue()["avatar"].objectValue().text("url").ifBlank { fields["ava"].objectValue().text("url") }
    }.takeIf { it.isNotBlank() }
