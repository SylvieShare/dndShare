package ru.dndshare.data

import kotlinx.serialization.json.*
import kotlin.time.Instant
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

enum class EventCategory(val title:String) {
    Interaction("Общение"),Dice("Броски"),Character("Персонаж"),Combat("Бой"),Story("Сюжет"),
    Magic("Магия"),Exchange("Обмен"),Other("Прочее")
}

enum class EventAuthor(val title:String) { All("Все"), Owner("Мастер"), Players("Игроки") }

data class ChronicleFilter(
    val author:EventAuthor=EventAuthor.All,val actor:String="",val categories:Set<EventCategory> = emptySet(),
) {
    val size get()=(if (author==EventAuthor.All) 0 else 1)+(if(actor.isBlank()) 0 else 1)+categories.size
    fun accepts(row:ChronicleEntry):Boolean =
        (author==EventAuthor.All || (author==EventAuthor.Owner)==row.master) &&
        (actor.isBlank() || actor==row.actor) &&
        (categories.isEmpty() || categories.any { it in row.categories })
}

data class ChronicleEntity(val key:String,val name:String,val itemId:Long?=null)

private fun entity(type:String,action:String,data:JsonObject):ChronicleEntity? {
    if (type=="dice_roll" && action=="Инициатива") return ChronicleEntity("initiative",action)
    val source=data["source"].objectValue()
    val item=source["itemId"].referenceId() ?: data["itemId"].referenceId() ?: data["spellId"].referenceId()
    if (item!=null && item>0) return ChronicleEntity("item:$item",source.text("name").ifBlank {
        data.text("itemName").ifBlank { data.text("spellName") }
    },item)
    val ability=data["ability"].objectValue()
    if (ability.isNotEmpty()) return ChronicleEntity("ability:"+ability.text("id").ifBlank { ability.text("name") },ability.text("name"))
    if (type=="spell_slot_changed") return ChronicleEntity("spell-slots","Ячейки заклинаний")
    val resource=data.text("resourceKey")
    if (resource.isNotBlank()) return ChronicleEntity("resource:$resource",
        data["resourceChanges"].arrayValue().firstOrNull().objectValue().text("name").ifBlank { "Ресурс" })
    return null
}

private fun categories(type:String,data:JsonObject)=buildSet {
    add(when(type) {
        "chat_message","rps_challenge" -> EventCategory.Interaction
        "dice_roll" -> EventCategory.Dice
        "rest_completed","spell_used","spell_slot_changed","feature_action_effect","item_spent","item_added",
        "item_removed","hp_changed","item_transfer","money_transfer","entry_added","resource_used",
        "feature_state","status_effect" -> EventCategory.Character
        "encounter_started","encounter_finished","encounter_ended","damage_applied" -> EventCategory.Combat
        "chapter_started" -> EventCategory.Story
        else -> EventCategory.Other
    })
    if (type=="spell_used" || type=="spell_slot_changed" || data["savingThrow"] is JsonObject || data["sequence"] is JsonObject)
        add(EventCategory.Magic)
    if (type=="item_transfer" || type=="money_transfer") add(EventCategory.Exchange)
    if (data["result"] is JsonObject || data["savingThrow"] is JsonObject) add(EventCategory.Dice)
    if (data["impacts"] is JsonArray) add(EventCategory.Combat)
}

class ChronicleEntry(val event:JsonObject) {
    val id=event["id"].referenceId() ?: 0L
    val time=runCatching { Instant.parse(event.text("createdAt")) }.getOrNull()
    val master=event["authorIsSessionOwner"]?.let { it==JsonPrimitive(true) } ?:
        (event["authorUserId"]!=null && event["authorUserId"]==event["sessionOwnerUserId"])
    val author=event.text("authorName")
    private val data=event["data"].objectValue()
    private val type=event.text("type")
    val categories=categories(type,data)
    val marker=data["npcActor"].objectValue()
    val label=marker.text("name").ifBlank { event.text("actorName") }.trim()
    private val character=event.text("actorCharUuid").ifBlank { event.text("actorCharId") }
    val actor=when {
        character.isNotBlank() -> "character:$character"
        marker.text("uid").isNotBlank() -> "npc:"+marker.text("uid")
        label.isNotBlank() -> "name:"+label.lowercase()
        else -> "system"
    }
    val actorTitle=listOf(marker.text("letter"),label).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Системные события" }
    val group=listOf(event.text("authorUserId").ifBlank { author.ifBlank { if(master) "owner" else "player" } },
        actor,label,marker.text("letter"),marker.text("color"))
    val entity=entity(type,event.text("action"),data)
    val action:String get() {
        val raw=event.text("action")
        val name=entity?.name.orEmpty()
        return when {
            name.isBlank() -> raw
            entity?.key=="initiative" -> ""
            raw==name -> if(type=="dice_roll") "Бросок" else "Использование"
            raw.endsWith(": $name") -> raw.removeSuffix(": $name")
            raw.startsWith("$name: ") -> raw.removePrefix("$name: ")
            raw.startsWith("$name — ") -> raw.removePrefix("$name — ")
            else -> raw.replaceFirst(": $name — "," — ")
        }
    }

    fun visibleTo(view:SessionView):Boolean {
        if (EventCategory.Interaction !in categories || view.master) return true
        val me=view.myCharUuid?.takeIf { it.isNotBlank() } ?: return false
        return me==data.text("senderCharUuid") || me==data.text("recipientCharUuid")
    }
}

data class ChronicleLine(val entry:ChronicleEntry,val startActor:Boolean,val startEntity:Boolean)

class ChronicleIndex(events:List<JsonObject>,view:SessionView) {
    val rows=events.map(::ChronicleEntry).filter { it.id>0 && it.visibleTo(view) }.distinctBy { it.id }
        .sortedWith(compareByDescending<ChronicleEntry> { it.time }.thenByDescending { it.id })
    val actors=rows.distinctBy { it.actor }.sortedWith(compareBy({ it.actor=="system" },{ it.actorTitle.searchKey() }))
        .map { it.actor to it.actorTitle }
    fun lines(filter:ChronicleFilter):List<ChronicleLine> {
        val selected=rows.filter(filter::accepts)
        return selected.mapIndexed { i,row ->
            val previous=selected.getOrNull(i-1)
            val actor=row.group!=previous?.group
            ChronicleLine(row,actor,row.entity!=null && (actor || previous?.entity?.key!=row.entity.key))
        }
    }
}
