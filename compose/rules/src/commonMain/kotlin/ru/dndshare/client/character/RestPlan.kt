package ru.dndshare.client.character

import kotlinx.serialization.json.*
import kotlin.random.Random
import ru.dndshare.client.model.*

data class HitPool(val die:String,val total:Int,val used:Int) {
    val remaining get()=total-used
    val sides get()=die.substringAfter('d').toIntOrNull() ?: 0
}

fun CharacterSheet.hitPools():List<HitPool> {
    val grouped=linkedMapOf<String,HitPool>()
    for (row in values["hp"].objectValue()["hitDice"].arrayValue().filterIsInstance<JsonObject>()) {
        val n=row["total"].number()
        if (n<=0) continue
        val face=Regex("[0-9]+").find(row.text("die"))?.value?.toIntOrNull() ?: 8
        val name="d$face"
        val previous=grouped[name] ?: HitPool(name,0,0)
        grouped[name]=HitPool(name,previous.total+n,previous.used+row["used"].number().coerceIn(0,n))
    }
    return grouped.values.toList()
}

data class HitDieRecovery(val pool: HitPool, val count: Int) {
    val availableAfter get() = pool.remaining + count
}

/** Go sets the edition budget. Spend it in sheet order, as in the original editor. */
fun DndDerivedValues.longRestDice(requested: JsonObject? = null): List<HitDieRecovery> {
    var left = metrics.rest.hitDice
    return sheet.hitPools().map { pool ->
        val wanted = if (requested == null) left else requested[pool.die].number().coerceAtLeast(0)
        val count = minOf(left, pool.used, wanted)
        left -= count
        HitDieRecovery(pool, count)
    }
}

fun CharacterSheet.withHitPoolRemaining(pool: HitPool, remaining: Int): JsonArray {
    require(remaining in 0..pool.total)
    var used = pool.total - remaining
    return JsonArray(values["hp"].objectValue()["hitDice"].arrayValue().map { raw ->
        val row = raw.objectValue()
        val face = Regex("[0-9]+").find(row.text("die"))?.value?.toIntOrNull() ?: 8
        val total = row["total"].number()
        if (face != pool.sides || total <= 0) raw else {
            val count = minOf(total, used)
            used -= count
            JsonObject(row + ("used" to JsonPrimitive(count)))
        }
    })
}

fun ResourceControl.dawnRule()=rule["dawn_recovery"].objectValue()

fun validDawnFormula(value:String):Boolean {
    val source=value.lowercase().replace('к','d').filterNot(Char::isWhitespace)
    if (source.isEmpty()) return false
    val termPattern=Regex("(?:[0-9]*d[0-9]+|[0-9]+)")
    return source.split('+').all { term ->
        termPattern.matches(term) && if ('d' !in term) (term.toIntOrNull() ?: -1) in 0..10000
        else (term.substringBefore('d').ifBlank { "1" }.toIntOrNull() ?: 0) in 1..100 &&
            (term.substringAfter('d').toIntOrNull() ?: 0) in 2..1000
    }
}

data class RestRoll(val title:String,val formula:String,val dice:List<Int>,val amount:Int,
    val key:String="",val rolled:Int=amount)
data class RestResult(val changes:List<SheetPatch>,val rolls:List<RestRoll>,val recovered:Int,
    val dawn:JsonObject?=null,val restoredDice:List<HitDieRecovery> = emptyList())

/** Resolve only on confirmation. The generated patches, including every rolled
 * amount, enter the same durable edit and are never rolled again on delivery. */
fun prepareRest(
    derived:DndDerivedValues,kind:String,spent:Map<String,Int> = emptyMap(),
    die:(Int)->Int={ sides -> Random.nextInt(1,sides+1) },
):RestResult {
    val sheet=derived.sheet
    val items=derived.items
    val policy=derived.metrics.rest
    require(sheet.templateName=="DND5" && kind in listOf("short","long","dawn"))
    require(kind=="short" || spent.isEmpty())
    val pools=sheet.hitPools()
    require(spent.all { (key,n)->pools.any { it.die==key && it.sides in 2..1000 && n in 0..it.remaining } }) {
        "Проверьте доступные кости хитов."
    }
    require(spent.values.sumOf { it.toLong() }<=2000) { "Можно бросить до 2000 костей за один раз." }
    val lines=mutableListOf<RestRoll>()
    val input=buildJsonObject {
        put("kind",kind)
        if (kind=="short") {
            val modifier=derived.metrics.stats.getValue("CON").modifier
            put("hitDiceSpent",buildJsonArray {
                val current=sheet.values["hp"].objectValue()["current"].number().coerceAtLeast(0)
                var missing=(derived.hpMaximum()-current).coerceAtLeast(0)
                for (pool in pools) {
                    for (n in 0 until (spent[pool.die] ?: 0)) {
                        if (missing==0) break
                        val face=die(pool.sides)
                        require(face in 1..pool.sides)
                        val healing=(face+modifier).coerceAtLeast(0)
                        val applied=minOf(healing,missing)
                        missing-=applied
                        add(buildJsonObject { put("die",pool.die);put("healing",applied) })
                        lines+=RestRoll("Кость хитов","1"+pool.die+signed(modifier),listOf(face),applied,rolled=healing)
                    }
                }
            })
        }
        if (kind=="dawn") {
            val rows=resourceControls(sheet,items,includeInactive=true,limits=policy.pools).filter { it.dawnRule().text("mode")=="roll" }
            require(rows.all { validDawnFormula(it.dawnRule().text("formula")) }) {
                "В правиле рассвета указана неверная формула. Проверьте справочник."
            }
            put("dawnRolls",buildJsonObject {
                for (row in rows) {
                    val limit=policy.pools.getValue(row.key).dawnLimit
                    if (limit<=0) continue
                    val formula=row.dawnRule().text("formula").lowercase().replace('к','d').filterNot(Char::isWhitespace)
                    val result=rollDice(formula,die)
                    val amount=minOf(limit,result.total)
                    put(row.key,amount)
                    lines+=RestRoll(row.title,formula,result.dice,amount,row.key,result.total)
                }
            })
        }
    }
    val changes=restPatches(derived,input)
    val next=sheet.copy(data=applySheetPatches(sheet.data,changes))
    val delta=next.values["hp"].objectValue()["current"].number()-sheet.values["hp"].objectValue()["current"].number()
    val earlier=if (kind=="short") sheet.shortRestProgress()?.healed ?: 0 else 0
    return RestResult(changes,lines,(delta.toLong()+earlier).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),if (kind=="dawn") dawnSummary(derived,next,lines) else null,
        if (kind=="long") derived.longRestDice().filter { it.count>0 } else emptyList())
}
