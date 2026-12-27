package ru.dndshare.client.session

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import kotlin.uuid.Uuid

/** Commands keep the web document, including fields owned by the map, while projecting the turn order separately. */
data class EncounterBoard(val data: JsonObject) {
    val rows = data["combatants"].arrayValue().filterIsInstance<JsonObject>()
    val active = data["active"] == JsonPrimitive(true)
    val round = data["round"].number()
    val onStage = rows.filter { it.text("position") == "combat" ||
        it.text("position") == "dead" && it["defeatedOnScene"] == JsonPrimitive(true) }.let {
        if (!active) it else it.sortedWith(compareByDescending<JsonObject> { row ->
            row.text("initiative").toDoubleOrNull() ?: Double.NEGATIVE_INFINITY
        }.thenBy { row -> row["tieBreak"].number() })
    }
    private fun participates(row: JsonObject) = row.text("position") == "combat" &&
        (row.text("type") != "npc" || row["hpCurrent"].number(row["override"].objectValue()["hp"].number(1)) > 0)
    val order = onStage.filter { participates(it) && (round != 0 || it["surprised"] == JsonPrimitive(true)) }
    val canFinishSurprise = active && round == 0 && order.isEmpty() && onStage.any(::participates)
    val turn = if (order.isEmpty()) 0 else data["turnIndex"].number().mod(order.size)
    val current = if (active) order.getOrNull(turn)?.text("uid") else null

    internal fun replace(list: List<JsonObject>, hold: Boolean = true): EncounterBoard {
        val changed = EncounterBoard(JsonObject(data + ("combatants" to JsonArray(list))))
        if (!hold || !active || current == null) return changed
        val names = changed.order.map { it.text("uid") }
        val index = (order.drop(turn) + order.take(turn)).firstNotNullOfOrNull { old ->
            names.indexOf(old.text("uid")).takeIf { it >= 0 }
        } ?: 0
        return changed.setTurn(index, round)
    }

    private fun setTurn(index: Int, number: Int) = EncounterBoard(JsonObject(data + mapOf(
        "turnIndex" to JsonPrimitive(index), "round" to JsonPrimitive(number),
    )))

    fun reconcile(participants: List<JsonObject>): EncounterBoard {
        val byId = participants.mapNotNull { p -> p["charId"].referenceId()?.let { it to p } }.toMap()
        val seen = mutableSetOf<Long>()
        val kept = rows.mapNotNull { row ->
            if (row.text("type") != "player") return@mapNotNull row
            val id = row["charId"].referenceId() ?: return@mapNotNull null
            val player = byId[id] ?: return@mapNotNull null
            if (!seen.add(id)) return@mapNotNull null
            JsonObject(row + ("charUuid" to JsonPrimitive(player.text("charUuid"))))
        }
        val extra = byId.filterKeys { it !in seen }.map { (id, player) ->
            buildJsonObject {
                put("uid", "p-$id"); put("type", "player"); put("charId",id); put("charUuid", player.text("charUuid"))
                put("position", "reserve"); put("initiative", JsonNull); put("surprised",false); put("tieBreak",0)
            }
        }
        return replace(kept + extra)
    }

    fun add(item: CatalogueItem?, name: String, hp: Int, side: String, count: Int, autoHp: Boolean = false,
            random: kotlin.random.Random = kotlin.random.Random.Default): EncounterBoard {
        require(hp in 1..1_000_000 && name.isNotBlank() && count in 1..50 && rows.size + count <= 2000)
        require(item == null || item.typeId == 6L)
        val start = rows.maxOfOrNull { it["tieBreak"].number() } ?: 0
        val formula = item?.npcFormula()?.takeIf { autoHp && it.isNotBlank() }
        val extra = List(count) { i ->
            val startHp = formula?.let { rollNpcHealth(it, random)?.total?.coerceAtLeast(1) } ?: hp
            buildJsonObject {
                put("uid",Uuid.random().toString()); put("type","npc")
                if (item != null) put("itemId",item.id)
                put("override",buildJsonObject { put("name", name.trim()); put("hp",startHp) })
                put("side",side); put("position","reserve"); put("initiative",JsonNull)
                put("hpCurrent",startHp); put("hpTemp",0); put("hpDsSuccess",0); put("hpDsFailure",0)
                put("surprised",false); put("tieBreak",start+i+1)
            }
        }
        return replace((rows + extra).withNpcLetters())
    }

