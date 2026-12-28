package ru.dndshare.client.character.creation

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

data class EquipmentPick(
    val key: String,
    val label: String,
    val count: Int,
    val options: List<CatalogueItem>,
)

data class EquipmentBranch(
    val id: String,
    val label: String,
    val items: List<JsonObject>,
    val picks: List<EquipmentPick>,
    val gold: Int,
)

data class EquipmentGroup(val id: String, val label: String, val branches: List<EquipmentBranch>)

data class EquipmentPlan(
    val key: String,
    val fixed: List<JsonObject>,
    val fixedPicks: List<EquipmentPick>,
    val groups: List<EquipmentGroup>,
    val gold: Int,
)

private val equipmentTypes=setOf(1L,2L,12L,13L,14L,19L)
private val nameSeparator = Regex("[^a-zа-я]+")

internal fun CreationContext.classRuleKey(item: CatalogueItem?): String {
    if (item == null) return ""
    val names = listOfNotNull(item.name, item.nameEn).flatMap {
        val normalized = it.trim().lowercase().replace('ё', 'е')
        listOf(normalized) + normalized.split(nameSeparator)
    }.toSet()
    return rules["aliases"].objectValue().entries.firstOrNull { (_, aliases) ->
        aliases.arrayValue().any { it.jsonPrimitive.content in names }
    }?.key ?: (rules["equipment"].objectValue().keys + rules["wealth"].objectValue().keys)
        .firstOrNull { it in names }.orEmpty()
}

internal class EquipmentPool(catalogue: List<CatalogueItem>) {
    private fun normalized(name: String) =
        name.trim().lowercase().replace('ё', 'е').let {
            when (it) {
                "деревянный щит" -> "щит"
                "кожаная броня" -> "кожаный доспех"
                else -> it
            }
        }
    // The full index also contains classes, hidden references and items from excluded books.
    // Resolve both named and numbered grants from the same public equipment pool as the wizard.
    private val equipment=catalogue.filter { it.userId==null && it.typeId in equipmentTypes }
    private val byId=equipment.associateBy { it.id }
    private fun rank(item:CatalogueItem)=
        (if(item.data["available_in_starting_shop"]==JsonPrimitive(true)) 4 else 0) +
            (if(item.typeId==12L) 2 else 0) +
            (if(!item.iconImageUrl.isNullOrBlank() || !item.svg.isNullOrBlank()) 1 else 0)
    private val byName=equipment.groupBy { normalized(it.name) }.mapValues { (_,matches) ->
        matches.minWith(compareByDescending<CatalogueItem>(::rank).thenBy { it.id })
    }
    fun resolve(raw:JsonElement):CatalogueItem? {
        val id=if(raw is JsonPrimitive) raw.referenceId() else raw.objectValue()["item_id"].referenceId()
        if(id!=null)return byId[id]
        val name=if(raw is JsonPrimitive) raw.contentOrNull.orEmpty() else raw.objectValue().text("name")
        return name.takeIf(String::isNotBlank)?.let { byName[normalized(it)] }
    }
}

fun equipmentPlan(context: CreationContext): EquipmentPlan? {
    val key = context.classRuleKey(context.item("charClass"))
    val profile =
        if (context.draft.version == "2024")
            context.item("charClass")?.data?.get("starting_kit").objectValue()
        else context.rules["equipment"].objectValue()[key].objectValue()
    if (profile.isEmpty()) return null
    val pool = context.equipmentPool
    fun entry(raw: JsonElement): JsonObject {
        val item = pool.resolve(raw)
        val row = raw.objectValue()
        return buildJsonObject {
            put("item_id", item?.id?.let(::JsonPrimitive) ?: JsonNull)
            put("name", item?.name ?: (raw as? JsonPrimitive)?.contentOrNull ?: row.text("name"))
            put("count", row["count"].number(1).coerceAtLeast(1))
            put("typeId", item?.typeId ?: 0)
            val params = row["params"].objectValue().toMutableMap()
            if (item?.data?.text("measurement") == "length" && "length_ft" !in params)
                params["length_ft"] = JsonPrimitive(50)
            put("params", JsonObject(params))
        }
    }
    fun picks(raw: JsonElement?) =
        raw.arrayValue().map { value ->
            val row = value.objectValue()
            EquipmentPick(
                row.text("id"),
                row.text("label").ifBlank { "Предмет" },
                row["count"].number(1),
                row["options"].arrayValue().mapNotNull(pool::resolve).distinctBy { it.id },
            )
        }
    return EquipmentPlan(
        key,
        profile["fixed"].arrayValue().map(::entry),
        picks(profile["fixedPicks"]),
        profile["groups"].arrayValue().map { raw ->
            val group = raw.objectValue()
            EquipmentGroup(
                group.text("id"),
                group.text("label"),
                group["options"].arrayValue().map { rawBranch ->
                    val branch = rawBranch.objectValue()
                    EquipmentBranch(
                        branch.text("id"),
                        branch.text("label"),
                        branch["items"].arrayValue().map(::entry),
                        picks(branch["picks"]),
                        branch["gold"].number(),
                    )
                },
            )
        },
        profile["gold"].number(),
    )
}

fun EquipmentGroup.selected(draft:CreationDraft):EquipmentBranch? {
    val option=draft.equipmentChoices[id].objectValue()["optionId"]
    if (option==null || option==JsonNull) return branches.singleOrNull()
    val key=(option as? JsonPrimitive)?.contentOrNull ?: return null
    return branches.firstOrNull { it.id==key }
}

fun EquipmentPick.resolve(value: JsonElement?): CatalogueItem? {
    val id = value.referenceId()
    if (id != null) return options.firstOrNull { it.id == id }
    val name = (value as? JsonPrimitive)?.contentOrNull ?: return null
    return options.firstOrNull { it.name == name }
}

