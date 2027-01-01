package ru.dndshare.client.red

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import kotlin.uuid.Uuid

val CatalogueItem.redKey get() = if (userId != null) "custom-$id" else data.text("red_key")
val CatalogueItem.redKind get() = data.text("red_kind")
val CatalogueItem.facts get() = data["facts"].objectValue()
val CatalogueItem.fashion get() = redKind == "clothing" || facts.text("cyberCategory") == "fashionware"

const val maxRedPurchaseCount=9999

data class RedBudget(val general: Double, val fashion: Double)

fun CatalogueItem.redShopProduct(): Boolean {
    val price = facts.text("price").toDoubleOrNull() ?: return false
    return price.isFinite() && price > 0 && facts["quantity"].number(1) in 1..maxRedPurchaseCount &&
        redKey.isNotEmpty() && !hidden && redKind !in setOf("role", "skill", "criticalInjury")
}

fun RedBudget.offer(item: CatalogueItem): RedLine? {
    if (!item.redShopProduct()) return null
    val price = item.facts.text("price").toDouble()
    val count = item.facts["quantity"].number(1)
    val pool = when {
        item.fashion && fashion >= price -> "fashion"
        general >= price -> "general"
        else -> return null
    }
    return RedLine(item.redKey, count, pool)
}

fun RedLine.redCost(item: CatalogueItem): Double? {
    val price = item.facts.text("price").toDoubleOrNull() ?: return null
    val quantity = item.facts["quantity"].number(1)
    if (count !in 1..maxRedPurchaseCount || !price.isFinite() || price < 0 || quantity <= 0) return null
    return price * count / quantity
}

fun redStartingBudget(method: String): RedBudget =
    if (method == "complete") RedBudget(2550.0, 800.0) else RedBudget(500.0, 0.0)

data class RedBudgetReview(val remaining: RedBudget, val issues: List<String>) {
    fun offer(item: CatalogueItem): RedLine? = if (issues.isEmpty()) remaining.offer(item) else null
}

/** Preserve known subtotals while the player repairs a restored or overdrawn basket. */
fun redBudgetReview(draft: RedDraft, items: Map<String, CatalogueItem>): RedBudgetReview {
    val start = redStartingBudget(draft.method)
    var general = start.general
    var clothing = start.fashion
    val issues = linkedSetOf<String>()
    for (line in draft.cart) {
        val item = items[line.key]?.takeUnless { it.hidden }
        if (item == null) {
            issues.add("Предмет больше не доступен · " + line.key)
            continue
        }
        val cost = line.redCost(item)
        if (cost == null || !cost.isFinite()) {
            issues.add(item.name + " · проверьте цену и количество.")
            continue
        }
        when (line.pool) {
            "fashion" -> {
                if (!item.fashion || draft.method != "complete")
                    issues.add(item.name + " · выберите основной бюджет.")
                clothing -= cost
            }
            "general" -> general -= cost
            else -> issues.add(item.name + " · выберите бюджет оплаты.")
        }
    }
    if (general < 0) issues.add("Превышен основной бюджет.")
    if (clothing < 0) issues.add("Превышен бюджет одежды.")
    return RedBudgetReview(RedBudget(general, clothing), issues.toList())
}

fun redBudget(draft: RedDraft, items: Map<String, CatalogueItem>): RedBudget {
    val review = redBudgetReview(draft, items)
    require(review.issues.isEmpty()) { review.issues.first() }
    return review.remaining
}

data class RedSlotUse(val name: String, val used: Int, val capacity: Int)

data class RedLoadoutReview(
    val humanity: Int? = null,
    val humanityLimit: Int = 0,
    val slots: List<RedSlotUse> = emptyList(),
    val issue: String? = null,
)

internal data class RedLoadout(
    val inventory: JsonArray, val implants: JsonArray, val net: JsonObject, val cash: Double, val body: Int, val humanity: Int,
    val slots: List<RedSlotUse>, val humanityLimit: Int,
)

fun redKit(draft: RedDraft, role: JsonObject): List<RedLine> {
    if (draft.method == "complete") return emptyList()
    return role["kit"].arrayValue().flatMap { row ->
        val key = row.jsonObject.text("choice")
        if (key.isEmpty()) listOf(row) else {
            val variant = draft.kit[key] ?: 0
            requireNotNull(row.jsonObject["options"].arrayValue().getOrNull(variant)) { "Выберите вариант комплекта." }.jsonArray.toList()
        }
    }.map { RedLine(it.jsonObject.text("key"), it.jsonObject["count"].number(1),
        location = it.jsonObject.text("location")) }
}