    fun change(id: String, update: (JsonObject) -> JsonObject): EncounterBoard {
        require(rows.count { it.text("uid") == id } == 1)
        return replace(rows.map { if (it.text("uid") == id) update(it) else it })
    }

    fun adjustHp(id: String, amount: Int): EncounterBoard {
        require(amount in -1_000_000..1_000_000)
        val row = rows.single { it.text("uid") == id }
        val hp = requireNotNull(row.npcHealth())
        val op = if (amount < 0) HealthOperation.Damage else HealthOperation.Heal
        return applyHealth(id, hp, op, kotlin.math.abs(amount))
    }

    fun move(ids: Set<String>, destination: String, roll: (JsonObject) -> Int): EncounterBoard {
        require(destination in setOf("combat","reserve","dead"))
        var tie = rows.maxOfOrNull { it["tieBreak"].number() } ?: 0
        return replace(rows.map { row ->
            if (row.text("uid") !in ids || row.text("position") == destination) row
            else JsonObject(row.toMutableMap().apply {
                require(row.text("type") != "npc" || row.text("position") != "dead") { "Сначала воскресите существо." }
                remove("defeatedOnScene")
                if (destination != "combat") put("surprised", JsonPrimitive(false))
                if (destination == "dead" && row.text("position") == "combat") put("defeatedOnScene", JsonPrimitive(true))
                else if (destination != "combat") put("initiative", JsonNull)
                if (destination == "combat") {
                    if (active && row.text("initiative").isBlank()) put("initiative", JsonPrimitive(roll(row)))
                    put("tieBreak", JsonPrimitive(++tie))
                }
                put("position", JsonPrimitive(destination))
            })
        })
    }

    fun toggle(roll: (JsonObject) -> Int): EncounterBoard {
        require(active || rows.any { it.text("position") == "combat" }) { "Добавьте участника на сцену." }
        var tie = rows.maxOfOrNull { it["tieBreak"].number() } ?: 0
        val updated = rows.map { row ->
            when {
                active -> JsonObject(row + mapOf("initiative" to JsonNull, "surprised" to JsonPrimitive(false)))
                row.text("position") != "combat" -> row
                else -> JsonObject(row + mapOf(
                    "initiative" to (row["initiative"]?.takeUnless { it is JsonNull } ?: JsonPrimitive(roll(row))),
                    "tieBreak" to JsonPrimitive(++tie),
                ))
            }
        }
        val surprise = updated.any { participates(it) && it["surprised"] == JsonPrimitive(true) }
        return EncounterBoard(JsonObject(data + mapOf(
            "active" to JsonPrimitive(!active), "round" to JsonPrimitive(if (active || surprise) 0 else 1),
            "turnIndex" to JsonPrimitive(0), "combatants" to JsonArray(updated),
        )))
    }

    fun advance(back: Boolean): EncounterBoard {
        if (!back && canFinishSurprise) return setTurn(0, 1)
        require(active && order.isNotEmpty())
        val index = (turn + if (back) -1 else 1).mod(order.size)
        val next = when {
            back && turn == 0 && round > 1 -> round - 1
            !back && index == 0 -> round + 1
            else -> round
        }
        return setTurn(index, next)
    }

    fun patches(previous: JsonObject): List<SheetPatch> =
        listOf("active","round","turnIndex","reserveTabs","combatants","challenge").mapNotNull { field ->
            if (field == "challenge" && field in previous && field !in data)
                return@mapNotNull SheetPatch(op = "remove", path = sheetPath(field))
            val value = data[field] ?: return@mapNotNull null
            if (previous[field] == value) null else SheetPatch(path = sheetPath(field), value = value)
        }
}
