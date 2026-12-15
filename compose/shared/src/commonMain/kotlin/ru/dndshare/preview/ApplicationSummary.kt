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

/** A plan shows formulas; only a server receipt contains an actual roll. */
@Composable
internal fun ApplicationSummary(data:JsonObject) {
    for ((key,name) in listOf("healing" to "Лечение","temporaryHp" to "Временные хиты")) {
        val raw=data[key] ?: if (key=="temporaryHp") data["temporary_hp"] else null
        val roll=raw.objectValue()
        if (roll.isNotEmpty()) {
            val applied=roll.text("applied").ifBlank { roll.text("total") }
            ShareValueRow(name,applied)
            val dice=roll["dice"].arrayValue().mapNotNull { (it as? JsonPrimitive)?.intOrNull }.joinToString(", ")
            val detail=listOf(roll.text("formula"),if (dice.isNotBlank()) "Кости · $dice" else "",
                roll.text("total").takeIf { it.isNotBlank() }?.let { "Выпало · $it" }.orEmpty()).filter { it.isNotBlank() }
            if (detail.isNotEmpty()) ShareHint(detail.joinToString("   "))
        } else (raw as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.let { ShareValueRow(name,it) }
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
        ShareValueRow(item.text("name"),item.text("count"))
    }
    data.text("note").takeIf { it.isNotBlank() }?.let { ShareHint(it) }
}

@Composable
internal fun ApplicationDecision(transfer:JsonObject) {
    val spell=transfer.text("source")=="spells" || transfer["application"].objectValue().text("sourceKind")=="spell"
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
