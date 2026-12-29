package ru.dndshare.client.red

import kotlinx.serialization.json.*
import kotlin.time.Clock
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

val redKinds = setOf("weapon","armor","ammo","gear","clothing","cyberdeck","program","blackIce","vehicle",
    "drug","pharmaceutical","itemUpgrade")

internal fun JsonObject.records(field: String) = get(field).arrayValue().filterIsInstance<JsonObject>()
internal fun JsonObject.set(vararg fields: Pair<String,JsonElement>) = JsonObject(this+fields)
internal fun List<JsonObject>.findUid(uid: String) = singleOrNull { it.text("uid")==uid && uid.isNotBlank() }
    ?: throw IllegalArgumentException("Запись изменилась. Откройте её заново.")
internal fun List<JsonObject>.change(current: JsonObject,updated: JsonObject?) =
    JsonArray(mapNotNull { if (it==current) updated else it })
internal fun redPatch(key: String,value: JsonElement) = SheetPatch(path=sheetPath("values",key),value=value)
internal fun JsonObject.amount(field: String): Int? {
    val n = text(field).toDoubleOrNull() ?: return null
    return n.toInt().takeIf { it.toDouble()==n }
}

/** Every user intent returns a single atomic patch group. Unknown properties survive edits. */
class RedPlay(val values: JsonObject,val core: RedCore,val catalogue: Map<String,CatalogueItem>) {
    val economy = values["economy"].objectValue()
    val cash = economy.amount("cashEb") ?: 0
    val inventory = values["inventory"].objectValue()
    val entries = inventory.records("entries")
    val spaces = inventory.records("spaces")
    val roles = values.records("roles")
    val skills = values.records("skills")
    val progress = values["progression"].objectValue()
    val ip = progress["ipAvailable"].number()
    val deck by lazy { RedDeck(this) }

    fun transaction(delta: Int,name: String): List<SheetPatch> {
        require(delta in -100000000..100000000 && delta!=0 && name.trim().isNotBlank())
        val after = cash.toLong()+delta
        require(after in 0..1000000000L) { if (after<0) "Не хватает евробаксов." else "Слишком большая сумма." }
        val record = buildJsonObject {
            put("uid",Uuid.random().toString());put("at",Clock.System.now().toString())
            put("amount",delta);put("name",name.trim())
        }
        val next = economy.set("cashEb" to JsonPrimitive(after),"ledger" to JsonArray(economy["ledger"].arrayValue()+record))
        return listOf(redPatch("economy",next))
    }

    fun living(item: CatalogueItem): List<SheetPatch> {
        val key = when (item.redKind) {
            "housing" -> "housingKey"
            "lifestyle" -> "lifestyleKey"
            else -> error("Выберите жильё или образ жизни.")
        }
        require(catalogue[item.redKey]?.id==item.id)
        return listOf(redPatch("economy",economy.set(key to JsonPrimitive(item.redKey.removePrefix(item.redKind+"-")))))
    }

    fun monthly(): Int? {
        val home = catalogue["housing-"+economy.text("housingKey")]?.facts?.amount("rent") ?: return null
        val style = catalogue["lifestyle-"+economy.text("lifestyleKey")]?.facts?.amount("monthlyCost") ?: return null
        return (home.toLong()+style).takeIf { it in 0..100000000L }?.toInt()
    }

    private fun gear(rows: JsonArray) = redPatch("inventory",inventory.set("entries" to rows))

    fun acquire(item: CatalogueItem,buy: Boolean): List<SheetPatch> {
        require(entries.size<5000 && item.redKind in redKinds && catalogue[item.redKey]?.id==item.id)
        val price = if (buy) item.facts.amount("price") ?: error("У предмета нет цены.") else 0
        require(price in 0..cash) { "Не хватает евробаксов." }
        val amount = item.facts.amount("quantity") ?: 1
        require(amount in 1..100000)
        val row = buildJsonObject {
            put("uid",Uuid.random().toString()); put("key",item.redKey);put("itemId",item.id)
            put("count",amount);put("equipped",false);put("loaded",0)
            put("ablation",buildJsonObject { put("head",0);put("body",0) })
            spaces.firstOrNull()?.get("uid")?.let { put("spaceUid",it) }
        }
        return buildList {
            if (price>0) add(redPatch("economy",economy.set("cashEb" to JsonPrimitive(cash-price))))
            add(gear(JsonArray(entries+listOf(row))))
        }
    }

    fun adjust(uid: String,count: Int,equipped: Boolean,space: String? = null,armor:Map<String,Int> = emptyMap()): List<SheetPatch> {
        require(count in 0..100000)
        val item = entries.findUid(uid)
        require(item.text("linkedCyberUid").isBlank() || count==item["count"].number()) { "Запись связана с имплантом." }
        require(deck.programs.count { it.text("entryUid")==uid }<=count) { "Сначала выгрузите программу." }
        if (count==0) {
            require(entries.none { it.text("ammoUid")==uid && it["loaded"].number()>0 }) { "Запас используется другой записью." }
            require(deck.current?.text("uid")!=uid) { "Сначала снимите кибердеку." }
            return listOf(gear(JsonArray(withoutEquipment { it==item })))
        }
        val next = updateArmor(item,armor).set("count" to JsonPrimitive(count),"equipped" to JsonPrimitive(equipped))
        val moved = if (space==null) next else {
            spaces.findUid(space)
            next.set("spaceUid" to JsonPrimitive(space))
        }
        return listOf(gear(entries.change(item,moved)))
    }