fun selectedEquipment(context: CreationContext): Pair<List<JsonObject>, Int> {
    val plan = equipmentPlan(context) ?: return emptyList<JsonObject>() to 0
    // An explicitly incomplete sheet may skip validation. Never turn a blocked
    // concrete reference into a free-form item on that path.
    val all = mutableListOf<JsonObject>()
    fun grant(rows: List<JsonObject>) {
        all.addAll(rows.filter { context.draft.version != "2024" || it["item_id"].referenceId() != null })
    }
    grant(plan.fixed)
    var gold = plan.gold
    fun collectPicks(group: String, picks: List<EquipmentPick>) {
        val values = context.draft.equipmentChoices[group].objectValue()["picks"].objectValue()
        for (pick in picks) for (id in values[pick.key].arrayValue().take(pick.count)) {
            val item = pick.resolve(id) ?: continue
            all.add(
                buildJsonObject {
                    put("item_id", item.id)
                    put("name", item.name)
                    put("count", 1)
                    put("typeId", item.typeId)
                    put(
                        "params",
                        if (item.data.text("measurement") == "length")
                            buildJsonObject { put("length_ft", 50) }
                        else JsonObject(emptyMap()),
                    )
                }
            )
        }
    }
    collectPicks("__fixed", plan.fixedPicks)
    for (group in plan.groups) {
        val branch=group.selected(context.draft) ?: continue
        grant(branch.items)
        gold += branch.gold
        collectPicks(group.id, branch.picks)
    }
    return all to gold
}

fun equipmentErrors(context: CreationContext): List<String> = buildList {
    if (context.draft.buyEquipment) return@buildList
    val plan = equipmentPlan(context) ?: return@buildList
    fun check(group: String, picks: List<EquipmentPick>) {
        for (pick in picks) {
            val values = context.draft.equipmentChoices[group].objectValue()["picks"]
                .objectValue()[pick.key].arrayValue()
            if (values.size != pick.count || values.any { pick.resolve(it) == null })
                add("${pick.label}: выберите ${pick.count}.")
        }
    }
    fun checkItems(entries:List<JsonObject>) {
        if (context.draft.version!="2024") return
        for (row in entries) if (row["item_id"].referenceId()==null) {
            val label=row.text("name").ifBlank { "Предмет комплекта" }
            add("$label недоступен. Проверьте выбранные книги или выберите другой комплект.")
        }
    }
    checkItems(plan.fixed)
    check("__fixed", plan.fixedPicks)
    for (group in plan.groups) {
        val branch=group.selected(context.draft)
        if (branch==null) add("Выберите комплект снаряжения.") else {
            checkItems(branch.items)
            check(group.id,branch.picks)
        }
    }
}

fun backgroundEquipment(context: CreationContext): Pair<List<JsonObject>, Map<String, Int>> {
    val data = context.item("background")?.data ?: return emptyList<JsonObject>() to emptyMap()
    if (context.draft.version == "2024" && context.picked("backgroundGold").firstOrNull() == "yes")
        return emptyList<JsonObject>() to mapOf("3" to data["starting_gold"].number(50))
    val rows =
        (data["tool_items"].arrayValue() + data["equipment_items"].arrayValue())
            .map { it.objectValue() }
            .toMutableList()
    for (raw in data["item_choices"].arrayValue()) {
        val choice = raw.objectValue()
        val id =
            context.picked("background:${choice.text("key")}").firstOrNull()?.toLongOrNull()
                ?: continue
        if (
            choice["grants_tool_item"] == JsonPrimitive(true) ||
                choice["grants_equipment_item"] == JsonPrimitive(true)
        ) {
            val replacement =
                choice["replace_tool_item_id"].referenceId()
                    ?: choice["replace_equipment_item_id"].referenceId()
            if (replacement != null) rows.removeAll { it["item_id"].referenceId() == replacement }
            rows.add(
                buildJsonObject {
                    put("item_id", id)
                    put("count", 1)
                    put("params", JsonObject(emptyMap()))
                }
            )
        }
    }
    val resolved = rows.mapNotNull { row ->
        context.items[row["item_id"].referenceId()]?.let { item ->
            JsonObject(
                row +
                    mapOf(
                        "name" to JsonPrimitive(item.name),
                        "typeId" to JsonPrimitive(item.typeId),
                    )
            )
        }
    }
    val coins = linkedMapOf<String, Int>()
    for (raw in data["starting_coins"].arrayValue()) {
        val row = raw.objectValue()
        val id = row.text("currency_id")
        coins[id] = (coins[id] ?: 0) + row["amount"].number()
    }
    return resolved to coins
}

fun CreationDraft.selectEquipment(group: EquipmentGroup, branch: EquipmentBranch): CreationDraft {
    require(branch in group.branches)
    if (equipmentChoices[group.id].objectValue().text("optionId") == branch.id) return this
    val next = buildJsonObject { put("optionId", branch.id) }
    return copy(equipmentChoices = JsonObject(equipmentChoices + (group.id to next)))
}

fun CreationDraft.pickEquipment(group: String, pick: EquipmentPick, index: Int, id: Long): CreationDraft {
    require(index in 0 until pick.count && pick.options.any { it.id == id })
    val entry = equipmentChoices[group].objectValue()
    val picks = entry["picks"].objectValue()
    val old = picks[pick.key].arrayValue()
    val values = JsonArray(List(pick.count) { i ->
        if (i == index) JsonPrimitive(id) else old.getOrNull(i) ?: JsonNull
    })
    val next = JsonObject(entry + ("picks" to JsonObject(picks + (pick.key to values))))
    return copy(equipmentChoices = JsonObject(equipmentChoices + (group to next)))
}
