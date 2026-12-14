package ru.dndshare.client.red

import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

/** Programs in this game reference a particular copy in the character's inventory. */
class RedDeck(private val actor: RedPlay) {
    val net = actor.values["netrunning"].objectValue()
    val programs = net.records("loadedPrograms")
    val decks = actor.entries.filter { item(it)?.redKind=="cyberdeck" && it["count"].number()>0 }
    val current = decks.firstOrNull { it.text("uid")==net.text("deckUid") }
    val capacity = current?.let { item(it)?.facts?.get("slots").number() } ?: 0
    val slots = programs.sumOf { item(it)?.facts?.get("size").number(1).coerceAtLeast(1) }
    val rank = actor.roles.firstOrNull { it.text("key")=="netrunner" }?.get("rank").number()
    val actions = when(rank) { 0 -> 0;10 -> 5;else -> 2+(rank-1)/3 }
    val remaining = net["actionsRemaining"].number()
    val connected = net["connected"]==JsonPrimitive(true)
    private fun item(row: JsonObject) = actor.catalogue[row.text("key")]
    val available = actor.entries.filter { row ->
        item(row)?.redKind in setOf("program","blackIce") &&
            row["count"].number()>programs.count { it.text("entryUid")==row.text("uid") }
    }

    private fun save(vararg fields: Pair<String,JsonElement>) = listOf(redPatch("netrunning",net.set(*fields)))
    private fun update(list: JsonArray) = save("loadedPrograms" to list)

    fun select(uid: String?): List<SheetPatch> {
        require(!connected) { "Сначала завершите сцену." }
        if (uid==null) require(programs.isEmpty()) { "Сначала выгрузите программы." }
        else require(item(decks.findUid(uid))?.facts?.get("slots").number()>=slots) { "Не хватает слотов." }
        return save("deckUid" to (uid?.let(::JsonPrimitive) ?: JsonNull))
    }

    fun load(uid: String): List<SheetPatch> {
        require(!connected && current!=null) { "Выберите кибердеку вне сцены." }
        val row = available.findUid(uid)
        val info = requireNotNull(item(row))
        require(slots+info.facts["size"].number(1).coerceAtLeast(1)<=capacity && programs.size<5000) { "Не хватает слотов." }
        val next = buildJsonObject {
            put("uid",Uuid.random().toString());put("entryUid",uid);put("key",row.text("key"))
            put("active",false);put("rez",info.facts["rez"] ?: JsonNull)
        }
        return update(JsonArray(programs+listOf(next)))
    }

    fun unload(uid: String): List<SheetPatch> {
        require(!connected) { "Сначала завершите сцену." }
        return update(programs.change(programs.findUid(uid),null))
    }

    fun toggle(): List<SheetPatch> {
        if (connected) {
            require(net["immobilizedTurns"].number()<=0 && remaining>0) { "Выход заблокирован до следующего хода." }
        } else {
            require(rank>0 && current!=null) { "Нужны роль нетраннера и кибердека." }
            require(actor.values["cyberware"].objectValue().records("installations").any {
                it.text("key")=="cyberware-interface-plugs" && it["disabled"]!=JsonPrimitive(true)
            }) { "Нужны интерфейсные разъёмы." }
        }
        val ready = programs.map { row ->
            val rez = if (row["destroyed"]==JsonPrimitive(true)) 0 else item(row)?.facts?.get("rez").number()
            row.set("active" to JsonPrimitive(false),"usedThisTurn" to JsonPrimitive(false),
                "usedThisRun" to JsonPrimitive(false),"rez" to JsonPrimitive(rez))
        }
        return save("connected" to JsonPrimitive(!connected),"actionsRemaining" to JsonPrimitive(if (connected) 0 else actions-1),
            "loadedPrograms" to JsonArray(ready))
    }

    fun turn(): List<SheetPatch> {
        require(connected && rank>0)
        return save("actionsRemaining" to JsonPrimitive(maxOf(2,actions-net["nextActionPenalty"].number())),
            "nextActionPenalty" to JsonPrimitive(0),"slideUsed" to JsonPrimitive(false),
            "immobilizedTurns" to JsonPrimitive((net["immobilizedTurns"].number()-1).coerceAtLeast(0)),
            "nodes" to JsonArray(net.records("nodes").map { it.set("attackedThisTurn" to JsonPrimitive(false)) }),
            "loadedPrograms" to JsonArray(programs.map { it.set("usedThisTurn" to JsonPrimitive(false)) }))
    }

    fun activate(uid: String): List<SheetPatch> {
        val row = programs.findUid(uid)
        val info = requireNotNull(item(row))
        val active = row["active"]==JsonPrimitive(true)
        val kind = info.facts.text("programClass")
        require(connected && remaining>0 && row["destroyed"]!=JsonPrimitive(true)) { "Программа сейчас недоступна." }
        require(!kind.endsWith("attacker")) { "Для этой программы нужен бросок." }
        if (!active && kind=="defender") {
            require(row["usedThisRun"]!=JsonPrimitive(true)) { "Уже применена в этой сцене." }
            require(programs.none { it.text("key")==row.text("key") && it["active"]==JsonPrimitive(true) }) {
                "Активна другая копия программы."
            }
        }
        if (!active) require(row["usedThisTurn"]!=JsonPrimitive(true)) { "Уже применена в этом ходу." }
        val next = if (active) row.set("active" to JsonPrimitive(false)) else row.set(
            "active" to JsonPrimitive(true),"usedThisTurn" to JsonPrimitive(true),"usedThisRun" to JsonPrimitive(true),
            "rez" to JsonPrimitive(info.facts["rez"].number()))
        return save("actionsRemaining" to JsonPrimitive(remaining-1),"loadedPrograms" to programs.change(row,next))
    }

    fun rez(uid: String,value: Int): List<SheetPatch> {
        val row = programs.findUid(uid)
        require(value in 0..item(row)?.facts?.get("rez").number() && row["destroyed"]!=JsonPrimitive(true))
        return update(programs.change(row,row.set("rez" to JsonPrimitive(value))))
    }
}