    fun skill(key: String,uid: String?,rank: Int,specialization: String=""): List<SheetPatch> {
        val def = requireNotNull(core.byKey[key])
        require(rank in 0..10)
        val before = uid?.let(skills::findUid)
        require(before==null || before.text("key")==key)
        val special = def.text("specializationKind").isNotBlank()
        val name = if (special) specialization.trim().ifBlank { before?.text("specialization").orEmpty() } else ""
        require(!special || name.length in 1..100) { "Укажите специализацию." }
        require(skills.none { it!=before && it.text("key")==key && it.text("specialization").trim().equals(name,true) }) {
            "Такой навык уже есть."
        }
        val entry = (before ?: JsonObject(emptyMap())).set(
            "uid" to JsonPrimitive(uid ?: Uuid.random().toString()),"key" to JsonPrimitive(key),
            "rank" to JsonPrimitive(rank),"specialization" to if (special) JsonPrimitive(name) else JsonNull)
        val rows = if (before!=null) skills.change(before,entry) else JsonArray(skills+listOf(entry))
        require(rows.size<=1000)
        return listOf(redPatch("skills",rows))
    }

    fun forget(uid: String) = listOf(redPatch("skills",skills.change(skills.findUid(uid),null)))

    fun changeIp(value: Int): List<SheetPatch> {
        require(value in 0..100000000)
        return listOf(redPatch("progression",progress.set("ipAvailable" to JsonPrimitive(value))))
    }

    fun cost(entry: JsonObject,role: Boolean): Int {
        val rank = entry["rank"].number()
        require(rank in 0..9) { "Максимальный ранг." }
        val rate = if (role) 60 else 20*requireNotNull(core.byKey[entry.text("key")])["costMultiplier"].number(1)
        return (rank+1)*rate
    }

    private fun spend(kind: String,name: String,cost: Int): SheetPatch {
        require(cost in 1..ip) { "Не хватает IP. Нужно $cost." }
        val row = buildJsonObject {
            put("uid",Uuid.random().toString());put("at",Clock.System.now().toString())
            put("kind",kind);put("name",name);put("cost",cost)
        }
        val spent = progress["ipSpent"].number().toLong()+cost
        require(spent in 1..Int.MAX_VALUE.toLong())
        return redPatch("progression",progress.set("ipAvailable" to JsonPrimitive(ip-cost),
            "ipSpent" to JsonPrimitive(spent),"transactions" to JsonArray(progress["transactions"].arrayValue()+row)))
    }

    fun advance(uid: String,role: Boolean): List<SheetPatch> {
        val rows = if (role) roles else skills
        val entry = rows.findUid(uid)
        val kind = if (role) "role" else "skill"
        val cost = cost(entry,role)
        val name = if (role) entry.text("key") else core.byKey.getValue(entry.text("key")).text("name")
        val updated = entry.set("rank" to JsonPrimitive(entry["rank"].number()+1))
        return listOf(redPatch(kind+"s",rows.change(entry,updated)),spend(kind,name,cost))
    }

    fun startRole(key: String): List<SheetPatch> {
        require(roles.none { it.text("key")==key } && core.roles.any { it.text("key")==key })
        require(roles.isEmpty() || roles.last()["rank"].number()>=4) { "Развейте последнюю роль до ранга 4." }
        val role = buildJsonObject {
            put("key",key);put("uid",Uuid.random().toString());put("rank",1);put("choices",JsonObject(emptyMap()))
        }
        return listOf(redPatch("roles",JsonArray(roles+listOf(role))),spend("role",key,60))
    }

    fun assign(uid: String,key: String,points: Int): List<SheetPatch> {
        val role = roles.findUid(uid)
        val type = role.text("key")
        val rank = role["rank"].number()
        val costs = roleCosts(type)
        require(key in costs && points in 0..when {
            key=="fumbleRecovery" -> 1
            type=="medtech" -> 5
            else -> rank
        })
        val choices = role["choices"].objectValue().set(key to JsonPrimitive(points))
        val limit = if (type=="tech") rank*2 else rank
        require(costs.entries.sumOf { (code,cost) -> choices[code].number()*cost }<=limit) { "Не хватает очков роли." }
        if (type=="medtech") require(choices["knownRecipes"].arrayValue().size<=choices["pharmaceuticals"].number()) {
            "Сначала уберите лишние рецепты."
        }
        return listOf(redPatch("roles",roles.change(role,role.set("choices" to choices))))
    }
}
