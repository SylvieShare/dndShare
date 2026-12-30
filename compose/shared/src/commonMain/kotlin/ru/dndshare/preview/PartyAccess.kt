package ru.dndshare.preview

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import ru.dndshare.client.character.CharacterSheet
import ru.dndshare.client.character.activeUnit
import ru.dndshare.client.character.arrayValue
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
    val sheet:CharacterSheet,
    val refresh:()->Unit,
)

/** The exchange API accepts inventory and weapon stacks by uid. Derive
 * availability from the actual document, including imported sheets. */
internal fun CharacterSheet.partyStacks():Sequence<Pair<String,JsonObject>> = sequence {
    val bag=values["items"].objectValue()
    suspend fun SequenceScope<Pair<String,JsonObject>>.emitRows(key:String,rows:List<JsonElement>) {
        for (row in rows) if (row is JsonObject && row.text("uid").isNotBlank() && row.activeUnit()) yield(key to row)
    }
    emitRows("items",bag["equipped"].arrayValue())
    for (section in bag["sections"].arrayValue()) emitRows("items",section.objectValue()["items"].arrayValue())
    emitRows("weapon",values["weapon"].arrayValue())
}

internal fun CharacterSheet.hasPartyWallet()=values["money"].objectValue()["amounts"].objectValue().isNotEmpty()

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
