package ru.dndshare.client.red

import kotlinx.serialization.json.*
import kotlin.random.Random
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

internal fun humanityLimitCost(item: CatalogueItem) = when {
    item.facts["humanity"].number() <= 0 -> 0
    item.facts.text("cyberCategory") == "borgware" -> 4
    else -> 2
}

internal fun humanityLimit(base: Int, implants: List<CatalogueItem>): Int =
    (base - implants.sumOf(::humanityLimitCost)).coerceAtLeast(0)

class RedImplants(val actor: RedPlay) {
    private val source = actor.values["cyberware"].objectValue()
    val installed = source.records("installations")
    private val humanity = actor.values["humanity"].objectValue()
    val current = humanity["current"].number()
    val base=actor.values["stats"].objectValue()["EMP"].number()*10
    val known=installed.all { it.text("key") in actor.catalogue }
    fun limitCost(item: CatalogueItem) = humanityLimitCost(item)
    val cap = humanityLimit(base, installed.mapNotNull { actor.catalogue[it.text("key")] })

    fun therapy(points:Int):Int? = if (known && points in 1..24 && current<cap)
        minOf(current+points,cap) else null

    /** Follow physical dependencies for linked weapon access, including disabled bases. */
    fun operational(uid:String):Boolean {
        var link=uid
        val seen=mutableSetOf<String>()
        while (link.isNotEmpty()) {
            if (!seen.add(link)) return false
            val node=installed.singleOrNull { it.text("uid")==link } ?: return false
            if (node["disabled"]==JsonPrimitive(true)) return false
            link=node.text("parentUid")
        }
        return uid.isNotEmpty()
    }

    private fun patch(rows: JsonArray) = redPatch("cyberware",source.set("installations" to rows))

    fun parents(item: CatalogueItem): List<JsonObject> {
        val key = when (val dependency = redFoundation(item)) {
            "flesh-arm" -> "cyberware-cyberarm"
            "flesh-leg" -> "cyberware-cyberleg"
            else -> dependency
        }
        return if (key==null) emptyList() else installed.filter { it.text("key")==key }
    }

    fun slots(uid: String) = installed.filter { it.text("parentUid")==uid }.sumOf {
        actor.catalogue[it.text("key")]?.facts?.get("size").number()
    }

    fun capacity(entry: JsonObject): Int {
        val key = entry.text("key")
        return actor.catalogue[key]?.facts?.get("slots").number() + if (key=="cyberware-cyberaudio-suite" &&
            installed.any { it.text("key")=="cyberware-sensor-array" }) 5 else 0
    }

    private fun loss(item: CatalogueItem,die: (Int) -> Int): Int {
        val formula = item.facts.text("humanityRoll")
        val match = Regex("([1-8])d([36])(/2)?").matchEntire(formula)
        if (match==null) {
            require(item.facts["humanity"].number()==0) { "Неизвестная формула человечности." }
            return 0
        }
        val sides = match.groupValues[2].toInt()
        var rolled = 0
        repeat(match.groupValues[1].toInt()) { rolled+=die(sides).also { require(it in 1..sides) } }
        return if (match.groupValues[3].isNotEmpty()) (rolled+1)/2 else rolled
    }

    fun add(item: CatalogueItem,parent: String?,location: String,die: (Int)->Int = { Random.nextInt(1,it+1) }): List<SheetPatch> {
        require(installed.size<5000 && item.redKind=="cyberware" && actor.catalogue[item.redKey]?.id==item.id)
        val price = requireNotNull(item.facts.amount("price")) { "Не указана стоимость." }
        require(price in 0..actor.cash) { "Не хватает евробаксов." }
        val requirement = redFoundation(item)
        if (parent!=null) parents(item).findUid(parent)
        else if (requirement!=null) {
            require(requirement.startsWith("flesh-") && location in setOf("$requirement-left","$requirement-right")) {
                "Выберите основание для установки."
            }
        }
        val uid = Uuid.random().toString()
        val entry = buildJsonObject {
            put("uid",uid);put("itemId",item.id);put("key",item.redKey)
            put("parentUid",parent?.let(::JsonPrimitive) ?: JsonNull);put("location",location.trim().take(100))
        }
        val rows = installed+listOf(entry)
        val proposed = rows.map { row ->
            val record = requireNotNull(actor.catalogue[row.text("key")]) { "Подождите загрузки каталога имплантов." }
            Installed(record,false,row.text("location"),row.text("uid"),row.text("parentUid").ifBlank { null })
        }
        linkImplants(proposed,actor.values["stats"].objectValue()["BODY"].number(),assign=false)
        val lost = loss(item,die)
        require(current-lost>=-1000) { "Значение человечности вне допустимого диапазона." }
        val adjustment = buildJsonObject {
            put("uid",Uuid.random().toString());put("kind","installation");put("itemKey",item.redKey);put("value",-lost)
        }
        val next = humanity.set("current" to JsonPrimitive(current-lost),
            "adjustments" to JsonArray(humanity["adjustments"].arrayValue()+adjustment))
        return buildList {
            add(patch(JsonArray(rows)))
            add(redPatch("humanity",next))
            add(redPatch("economy",actor.economy.set("cashEb" to JsonPrimitive(actor.cash-price))))
            if (item.facts["weapon"] !in listOf(null,JsonNull,JsonPrimitive(false))) {
                require(actor.entries.size<5000)
                val attached = buildJsonObject {
                    put("uid",Uuid.random().toString());put("itemId",item.id);put("key",item.redKey)
                    put("count",1);put("equipped",true);put("loaded",0);put("linkedCyberUid",uid)
                    actor.spaces.firstOrNull()?.get("uid")?.let { put("spaceUid",it) }
                }
                add(redPatch("inventory",actor.inventory.set("entries" to JsonArray(actor.entries+listOf(attached)))))
            }
        }
    }

    fun repair(uid:String):List<SheetPatch> {
        val row=installed.findUid(uid)
        val damaged=actor.armorTracks(row,implant=true).filter { it.value>0 }
        require(damaged.isNotEmpty()) { "Защита не требует восстановления." }
        val wear=row["ablation"].objectValue().toMutableMap()
        damaged.forEach { wear[it.key]=JsonPrimitive(it.value-1) }
        return listOf(patch(installed.change(row,row.set("ablation" to JsonObject(wear)))))
    }

    fun remove(uid: String): List<SheetPatch> {
        val before = installed.findUid(uid)
        require(installed.none { it.text("parentUid")==uid }) { "Сначала снимите вложенные импланты." }
        val entries = actor.withoutEquipment { it.text("linkedCyberUid")==uid }
        return buildList {
            add(patch(installed.change(before,null)))
            if (entries.size!=actor.entries.size) add(redPatch("inventory",actor.inventory.set("entries" to JsonArray(entries))))
        }
    }

    fun toggle(uid: String,key: String): List<SheetPatch> {
        val row = installed.findUid(uid)
        require(key=="disabled" || key=="active" && row.text("key")=="cyberware-sandevistan" && row["disabled"]!=JsonPrimitive(true))
        val updated = row.set(key to JsonPrimitive(row[key]!=JsonPrimitive(true)))
        return listOf(patch(installed.change(row,updated)))
    }

    fun recover(points: Int): List<SheetPatch> {
        val next=requireNotNull(therapy(points)) { "Проверьте предел человечности и результат терапии." }
        return listOf(redPatch("humanity",humanity.set("current" to JsonPrimitive(next))))
    }
}