internal data class Installed(
    val item: CatalogueItem, val gift: Boolean, var location: String,
    val uid: String = Uuid.random().toString(), var parent: String? = null,
    var used: Int = 0,
) {
    val key get() = item.redKey
    val slots get() = item.facts["slots"].number()
    val size get() = item.facts["size"].number(1)
    fun capacity(sensor: Boolean): Int =
        slots + if (key == "cyberware-cyberaudio-suite" && sensor) 5 else 0
}

fun redFoundation(item: CatalogueItem): String? {
    if (item.facts["foundation"] == JsonPrimitive(true)) return null
    val name = item.redKey.removePrefix("cyberware-")
    if (name in setOf("chemical-analyzer","olfactory-boost","pain-editor","tactile-boost",
        "skill-chip","difficult-skill-chip","memory-chip")) return "cyberware-chipware-socket"
    if (name == "sensor-array") return "cyberware-cyberaudio-suite"
    return when (item.facts.text("cyberCategory")) {
        "neuralWare" -> "cyberware-neural-link"
        "cyberEye", "cyberOptics" -> "cyberware-cybereye"
        "cyberAudioSuite" -> "cyberware-cyberaudio-suite"
        "cyberArm" -> if (name in setOf("big-knucks","standard-hand","rippers","scratchers","slice-n-dice",
            "subdermal-grip","tool-hand","wolvers")) "flesh-arm" else "cyberware-cyberarm"
        "cyberLeg" -> if (name in setOf("standard-foot","talon-foot")) "flesh-leg" else "cyberware-cyberleg"
        else -> null
    }
}

internal fun linkImplants(implants: List<Installed>, base: Int, assign: Boolean=true): Int {
    val counts = implants.groupingBy { it.key.removePrefix("cyberware-") }.eachCount()
    fun count(name: String) = counts[name] ?: 0
    val limits = mapOf("neural-link" to 1, "cyberaudio-suite" to 1, "sensor-array" to 1, "multioptic-mount" to 1,
        "artificial-shoulder-mount" to 1, "cybereye" to 2 + count("multioptic-mount") * 5,
        "cyberarm" to 2 + count("artificial-shoulder-mount") * 2, "cyberleg" to 2)
    require(limits.all { count(it.key) <= it.value }) { "Превышено число установок этого типа." }
    require(count("kerenzikov") + count("sandevistan") <= 1) { "Можно выбрать только один вариант Speedware." }
    val used = mutableSetOf<String>()
    val categories = mutableMapOf<String, Int>()
    val sensor = count("sensor-array") > 0
    for (entry in implants) {
        val category = entry.item.facts.text("cyberCategory")
        if (category in setOf("fashionware","cyberwareInternal","cyberwareExternal")) {
            val total = (categories[category] ?: 0) + entry.size
            require(total <= 7) { entry.item.name + " · занято больше семи слотов." }
            categories[category] = total
        }
        val req = redFoundation(entry.item) ?: continue
        val flesh = req.startsWith("flesh-")
        val key = when (req) {
            "flesh-arm" -> "cyberware-cyberarm"
            "flesh-leg" -> "cyberware-cyberleg"
            else -> req
        }
        val parent = implants.find { it !== entry && it.key == key && it.used + entry.size <= it.capacity(sensor) &&
            (assign || entry.parent==it.uid) }
        if (flesh && parent == null && (assign || entry.parent==null)) {
            require(assign || entry.location.startsWith(req)) { "Выберите свободное место." }
            if (entry.location.isBlank()) entry.location = "$req-left"
            require(used.add(entry.location)) { "Место установки уже занято." }
        } else {
            require(parent != null) { entry.item.name + " · требуется основание со свободными слотами." }
            entry.parent = parent.uid
            parent.used += entry.size
        }
    }
    if (!assign) {
        val byId = implants.associateBy { it.uid }
        require(byId.size==implants.size)
        for (row in implants) {
            var id = row.parent
            val visited = mutableSetOf(row.uid)
            while (id!=null) {
                require(visited.add(id) && visited.size<64) { "Циклическая связь имплантов." }
                id = byId[id]?.parent
            }
        }
    }
    val lace = count("grafted-muscle-and-bone-lace")
    val adjusted = if (lace > 0) minOf(10, base + 2 * lace) else base
    val sigma = count("implanted-linear-frame-sigma")
    val beta = count("implanted-linear-frame-beta")
    require(sigma + beta <= 1) { "Можно установить только один экзоскелет." }
    if (sigma > 0) require(adjusted >= 6 && lace >= 1) { "Для Sigma требуется BODY 6 и усиление мышц и костей." }
    if (beta > 0) require(adjusted >= 8 && lace >= 2) { "Для Beta требуется BODY 8 и два усиления мышц и костей." }
    return maxOf(adjusted, 12 * sigma, 14 * beta)
}

