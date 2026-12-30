package ru.dndshare.client.character.creation

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

/** The menu and the document must use the same list, circle and school limits. */
internal fun CreationContext.spellChoices(catalogueSpells: List<CatalogueItem>): List<CreationChoice> {
    val casting = startingMagic?.rules ?: return emptyList()
    val classId = casting.classId ?: return emptyList()
    val spells = catalogueSpells.filter { item ->
        item.data["classes"].arrayValue().any { it.referenceId() == classId }
    }
    fun choice(key: String, title: String, circle: Int, count: Int?): CreationChoice? {
        if (count == null || count <= 0) return null
        val rows = spells.filter { it.data["lvl"].number() == circle }
        val selected = picked(key).toSet()
        val known = rows.filter { it.id.toString() in selected }
        val blocked = if (circle == 0 || casting.allowedSchools.isEmpty()) emptyMap() else rows.mapNotNull { item ->
            casting.schoolIssue(item, known - item)?.let { item.id.toString() to it }
        }.toMap()
        return CreationChoice(key, title, count, rows.map { it.id.toString() to it.name },
            invalidOptions = blocked, itemOptions = true)
    }
    return listOfNotNull(
        choice("cantrips","Заговоры",0,casting.cantrips),
        choice("spells1","Заклинания первого круга",1,casting.spells),
    )
}

fun creationSpellbook(
    context: CreationContext,
    values: JsonObject,
    stableIds: Boolean = false,
): JsonObject {
    val charClass = context.item("charClass")
    val casting = context.startingMagic?.rules
    val classKey = "class:${charClass?.id}"
    val labels = values.featureChoiceLabels()
    val granted = listOfNotNull(context.item("subclass"), charClass).flatMap { source ->
        source.data.grantedSpellIds(1, labels).map { source to it }
    }.distinctBy { it.second }
    val mode = casting?.mode ?: "known"
    val selected = context.startingSpellChoices.flatMap { choice ->
        val allowed = choice.options.mapTo(hashSetOf()) { it.first }
        context.picked(choice.key).distinct().filter { it in allowed && it !in choice.invalidOptions }
            .take(choice.count).mapNotNull { context.items[it.toLongOrNull()] }
    }
    val tabs =
        if (charClass != null && (casting != null || granted.isNotEmpty()))
            listOf(
                buildJsonObject {
                    put("key", classKey)
                    put("name", charClass.name)
                    put("class_item_id", charClass.id)
                    put("casting_ability", casting?.ability?.takeIf { it in 1..6 }?.let(::JsonPrimitive)
                        ?: charClass.data["spellcasting_ability"] ?: JsonPrimitive(""))
                    put("mode", mode)
                    put("attack_bonus", 0)
                    put("save_bonus", 0)
                    put(
                        "spells",
                        JsonArray(
                            selected.map { item ->
                                buildJsonObject {
                                    put(
                                        "key",
                                        if (stableIds) "preview-spell:" + item.id
                                        else "spell:${kotlin.uuid.Uuid.random()}",
                                    )
                                    put("id", item.id)
                                    put(
                                        "prepared",
                                        mode != "known" &&
                                            !(context.draft.version == "2024" &&
                                                mode == "spellbook") &&
                                            item.data["lvl"].number() > 0,
                                    )
                                }
                            }
                        ),
                    )
                }
            )
        else emptyList()
    val grants = granted.map { (source,id) -> classSpellGrant(source,id,classKey.takeIf { tabs.isNotEmpty() }) }
    val sheet = CharacterSheet("DND5", 0, buildJsonObject { put("values", values) }, 0)
    val synced = syncAbilitySpellGrants(sheet, context.items, grants)
    return buildJsonObject {
        put("schema_version", 2)
        put(
            "slot_pools",
            spellSlotPools(values["classes"].arrayValue().map { it.objectValue() }, context.items),
        )
        put("tabs", JsonArray(tabs))
        put("grants", synced)
    }
}
