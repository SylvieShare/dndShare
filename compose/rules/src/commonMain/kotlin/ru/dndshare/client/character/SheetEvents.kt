package ru.dndshare.client.character

import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.model.*

/** A confirmed local operation and its public chronicle records share a single outbox packet. */
data class SheetEvent(val type:String,val action:String,val data:JsonObject)

fun List<SheetEvent>.eventMetadata(session:String?):List<JsonObject> {
    if (session.isNullOrBlank() || isEmpty()) return emptyList()
    val events=map { event -> buildJsonObject {
        put("sessionUuid",session)
        put("type",event.type)
        put("visibility","public")
        put("clientActionId",Uuid.random().toString())
        // The API rejects the whole edit when an event title exceeds 255 characters.
        put("action",event.action.take(255).dropLastWhile { it.isHighSurrogate() })
        put("data",event.data)
    } }
    return listOf(buildJsonObject { put("events",JsonArray(events)) })
}

private fun slotAction(delta:Int)=if (delta<0) "Использование ячеек" else "Восстановление ячеек"

fun ResourceControl.changeEvent(next:Int,items:Map<Long,CatalogueItem>,
    use:ConfirmedItemUse?=null):SheetEvent? {
    val remaining=next.coerceIn(0,total)
    val delta=remaining-value
    if (delta==0) return null
    val item=use?.item ?: items[owner?.itemId]
    val type=if (use==null) "resource_used" else "feature_state"
    val label=when {
        use!=null -> use.item.name+": "+use.rule.text("confirm_label")
        delta<0 -> "Расход ресурса"
        else -> "Восстановление ресурса"
    }
    return SheetEvent(type,label,buildJsonObject {
        val id=item?.id ?: owner?.itemId
        if (id!=null) putJsonObject("source") {
            put("itemId",id)
            if (item!=null) put("name",item.name)
        }
        if (use==null && owner?.valueId=="magic_items") put("instanceUid",owner.entryKey)
        if (use!=null) {
            put("instanceUid",use.uid)
            put("resourceSpent",use.cost)
        }
        put("resourceKey",key)
        put("remaining",remaining)
        put("total",total)
        putJsonArray("resourceChanges") {
            add(buildJsonObject {
                put("key",key);put("name",title);put("delta",delta)
                put("color",resourceDisplayColor(this@changeEvent,items))
                put("remaining",remaining);put("total",total)
            })
        }
    })
}

fun slotChangeEvent(pool:String,level:Int,total:Int,before:Int,after:Int,rest:Boolean=false):SheetEvent? {
    if (before==after) return null
    val delta=before-after
    return SheetEvent("spell_slot_changed",if (rest) "Восстановление ячеек после отдыха" else slotAction(delta),
        buildJsonObject {
            put("slotPool",pool);put("slotLevel",level)
            putJsonArray("resourceChanges") {
                add(buildJsonObject {
                    put("key","spell:$pool:$level");put("name","Ячейка $level круга")
                    put("level",level);put("pool",pool);put("delta",delta)
                    put("remaining",total-after);put("total",total)
                })
            }
        })
}

private fun JsonObjectBuilder.sourceItem(item:CatalogueItem?) {
    if (item!=null) putJsonObject("source") { put("itemId",item.id);put("name",item.name) }
}

fun FeatureWidget.toggleEvent(items:Map<Long,CatalogueItem>):SheetEvent {
    val label=if (active) "выключено" else definition.text("active_label").ifBlank { "Активно" }
    return SheetEvent("feature_state","$title: $label",buildJsonObject {
        if (!active && !unlimited && resource!=null) {
            resource.changeEvent(resource.value-1,items)?.let { it.data.forEach { (key,value) -> put(key,value) } }
        }
        sourceItem(feature.item)
    })
}