internal fun redLoadout(
    draft: RedDraft, role: JsonObject, stats: Map<String,Int>, items: List<CatalogueItem>, space: String, incomplete: Boolean,
): RedLoadout {
    val byKey = items.filterNot { it.hidden || it.redKey.isEmpty() }.associateBy { it.redKey }
    fun build(withKit: Boolean, cart: List<RedLine>, omitImplants: Boolean): RedLoadout {
        val gifts = if (withKit) redKit(draft, role) else emptyList()
        val bought = cart.filterNot { omitImplants && byKey[it.key]?.redKind == "cyberware" }
        val money = redBudget(draft.copy(cart = bought), byKey)
        val equipment = mutableListOf<JsonObject>()
        val implants = mutableListOf<Installed>()
        val baseHumanity = stats.getValue("EMP") * 10
        var humanity = baseHumanity
        if (withKit && !omitImplants && draft.method != "complete") humanity -= role["humanity"].number()
        fun addItem(item: CatalogueItem, count: Int, gift: Boolean, implant: String? = null) {
            equipment += buildJsonObject {
                put("uid", Uuid.random().toString()); put("key", item.redKey); put("itemId", item.id)
                put("count", count); put("spaceUid", space); put("gift", gift)
                put("equipped", implant != null || item.redKind in setOf("weapon","armor","cyberdeck"))
                put("loaded", 0); put("ablation", buildJsonObject { put("head", 0); put("body", 0) })
                if (implant != null) put("linkedCyberUid", implant)
            }
        }
        for ((i, row) in (gifts + bought).withIndex()) {
            val item = requireNotNull(byKey[row.key]) { "В справочнике отсутствует предмет комплекта · " + row.key }
            val gift = i < gifts.size
            if (item.redKind == "cyberware") {
                if (omitImplants) continue
                require(row.count in 1..99) { "Слишком много одинаковых имплантов." }
                repeat(row.count) { implants.add(Installed(item, gift, row.location)) }
                if (!gift) humanity -= row.count * item.facts["humanity"].number()
            } else addItem(item, row.count, gift)
        }
        require(humanity >= 0) { "Потеря человечности превышает начальный запас." }
        val body = linkImplants(implants, stats.getValue("BODY"))
        val sensor = implants.any { it.key == "cyberware-sensor-array" }
        val usage = mutableListOf<RedSlotUse>()
        for (entry in implants) {
            val capacity = entry.capacity(sensor)
            if (capacity > 0) usage += RedSlotUse(entry.item.name, entry.used, capacity)
        }
        val deck = equipment.firstOrNull { byKey[it.text("key")]?.redKind == "cyberdeck" }
        val programs = buildJsonArray {
            if (deck != null) {
                val device = byKey.getValue(deck.text("key"))
                val limit = device.facts["slots"].number()
                var slots = 0
                for (line in equipment) {
                    val item = byKey.getValue(line.text("key"))
                    if (item.redKind != "program") continue
                    repeat(line["count"].number()) {
                        slots += item.facts["size"].number(1)
                        require(slots <= limit) { "Программы не помещаются в кибердеку." }
                        add(buildJsonObject {
                            put("uid", Uuid.random().toString()); put("entryUid", line.text("uid"))
                            put("key", item.redKey); put("active", false); put("rez", item.facts["rez"] ?: JsonNull)
                        })
                    }
                }
                usage += RedSlotUse(device.name, slots, limit)
            }
        }
        val installed = JsonArray(implants.map { e ->
            if (e.item.facts["weapon"] != null && e.item.facts["weapon"] !in listOf(JsonNull, JsonPrimitive(false)))
                addItem(e.item, 1, e.gift, e.uid)
            buildJsonObject {
                put("uid", e.uid); put("key", e.key); put("itemId", e.item.id)
                put("parentUid", e.parent?.let(::JsonPrimitive) ?: JsonNull); put("location", e.location); put("gift", e.gift)
            }
        })
        for (key in listOf("weapon-unarmed", "weapon-martial-arts")) byKey[key]?.let { addItem(it, 1, true) }
        val net = buildJsonObject {
            put("deckUid", deck?.get("uid") ?: JsonNull); put("loadedPrograms", programs); put("encounter", JsonNull)
        }
        return RedLoadout(JsonArray(equipment), installed, net, money.general, body, humanity, usage,
            humanityLimit(baseHumanity, implants.map { it.item }))
    }
    if (!incomplete) return build(true, draft.cart, false)
    // The Vue incomplete wizard tries the entire loadout before falling back to compatible subsets.
    return runCatching { build(true, draft.cart, false) }
        .recoverCatching { build(true, draft.cart, true) }
        .recoverCatching { build(true, emptyList(), false) }
        .getOrElse { build(false, emptyList(), false) }
}
