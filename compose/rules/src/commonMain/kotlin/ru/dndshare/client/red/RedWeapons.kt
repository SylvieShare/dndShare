package ru.dndshare.client.red

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

enum class RedDamageKind(val label: String) {
    Damage("Урон"),
    ArmorWear("Износ"),
    ManualEffect("Эффект"),
}

private fun CatalogueItem?.ammoDamageKind() = when (this?.facts?.text("ammoType")) {
    "acid" -> RedDamageKind.ArmorWear
    "poison", "biotoxin", "sleep", "smoke", "flashbang", "teargas", "emp" -> RedDamageKind.ManualEffect
    else -> RedDamageKind.Damage
}

data class RedAmmo(val uid:String,val name:String,val count:Int,val damageKind:RedDamageKind)
data class RedFireMode(val key:String,val name:String,val cost:Int)

fun RedPlay.weapon(row:JsonObject):RedWeapon? {
    val item=catalogue[row.text("key")] ?: return null
    if (item.redKind!="weapon" && item.facts["weapon"]!=JsonPrimitive(true)) return null
    return RedWeapon(this,row,item)
}

/** The server resolves hits, range DV, dice, jams and spending. Only inventory edits happen locally. */
class RedWeapon internal constructor(private val actor:RedPlay,val row:JsonObject,val item:CatalogueItem) {
    val uid=row.text("uid")
    private val facts=item.facts
    private val type=facts.text("weaponType")
    val ranged=facts["ranged"]==JsonPrimitive(true)
    val jammed=row["jammed"]==JsonPrimitive(true)
    val mounted=row["mounted"]==JsonPrimitive(true)
    val needsMount=facts["bodyRequired"].number()
    val biometric=item.redKey=="weapon-kendachi-mono-three"
    val capacity=facts["magazine"].number()
    val loaded=row["loaded"].number()
    val reloadSteps=facts["reloadActions"].number().coerceAtLeast(1)
    val progress=row["reloadProgress"].number().coerceIn(0,reloadSteps-1)
    private val old=actor.entries.singleOrNull { it.text("uid")==row.text("ammoUid") && row.text("ammoUid").isNotBlank() }
    private val currentAmmo=old?.let { actor.catalogue[it.text("key")] }
    val ammoName=currentAmmo?.name
    val loadedDamageKind=if (loaded>0) currentAmmo.ammoDamageKind() else RedDamageKind.Damage
    val missingStock=loaded>0 && currentAmmo?.redKind!="ammo"
    val shell=currentAmmo?.facts?.text("ammoVariety")=="shotgunShell"
    val martial=facts.text("skill")=="martial-arts"
    val styles=if (!martial) emptyList() else actor.skills.filter {
        it.text("key")=="martial-arts" && it["rank"].number()>0
    }.map { it.text("uid") to (it.text("specialization")+" · "+it.text("rank")) }
    val modes=buildList {
        val cost=if (ranged && capacity>0) 1 else 0
        if (facts["autofireOnly"]!=JsonPrimitive(true)) {
            add(RedFireMode("single","Обычная",cost))
            if (!shell && facts["noAimed"]!=JsonPrimitive(true) && type !in setOf("grenadeLauncher","rocketLauncher"))
                add(RedFireMode("aimed","Прицельная −8",cost))
        }
        if (facts["autofire"].number()>0) {
            val burst=facts["autofireAmmo"].number().takeIf { it>0 } ?: 10
            add(RedFireMode("autofire","Автоогонь",burst))
            if (facts["suppressiveFire"]==JsonPrimitive(true) && facts["autofireOnly"]!=JsonPrimitive(true))
                add(RedFireMode("suppressive","Подавление",burst))
        }
    }
    val last=row["lastAttack"].objectValue()
    val lastAmmo=actor.catalogue[last.text("ammoKey")]
    val lastDamageKind=lastAmmo.ammoDamageKind()
    val canDamage=last.isNotEmpty() && last["damageResolved"]!=JsonPrimitive(true) &&
        last.text("mode")!="suppressive" && (last["dv"]==null || last["margin"].number()>0) &&
        (last.text("mode")!="autofire" || last["dv"]!=null)

    fun damageLabel(body:Int):String {
        if (type !in setOf("unarmed","martialArts")) return facts.text("damage")
        val arm=type=="unarmed" && RedImplants(actor).installed.any {
            it.text("key")=="cyberware-cyberarm" && it["disabled"]!=JsonPrimitive(true)
        }
        val count=when { body>=11->4;body>=7->3;body>=5 || arm->2;else->1 }
        return "${count}d6"
    }

    private fun linkedActive():Boolean {
        val link=row.text("linkedCyberUid")
        if (link.isEmpty()) return facts["weapon"]!=JsonPrimitive(true)
        return RedImplants(actor).operational(link)
    }

