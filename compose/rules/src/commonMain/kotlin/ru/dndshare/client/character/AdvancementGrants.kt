package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*

internal fun appendAdvancementBonus(
    values: MutableMap<String, JsonElement>,
    stat: String,
    delta: Int,
    title: String,
    featKey: String? = null,
) {
    val row = values[stat].objectValue()
    val value = values.storedAbility(stat)
    val score =
        if (value is JsonObject) value
        else
            buildJsonObject {
                put("base", value.number(10))
                put("bonuses", JsonArray(emptyList()))
            }
    val bonus = buildJsonObject {
        put("title", title)
        put("value", delta)
        if (featKey != null) {
            put("name", title)
            put("readonly", true)
            put("sourceFeatKey", featKey)
        }
    }
    values[stat] =
        JsonObject(
            row +
                ("value" to
                    JsonObject(
                        score + ("bonuses" to JsonArray(score["bonuses"].arrayValue() + bonus))
                    ))
        )
}

internal fun applyAdvancementFeat(
    values: MutableMap<String, JsonElement>,
    feat: CatalogueItem,
    choices: JsonObject,
    metadata: HandbookMetadata,
    sheet: CharacterSheet,
    sourceKey: String = "feat:${feat.id}",
    preview: Boolean = false,
) {
    for (increase in featAbilityBonuses(feat, choices)) {
        val stat = increase.stat
        val current =
            sheet
                .copy(data = JsonObject(sheet.data + ("values" to JsonObject(values))))
                .statScore(stat)
        val delta = increase.applyTo(current)
        if (delta > 0) appendAdvancementBonus(values, stat, delta, increase.title, sourceKey)
    }
    val grants = featGrants(feat, choices)
    // Proficiency labels come from the same suggestions captured in the form, not guessed ids.
    val types =
        mapOf("armor_prof" to "3", "weapon_prof" to "4", "tool_prof" to "5", "languages" to "6")
    for ((field, bucket) in
        mapOf(
            "armor_prof" to "Доспехи",
            "weapon_prof" to "Оружие",
            "tool_prof" to "Инструменты",
            "languages" to "Языки",
        )) {
        val ids = grants[field].arrayValue().mapNotNull { it.referenceId() }
        val added =
            metadata.suggests[types[field]]
                .orEmpty()
                .filter { it.id in ids }
                .map { it.value }
        values.grantProficiencies(bucket, added, preview)
    }
    for (id in grants["skill_prof"].arrayValue().mapNotNull { it.referenceId() }) {
        val stat = skillStat(id) ?: continue
        val block = values[stat].objectValue()
        val skills = block["skills"].objectValue()
        val row = skills[id.toString()].objectValue()
        values[stat] =
            JsonObject(
                block +
                    ("skills" to
                        JsonObject(
                            skills +
                                (id.toString() to
                                    JsonObject(
                                        row + ("up" to JsonPrimitive(maxOf(1, row["up"].number())))
                                    ))
                        ))
            )
    }
    for (id in grants["save_prof"].arrayValue()) creationStats.getOrNull(id.number() - 1)?.let {
        stat ->
        values[stat] = JsonObject(values[stat].objectValue() + ("save_up" to JsonPrimitive(true)))
    }
}

