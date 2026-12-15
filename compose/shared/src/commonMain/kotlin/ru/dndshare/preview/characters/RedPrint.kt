package ru.dndshare.preview.characters

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*

/** Use the live sheet's effective values and catalogue keys, including owned specializations. */
internal fun redPrintSections(actor:RedPlay,effective:RedModifiers): List<PrintSection> = buildList {
    val values = actor.values
    val core = actor.core
    val raw = values["stats"].objectValue()
    val health = RedHealth(actor,effective)
    val roles = core.roles.associateBy { it.text("key") }
    val implants = values["cyberware"].objectValue()["installations"].arrayValue().filterIsInstance<JsonObject>()
    val history = values["lifepath"].objectValue()

    fun title(key: String) = actor.catalogue[key]?.name ?: key
    fun label(row: JsonObject) = row.text("name").ifBlank { title(row.text("key")) }
    fun roleName(row: JsonObject) = roles[row.text("key")]?.text("name") ?: row.text("key")
    fun section(name: String, compact: Boolean = false, rows: MutableList<Pair<String,String>>.() -> Unit) {
        val records = buildList(rows).filter { it.second.isNotBlank() }
        if (records.isNotEmpty()) add(PrintSection(name,records,compact))
    }
    section("Cyberpunk RED") {
        add("Роли" to actor.roles.joinToString(" / ") { roleName(it) + " " + it["rank"].number() })
    }
    section("Основные показатели",true) {
        add("Хиты" to "${health.current} / ${effective.maximum}")
        add("Человечность" to values["humanity"].objectValue().text("current"))
        add("Удача" to (values["luck"].objectValue()["current"].number().toString()+" / "+raw["LUCK"].number()))
        add("Деньги" to "${actor.cash} €$")
        add("Опыт" to "${actor.ip} IP")
        add("Репутация" to actor.progress["reputation"].number().toString())
        add("SP тела" to health.armor("body").toString())
        add("SP головы" to health.armor("head").toString())
        add("Инициатива" to signed(effective.initiative))
        if (effective.penaltyForWounds>0) add("Учтён штраф к проверкам" to signed(-effective.penaltyForWounds))
    }
    section("Характеристики",true) {
        for (stat in core.stats) {
            val key = stat.text("key")
            val base = raw[key].number()
            val score = effective.score(key)
            add(key + " · " + stat.text("name") to if (base==score) "$score" else "$score (база $base)")
        }
    }
    section("Навыки · ранг и итог",true) {
        val known = actor.skills.groupBy { it.text("key") }
        for (skill in core.skills) {
            val key = skill.text("key")
            val base = effective.base(skill)
            for (record in known[key] ?: listOf(JsonObject(emptyMap()))) {
                val name = listOf(skill.text("name"),record.text("specialization")).filter(String::isNotBlank).joinToString(" · ")
                val rank = record["rank"].number()
                add(name to "$rank (${base+rank})")
            }
        }
        for (row in actor.skills) if (row.text("key") !in core.byKey) add(label(row) to row.text("rank"))
    }
    section("Снаряжение") {
        for (row in actor.entries) {
            val facts = actor.catalogue[row.text("key")]?.facts
            val details = buildList {
                add("× " + row["count"].number(1))
                if (row["equipped"]==JsonPrimitive(true)) add("Экипировано")
                if (facts!=null) {
                    if (facts.text("damage").isNotBlank()) add(facts.text("damage"))
                    if (facts["magazine"].number()>0) add(row["loaded"].number().toString()+" / "+facts["magazine"].number())
                    for ((key,name) in listOf("head" to "SP головы","body" to "SP тела")) {
                        val base = facts[key+"SP"].number()
                        if (base>0) add(name+" "+(base-row["ablation"].objectValue()[key].number()).coerceAtLeast(0))
                    }
                }
            }
            add(label(row) to details.joinToString(" · "))
        }
    }
    section("Киберимпланты") {
        val byUid = implants.associateBy { it.text("uid") }
        for (row in implants) {
            val details = buildList {
                add(row.text("location").ifBlank { "Тело" })
                row.text("parentUid").takeIf { it.isNotBlank() }?.let { byUid[it] }?.let { add("Основание · "+label(it)) }
                if (row["disabled"]==JsonPrimitive(true)) add("Отключён")
            }
            add(label(row) to details.joinToString(" · "))
        }
    }
    section("Сеть и программы") {
        actor.deck.current?.let { add("Дека" to label(it)) }
        for (p in actor.deck.programs) {
            val state = when {
                p["destroyed"]==JsonPrimitive(true) -> "уничтожена"
                p["active"]==JsonPrimitive(true) -> "активна"
                else -> "выключена"
            }
            add(label(p) to ("REZ "+p["rez"].number()+" · "+state))
        }
        add("Разведка" to actor.deck.net.text("discovered"))
    }
    section("Травмы и состояния") {
        add("Штраф проверки смерти" to health.health["deathSavePenalty"].number().toString())
        for (row in health.injuries) add("Травма" to label(row))
        for (row in health.conditions) add(label(row) to row.text("notes").ifBlank { "Активно" })
    }
    section("Способности ролей") {
        for (row in actor.roles) {
            val info = buildList {
                for ((key,value) in row["choices"].objectValue()) {
                    val text = when (value) {
                        is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.let(::title) }.joinToString(", ")
                        is JsonPrimitive -> value.contentOrNull.orEmpty()
                        else -> ""
                    }
                    val name = if (key=="knownRecipes") "Рецепты" else redRoleLabels[key] ?: key
                    if (text.isNotBlank()) add("$name · $text")
                }
                if (row.text("notes").isNotBlank()) add(row.text("notes"))
            }
            add(roleName(row)+" · "+row["rank"].number() to info.joinToString("\n").ifBlank { "—" })
        }
    }
    val role = actor.roles.firstOrNull()?.let { roles[it.text("key")] }
    for ((area,heading,fields) in listOf(
        Triple("general","Жизненный путь",core.data["lifepath"]),
        Triple("roleSpecific","Путь роли",role?.get("life")),
    )) section(heading) {
        val answers = history[area].objectValue()
        for (pair in fields.arrayValue().filterIsInstance<JsonArray>()) {
            val key = (pair.getOrNull(0) as? JsonPrimitive)?.contentOrNull ?: continue
            val prompt = (pair.getOrNull(1) as? JsonPrimitive)?.contentOrNull ?: continue
            add(prompt to answers.text(key).ifBlank { "—" })
        }
    }
    section("Быт и заметки") {
        for ((key,name) in listOf("housing" to "Жильё","lifestyle" to "Образ жизни")) {
            val value = actor.economy.text(key+"Key")
            if (value.isNotBlank()) add(name to (actor.catalogue["$key-$value"]?.name ?: value))
        }
        add("Заметки" to history.text("notes"))
    }
}