    fun unavailable(body:Int):String?=when {
        row["equipped"]!=JsonPrimitive(true) -> "Сначала экипируйте оружие"
        jammed -> "Оружие заклинило"
        !linkedActive() -> "Кибероружие или основание недоступно"
        needsMount>body && !mounted -> "Требуется BODY $needsMount или станок"
        martial && styles.isEmpty() -> "Сначала изучите стиль боя"
        modes.isEmpty() -> "Нет доступных режимов"
        modes.none { it.cost<=loaded } -> "Не хватает патронов"
        else -> null
    }

    fun request(damage:Boolean=false):JsonObject=buildJsonObject {
        put("kind",if (damage) "damage" else "attack")
        put("entryUid",uid)
        val subject=if (damage && lastDamageKind!=RedDamageKind.Damage) lastAmmo?.name ?: item.name else item.name
        put("title",(if (damage) lastDamageKind.label else "Атака")+" · "+subject.take(57).dropLastWhile { it.isHighSurrogate() })
    }

    fun attack(mode:String,head:Boolean,distance:Int?,dv:Int?,style:String?,modifier:Int,luck:Int):JsonObject {
        val selected=requireNotNull(modes.singleOrNull { it.key==mode })
        require(loaded>=selected.cost && (!head || mode=="aimed"))
        require((style==null && !martial) || styles.any { it.first==style })
        if (ranged && mode!="suppressive" && dv==null) require(distance!=null && distance in 0..800)
        else require(distance==null)
        val command=buildJsonObject {
            request().forEach { (key,value)->put(key,value) }
            put("mode",mode)
            put("location",if(head) "head" else "body")
            if (distance!=null) put("distance",distance)
            if (style!=null) put("skillUid",style)
        }
        return redRollOptions(command,luck,actor.values["luck"].objectValue()["current"].number(),modifier,dv)
    }

    val ammunition:List<RedAmmo> get() {
        val varieties=facts["ammo"].arrayValue().toSet()
        return actor.entries.mapNotNull { stock ->
            val record=actor.catalogue[stock.text("key")] ?: return@mapNotNull null
            val count=stock["count"].number()
            if (record.redKind!="ammo" || count<=0 || record.facts["ammoVariety"] !in varieties ||
                (item.redKey=="weapon-dartgun" && record.facts.text("ammoType")=="basic")) return@mapNotNull null
            RedAmmo(stock.text("uid"),record.name,count,record.ammoDamageKind())
        }
    }

    fun reload(stockId:String):List<SheetPatch> {
        require(capacity>0 && loaded>=0 && ammunition.any { it.uid==stockId }) { "Боеприпасы недоступны." }
        val stock=actor.entries.findUid(stockId)
        require(!missingStock) { "Не найден запас патронов из магазина." }
        if (progress+1<reloadSteps) return update(row.set("reloadProgress" to JsonPrimitive(progress+1)))
        val available=stock["count"].number().toLong()+if (stock==old) loaded else 0
        val count=minOf(available,capacity.toLong()).toInt()
        val gun=row.set("reloadProgress" to JsonPrimitive(0),"loaded" to JsonPrimitive(count),"ammoUid" to JsonPrimitive(stockId))
        val rows=actor.entries.map { entry ->
            when (entry) {
                row -> gun
                stock -> stock.set("count" to JsonPrimitive(available-count))
                old -> entry.set("count" to JsonPrimitive(entry["count"].number().toLong()+loaded))
                else -> entry
            }
        }
        return inventory(JsonArray(rows))
    }

    fun change(flag:String):List<SheetPatch> {
        require(when(flag) { "mounted" -> needsMount>0; "biometricKey" -> biometric; "jammed" -> jammed; else -> false })
        return update(row.set(flag to JsonPrimitive(row[flag]!=JsonPrimitive(true))))
    }

    private fun update(next:JsonObject)=inventory(actor.entries.change(row,next))
    private fun inventory(rows:JsonArray)=listOf(redPatch("inventory",actor.inventory.set("entries" to rows)))
}

/** Removing equipment also returns the remaining rounds to their exact source stacks. */
internal fun RedPlay.withoutEquipment(remove:(JsonObject)->Boolean):List<JsonObject> {
    val (removed,kept)=entries.partition(remove)
    val refunds=mutableMapOf<String,Long>()
    for (row in removed) {
        val count=row["loaded"].number()
        if (count<=0) continue
        val id=row.text("ammoUid")
        require(id.isNotBlank()) { "Не найден исходный запас патронов. Сначала разрядите оружие." }
        refunds[id]=(refunds[id] ?: 0L)+count
    }
    if (refunds.isEmpty()) return kept
    for (id in refunds.keys) {
        val stock=kept.singleOrNull { it.text("uid")==id }
        require(stock!=null && catalogue[stock.text("key")]?.redKind=="ammo") {
            "Не найден исходный запас патронов. Проверьте инвентарь."
        }
    }
    return kept.map { row ->
        val returned=refunds[row.text("uid")] ?: return@map row
        val total=row["count"].number()+returned
        require(total in 1L..100000L) { "В запасе нет места для оставшихся патронов." }
        row.set("count" to JsonPrimitive(total))
    }
}