internal fun applyAdvancementSpellbook(
    plan: LevelAdvancement,
    values: MutableMap<String, JsonElement>,
    preview:Boolean=false,
) {
    val old = values["spells"].objectValue()
    if (!preview) {
        values["spells"].checkedBookObject()
        old["slot_pools"].checkedBookObject()
        old["tabs"].checkedBookRows()
        old["grants"].checkedBookRows()
    }
    val result = old.toMutableMap()
    val original = spellSlotPools(plan.oldClasses, plan.items)
    val expected = spellSlotPools(plan.classesAfter(), plan.items)
    val pools = old["slot_pools"].objectValue().toMutableMap()
    for (pool in listOf("long_rest", "short_rest")) {
        val rows=SpellPoolRows(pools[pool])
        fun totals(book:JsonObject)=book[pool].arrayValue().associate {
            val row=it.objectValue()
            row["level"].number() to row["total"].number()
        }
        val previous=totals(original)
        val next=totals(expected)
        val changes=mutableMapOf<Int,JsonObject?>()
        var spentToMove=0
        for ((level,total) in previous) {
            val removed=total-(next[level] ?: 0)
            if (removed<=0) continue
            if (!preview) require(rows.editable(level)) { "Проверьте ячейки круга $level перед повышением." }
            val row=rows.rows[level] ?: continue
            val amount=minOf(removed,row["total"].number())
            if (amount==0) continue
            val used=minOf(amount,row["used"].number())
            spentToMove+=used
            val left=row["total"].number()-amount
            changes[level]=if (left==0) null else JsonObject(row+mapOf(
                "total" to JsonPrimitive(left),"used" to JsonPrimitive(row["used"].number()-used)))
        }
        for ((level,total) in next) {
            val added=total-(previous[level] ?: 0)
            if (added<=0) continue
            if (!rows.editable(level)) {
                require(preview) { "Проверьте ячейки круга $level перед повышением." }
                continue
            }
            val row=rows.rows[level] ?: buildJsonObject { put("level",level) }
            val moved=minOf(spentToMove,added)
            spentToMove-=moved
            changes[level]=JsonObject(row+mapOf(
                "total" to JsonPrimitive(row["total"].number()+added),
                "used" to JsonPrimitive(row["used"].number()+moved)))
        }
        if (changes.isNotEmpty()) pools[pool]=rows.rewrite(changes)
        else if (pool !in pools) pools[pool]=JsonArray(emptyList())
    }
    result["slot_pools"] = JsonObject(pools)
    val tabs = old["tabs"].arrayValue().toMutableList()
    val classItem = plan.charClass!!
    val selection=plan.magic
    val rules=selection.rules
    if (rules!=null) {
        val at = tabs.indexOfFirst { it.objectValue()["class_item_id"].referenceId() == classItem.id }
        val tab =
            tabs.getOrNull(at) as? JsonObject
                ?: buildJsonObject {
                    put("key", "class:${classItem.id}")
                    put("name", classItem.name)
                    put("class_item_id", classItem.id)
                    put(
                        "casting_ability",
                        rules.ability.takeIf { it>0 }?.let(::JsonPrimitive)
                            ?: classItem.data["spellcasting_ability"]
                            ?: JsonPrimitive(0),
                    )
                    put("mode", rules.mode)
                    put("spells", JsonArray(emptyList()))
                }
        val selected = selection.selected
        if (!preview && plan.input["spells"]!=null) tab["spells"].checkedBookRows()
        val previous = tab["spells"].arrayValue()
        val next =
            if (plan.input["spells"] == null) tab
            else
                JsonObject(
                    tab +
                        ("spells" to
                            JsonArray(
                                selected.map { id ->
                                    previous.firstOrNull { it.referenceId() == id }
                                        ?: buildJsonObject {
                                            put("id", id)
                                            put("key", if (preview) "preview:$id" else kotlin.uuid.Uuid.random().toString())
                                            put("prepared", tab.text("mode")=="prepared" && selection.circle(id)>0)
                                        }
                                }
                            ))
                )
        if (at < 0) tabs.add(next) else tabs[at] = next
    }
    result["tabs"] = JsonArray(tabs)
    val grants = old["grants"].arrayValue().toMutableList()
    val labels=JsonObject(values).featureChoiceLabels()
    val classKey=selection.tabKey.takeIf { rules!=null || selection.tab.isNotEmpty() }
    val source=plan.subclass ?: classItem
    for (id in plan.classSpellIds(labels)) {
        val grant=classSpellGrant(source,id,classKey)
        if (grants.none {
            val previous=it.objectValue()
            previous.text("key")==grant.text("key") ||
                (classKey!=null && previous.text("tab_key")==classKey && previous.referenceId()==id &&
                    previous["source"].objectValue().text("kind")=="class")
        }) grants.add(grant)
    }
    result["grants"] =
        syncAbilitySpellGrants(
            plan.sheet.copy(data = JsonObject(plan.sheet.data + ("values" to JsonObject(values)))),
            plan.references,
            grants,
        )
    if (old.isNotEmpty() || tabs.isNotEmpty() || result["grants"].arrayValue().isNotEmpty() ||
        pools.values.any { it.arrayValue().isNotEmpty() }) values["spells"]=JsonObject(result)
}