fun FeatureAction.counterEvent(effectKey:String,effect:JsonObject)=SheetEvent("feature_action_effect",
    title+": "+effect.text("title").ifBlank { effect.text("label").ifBlank { "Применить" } },buildJsonObject {
        sourceItem(feature?.item)
        put("actionKey",key);put("effectKey",effectKey)
    })

fun FeatureAction.targetEvent(entry:JsonObject,items:Map<Long,CatalogueItem>):SheetEvent {
    val cost=resourceCost
    val weapon=resolveWeapon(entry,items)
    return SheetEvent("feature_action_effect",title+": "+(weapon?.name ?: "оружие"),buildJsonObject {
        if (cost>0 && resource!=null) resource.changeEvent(resource.value-cost,items)?.let { it.data.forEach { (key,value) -> put(key,value) } }
        sourceItem(feature?.item)
        put("actionKey",key);put("targetKind",definition.text("target_kind"));put("targetUid",entry.text("uid"))
        entry["item_id"]?.let { put("targetItemId",it) }
        put("resourceKey",resource?.key);put("cost",cost)
    })
}

/** Derive recovery events from committed values, without rolling a recovery die twice. */
fun RestResult.events(derived:DndDerivedValues,kind:String):List<SheetEvent> = buildList {
    if (changes.isEmpty()) return@buildList
    if (kind=="dawn") {
        val summary=requireNotNull(dawn)
        add(SheetEvent("rest_completed","Рассвет",buildJsonObject {
            put("kind",kind)
            summary.forEach { (key,value) -> put(key,value) }
            putJsonArray("resourcesRecovered") {
                for (row in summary["recovery"].arrayValue().filterIsInstance<JsonObject>())
                    if (row["after"].number()>row["before"].number()) add(row.text("title"))
            }
        }))
        return@buildList
    }
    val before=derived.sheet
    val after=before.copy(data=applySheetPatches(before.data,changes))
    fun slots(sheet:CharacterSheet,pool:String)=sheet.values["spells"].objectValue()["slot_pools"]
        .objectValue()[pool].arrayValue().filterIsInstance<JsonObject>()
    for (pool in listOf("long_rest","short_rest")) {
        val old=slots(before,pool).associateBy { it["level"].number() }
        for (row in slots(after,pool)) {
            val level=row["level"].number()
            val previous=old[level] ?: continue
            slotChangeEvent(pool,level,row["total"].number(),previous["used"].number(),row["used"].number(),rest=true)?.let { add(it) }
        }
    }
    fun pools(sheet:CharacterSheet)=resourceControls(sheet,derived.items,includeInactive=true,limits=derived.metrics.rest.pools)
    val original=pools(before).associateBy { it.key }
    val recoveredPools=pools(after).filter { row -> original[row.key]?.let { it.value<row.value }==true }
    val hitDice=after.hitPools().associateBy { it.die }
    val label=when(kind) {
        "short" -> "Короткий отдых"
        "long" -> "Длинный отдых"
        else -> error("Неизвестный вид отдыха")
    }
    val result=this@events
    add(SheetEvent("rest_completed",label,buildJsonObject {
        put("kind",kind)
        putJsonArray("resourcesRecovered") { for (row in recoveredPools) add(row.title) }
        put("hpRecovered",result.recovered.coerceAtLeast(0))
        when(kind) {
            "short" -> putJsonArray("hitDiceSpent") {
                val spent=before.shortRestProgress()?.spent.orEmpty().toMutableMap()
                for (row in before.hitPools()) {
                    val count=(hitDice[row.die]?.used ?: row.used)-row.used
                    if (count>0) spent[row.die]=(spent[row.die] ?: 0)+count
                }
                for ((name,count) in spent) add(buildJsonObject { put("die",name);put("count",count) })
            }
            "long" -> put("hitDiceRecovered",before.hitPools().sumOf { row ->
                (row.used-(hitDice[row.die]?.used ?: row.used)).coerceAtLeast(0)
            })
        }
    }))
}
