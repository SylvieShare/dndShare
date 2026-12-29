package ru.dndshare.preview

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.sylvieshare.ui.*

private val simpleHealingFormula = Regex("""[+-]?(?:\d*d\d+|\d+)(?:[+-](?:\d*d\d+|\d+))*""")
private val healingDice = Regex("""d\d+""")

private fun String.healingDiceFormula(): String? = lowercase().replace('к', 'd').replace('−', '-')
    .filterNot(Char::isWhitespace).takeIf { simpleHealingFormula.matches(it) && healingDice.containsMatchIn(it) }

/** A plan shows formulas; only a server receipt contains an actual roll. */
@Composable
internal fun ApplicationSummary(data:JsonObject) {
    for ((key,name) in listOf("healing" to "Лечение","temporaryHp" to "Временные хиты")) {
        val raw=data[key] ?: if (key=="temporaryHp") data["temporary_hp"] else null
        val roll=raw.objectValue()
        val tint = if (key == "healing") Share.colors.success else Share.colors.info
        if (roll.isNotEmpty()) {
            val applied=roll.text("applied").ifBlank { roll.text("total") }
            ShareValueRow(name,applied)
            val dice=roll["dice"].arrayValue().mapNotNull { (it as? JsonPrimitive)?.intOrNull }.joinToString(", ")
            val formula = roll.text("formula")
            val visual = formula.healingDiceFormula()
            if (visual != null) ShareValueRow("Формула", "", trailing = {
                DiceExpression(visual, tint, tint, compact = true)
            })
            val detail=listOf(if (visual == null) formula else "",if (dice.isNotBlank()) "Кости · $dice" else "",
                roll.text("total").takeIf { it.isNotBlank() }?.let { "Выпало · $it" }.orEmpty()).filter { it.isNotBlank() }
            if (detail.isNotEmpty()) ShareHint(detail.joinToString("   "))
        } else (raw as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.let { formula ->
            val visual = formula.healingDiceFormula()
            if (visual == null) ShareValueRow(name, formula)
            else ShareValueRow(name, "", trailing = { DiceExpression(visual, tint, tint, compact = true) })
        }
    }
    for (raw in (data["effects"] ?: data["status_effects"]).arrayValue()) {
        val effect=raw.objectValue()
        val title=effect.text("name").ifBlank { effect["effect"].objectValue().text("name") }
            .ifBlank { effect.text("label").ifBlank { "Эффект" } }
        val duration=effect["duration"] as? JsonObject
        val formula=duration?.text("formula").orEmpty()
        if (duration==null) Text(title)
        else if (formula.isNotBlank() && duration["value"].number()==0) {
            val units=mapOf("rounds" to "раундов","hours" to "часов","minutes" to "минут","days" to "дней")
            ShareValueRow(title,listOfNotNull(formula,units[duration.text("kind")]).joinToString(" "))
        } else ShareValueRow(title,statusDurationLabel(duration))
    }
    for (raw in data["createdItems"].arrayValue()) {
        val item=raw.objectValue()
        ShareValueRow(item.text("name"),"× " + item.text("count"))
        (item["duration"] as? JsonObject)?.let { ShareHint(statusDurationLabel(it)) }
    }
    data.text("note").takeIf { it.isNotBlank() }?.let { ShareHint(it) }
}

internal fun JsonObject.isSpellApplication() =
    text("source")=="spells" || this["application"].objectValue().text("sourceKind")=="spell"

internal fun offerHeading(offers:List<JsonObject>):String {
    val uses=offers.filter { it.text("purpose")=="use" }
    return when {
        uses.isEmpty() -> "Передачи предметов"
        uses.size!=offers.size -> "Передачи и применения"
        uses.all { it.isSpellApplication() } -> "Эффекты заклинаний"
        uses.none { it.isSpellApplication() } -> "Применение предметов"
        else -> "Запросы на применение"
    }
}

@Composable
internal fun ApplicationDecision(transfer:JsonObject) {
    val spell=transfer.isSpellApplication()
    val target=transfer["resolvedTarget"].objectValue().text("name")
        .ifBlank { transfer.text("recipientName") }.ifBlank { "Мастер" }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        when(transfer.text("status")) {
            "pending" -> {
                Text("Ожидает решения · "+target)
                if (!spell) ShareHint("Зарезервирована одна доза.")
                ApplicationSummary(transfer["application"].objectValue())
            }
            "accepted" -> {
                Text("Применено · "+target)
                ApplicationSummary(transfer["applicationResult"].objectValue())
            }
            "rejected" -> Text(if (spell) "Применение отклонено" else "Доза возвращена")
        }
    }
}
