package ru.dndshare.client.session

import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import kotlin.math.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

val sceneBlockWidths = mapOf("text" to 300, "list" to 300, "combat" to 360, "reward" to 320,
    "image" to 360, "material" to 400, "location" to 380, "npc" to 380, "quest" to 400)

val blockWidthRange=220..640

fun JsonObject.sceneBlockWidth():Int {
    val width=text("width").toFloatOrNull()?.takeIf { it.isFinite() && it>0f }
    return width?.roundToInt()?.coerceIn(blockWidthRange) ?: sceneBlockWidths[text("type")] ?: 300
}

/** Like NarrativeGraphCanvas, measure from pointer-down, then snap once in
 * document coordinates. Reversing past a limit must not move the origin. */
fun draggedBlockWidth(start:Int,deltaDp:Float,zoom:Float):Int {
    require(start in blockWidthRange && deltaDp.isFinite() && zoom.isFinite() && zoom>0f)
    return (start+deltaDp/zoom).roundToInt().coerceIn(blockWidthRange)
}

val speakerPalette = listOf(
    "#e85c5c","#e85c8a","#e0508a","#c25fb0","#a06ce8","#7c5cff","#5c7ce8","#5cb0e8",
    "#5cd0c8","#5ce8a8","#5ce87c","#a8e85c","#f5e85c","#f5b94a","#e89c3c","#e8763c",
)

fun speakerKey(value: String) = value.trim().lowercase()

/** Repeated speakers share one colour even when the spelling differs only in case. */
fun dialogueRows(source: List<JsonObject>, speaker: String? = null, color: String? = null): List<JsonObject> {
    val selected = speakerKey(speaker.orEmpty())
    require(color == null || color in speakerPalette)
    val colors = mutableMapOf<String,String>()
    if (selected.isNotEmpty() && color!=null) colors[selected]=color
    for (row in source) {
        val key=speakerKey(row.text("left"))
        val old=row.text("color")
        if (key.isNotEmpty() && key !in colors && old.matches(Regex("#[0-9a-fA-F]{6}")) && old !in colors.values)
            colors[key]=old
    }
    return source.mapIndexed { i,row ->
        val key=speakerKey(row.text("left"))
        val tint=if (key.isEmpty()) "" else colors.getOrPut(key) {
            speakerPalette.firstOrNull { it !in colors.values } ?: speakerPalette[i%speakerPalette.size]
        }
        JsonObject(row+("color" to JsonPrimitive(tint)))
    }
}

fun appendSceneEntry(rows:List<JsonObject>,item:CatalogueItem,combat:Boolean,amount:Int=1):List<JsonObject> {
    require(!item.hidden && if (combat) item.typeId==6L else item.typeId in setOf(1L,2L,10L))
    val limit=if (combat) 20 else 999
    require(amount in 1..limit)
    val index=rows.indexOfFirst { it["itemId"].referenceId()==item.id && (!combat || it.text("kind")=="handbook") }
    if (index>=0) return rows.mapIndexed { i,row ->
        if (index!=i) row else JsonObject(row+("count" to JsonPrimitive((row["count"].number(1).coerceIn(1,limit)+amount).coerceAtMost(limit))))
    }
    return rows+buildJsonObject {
        if (combat) put("kind","handbook")
        put("itemId",item.id);put("name",item.name);put("count",amount)
    }
}

fun simpleCreature(name:String,ac:Int,hp:Int,maximum:Int,count:Int,description:String,previous:JsonObject?=null):JsonObject {
    require(name.isNotBlank() && ac in 0..99 && hp in 0..9999 && maximum in 0..9999 && count in 1..20)
    return JsonObject(previous.orEmpty()+buildJsonObject {
        put("id",previous?.get("id") ?: JsonPrimitive("simple-"+Uuid.random().toString()))
        put("kind","simple");put("name",name.trim());put("count",count)
        put("ac",ac);put("hp",hp);put("hpMax",maxOf(hp,maximum));put("description",description.trim().take(2000))
    })
}

/** Validate the full block before constructing a single reserve edit. Missing entries never create a partial party. */
fun EncounterBoard.importBlock(block:JsonObject,items:Map<Long,CatalogueItem>):EncounterBoard {
    require(block.text("type")=="combat")
    val creatures=block["data"].objectValue()["creatures"].arrayValue().map { it.jsonObject }
    require(creatures.isNotEmpty()) { "Добавьте существ в блок." }
    require(creatures.sumOf { it["count"].number(1).coerceIn(1,20) } + rows.size <= 2000) { "В резерве недостаточно мест." }
    var next=this
    for (creature in creatures) {
        val count=creature["count"].number(1).coerceIn(1,20)
        when (creature.text("kind")) {
            "handbook" -> {
                val item=items[creature["itemId"].referenceId()]
                require(item!=null && item.typeId==6L && !item.hidden) { "Обновите бестиарий или замените недоступное существо." }
                val hp=item.data["hp"].number(1).coerceIn(1,1000000)
                next=next.add(item,item.name,hp,"enemy",count)
            }
            "simple" -> {
                val name=creature.text("name").trim().ifBlank { "Существо" }
                val hp=creature["hp"].number().coerceIn(0,9999)
                val maximum=maxOf(hp,creature["hpMax"].number().coerceIn(0,9999))
                val fields=buildJsonObject {
                    put("name",name)
                    if (maximum>0) put("hp",maximum)
                    if (creature["ac"]!=null) put("ac",creature["ac"].number().coerceIn(0,99))
                    if (creature.text("description").isNotBlank()) put("description",creature.text("description"))
                    if (creature["redStats"] is JsonObject) {
                        put("redStats",creature.getValue("redStats"))
                        put("redArmor",buildJsonObject { put("body",creature["ac"].number());put("head",creature["headSP"].number()) })
                    }
                }
                next=next.add(null,name,maximum.coerceAtLeast(1),"enemy",count)
                val updated=next.rows.mapIndexed { i,row ->
                    if (i<next.rows.size-count) row else JsonObject(row+mapOf("override" to fields,
                        "hpCurrent" to JsonPrimitive(if (hp==0) maximum else hp)))
                }
                next=EncounterBoard(JsonObject(next.data+("combatants" to JsonArray(updated))))
            }
            else -> error("Этот тип существа недоступен.")
        }
    }
    return next
}
