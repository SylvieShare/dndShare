package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import kotlin.time.Clock

/** One owner per charge counter. The order matches weaponBlockResources in Vue. */
class WeaponPanelResources(item: CatalogueItem, resources: List<ResourceControl>) {
    private val byPanel = mutableMapOf<String, MutableList<ResourceControl>>()
    operator fun get(panel: String): List<ResourceControl> = byPanel[panel].orEmpty()
    val unassigned: List<ResourceControl>

    init {
        val remaining = resources.associateBy { it.owner?.resourceKey.orEmpty() }.toMutableMap()
        fun rules(field: String) = item.data[field].arrayValue().filterIsInstance<JsonObject>()
        fun charged(rule: JsonObject) = rule["uses_resource"] == JsonPrimitive(true) ||
            rule.text("resource_key").isNotBlank() || rule["resource_cost"].number() > 0
        fun bind(panel: String, key: String) {
            val pool = remaining.remove(key) ?: return
            byPanel.getOrPut(panel) { mutableListOf() }.add(pool)
        }
        for (row in rules("confirmed_uses")) bind("confirmed:" + row.text("key"), row.text("resource_key"))
        for (row in rules("weapon_uses").filter(::charged)) bind("use:" + row.text("key"), row.text("resource_key"))
        for (row in rules("weapon_notes")) if ("resource_key" in row)
            bind("note:" + row.text("key"), row.text("resource_key"))
        val damage = rules("weapon_damage").filter(::charged)
        val actions = rules("feature_actions").filter(::charged)
        val links = statusEffectLinks(item)
        for (link in links) {
            val rule = actions.find { it.text("key") == link.text("key") }
                ?: damage.find { it.text("key") == link.text("weapon_damage_key") }
            if (rule != null) bind("effects", rule.text("resource_key"))
        }
        if (links.isNotEmpty()) bind("effects", "")
        for (row in damage) bind("damage:" + row.text("key"), row.text("resource_key"))
        for (row in actions) bind("action:" + row.text("key"), row.text("resource_key"))
        unassigned = remaining.values.toList()
    }
}

data class WeaponStepPlan(
    val uid: String, val before: JsonObject, val event: JsonObject, val step: JsonObject,
    val cost: Int, val patches: List<SheetPatch>, val request: SheetRollRequest,
) {
    fun damageEvent(result: SheetRollResult) =
        SheetEvent("dice_roll", request.title, diceEventData(request, result))

    fun resolve(sheet: CharacterSheet, result: SheetRollResult?): List<SheetPatch> {
        val current = weaponUseState(sheet, uid)
        require(current == before) {
            "Применение изменилось. Откройте его заново."
        }
        val paid = sheet.copy(data = applySheetPatches(sheet.data, patches))
        val next = completeWeaponUseStep(event, step.text("key"), result, false)
        return patches + weaponUsePatch(paid, uid, next)
    }
}

fun DndDerivedValues.weaponStepPlan(uid: String, key: String, stepKey: String, eventId: String): WeaponStepPlan {
    val old = weaponUseState(sheet, uid)
    val start = if (eventId.isBlank()) startWeaponUse(sheet, uid, key, items, metadata) else null
    val event = start?.event ?: old
    require(event.text("status") == "active" && event.text("key") == key &&
        (start != null || event.text("id") == eventId)) { "Применение уже изменилось." }
    val step = event["steps"].arrayValue().map { it.objectValue() }.singleOrNull {
        it.text("key") == stepKey && it.text("status") == "pending"
    } ?: error("Шаг уже обработан.")
    val entry = inventoryInstances(sheet).first { it.first.text("uid") == uid }.first
    val request = SheetRollRequest(event.text("title") + " · " + step.text("title"), "damage",
        sourceItemId = entry.inventoryReference(), sourceName = inventoryName(entry, items),
        targetUid = uid, formula = step.text("expression"), minimumTotal = 0, repeatable = false,
        eventData = buildJsonObject {
            put("weaponUseId", event.text("id"))
            put("stepKey", stepKey)
            val save = step["save"].objectValue()
            if (save.isNotEmpty()) put("savingThrow", buildJsonObject {
                put("ability", save["ability"].number())
                put("dc", save["dc"].number())
                put("onSuccess", if (save["half"] == JsonPrimitive(true)) "half" else "none")
                put("results", JsonArray(emptyList()))
            })
        })
    return WeaponStepPlan(uid, old, event, step, start?.cost ?: 0, start?.patches.orEmpty(), request)
}

fun CharacterSheet.finishWeaponUse(uid: String, id: String): SheetPatch {
    val event = weaponUseState(this, uid)
    require(event.text("id") == id && event.text("status") == "active") { "Применение уже изменилось." }
    return weaponUsePatch(this, uid, JsonObject(event + buildJsonObject {
        put("status", "completed")
        put("completed_at", Clock.System.now().toString())
    }))
}

/** The receipt and the local fallback update exactly the same weapon event. */
fun weaponAttackReceipt(
    sheet: CharacterSheet, request: SheetRollRequest, start: WeaponUsePlan?, result: SheetRollResult,
): SheetPatch {
    val event = start?.event ?: weaponUseState(sheet, request.targetUid)
    require(event.text("status") == "active" && event.text("id") == request.eventData.text("weaponUseId"))
    val updated = JsonObject(event + buildJsonObject {
        put("attack_result", diceEventData(request, result).getValue("result"))
        put("critical", (result.selected ?: 0) >= request.criticalThreshold)
    })
    return weaponUsePatch(sheet, request.targetUid, updated)
}

fun weaponUseStateEvent(entry: JsonObject, items: Map<Long, CatalogueItem>, use: JsonObject, miss: String? = null): SheetEvent {
    val uid = entry.text("uid")
    val title = if (miss == null) "Применение оружия завершено" else use.text("title") + ": промах по цели"
    return SheetEvent("feature_state", title, buildJsonObject {
        put("instanceUid", uid)
        put("weaponUseId", use.text("id"))
        if (miss != null) put("stepKey", miss)
        putJsonObject("source") {
            put("itemId", entry.inventoryReference())
            put("name", inventoryName(entry, items))
            put("instanceUid", uid)
        }
    })
}
