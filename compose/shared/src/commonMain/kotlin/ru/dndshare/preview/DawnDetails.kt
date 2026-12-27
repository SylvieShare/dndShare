package ru.dndshare.preview

import androidx.compose.runtime.Composable
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import ru.dndshare.client.character.*
import ru.sylvieshare.ui.*

/** One receipt in the sheet and the session, including previously recorded Vue events. */
@Composable
internal fun DawnDetails(data: JsonObject) {
    for (group in listOf("recovery", "selectedTargets", "cooldowns")) {
        val rows = data[group].arrayValue().filterIsInstance<JsonObject>()
        if (rows.isEmpty()) continue
        ShareHint(when (group) {
            "recovery" -> "Заряды"
            "selectedTargets" -> "Выбранные цели"
            else -> "Ожидание применения"
        })
        for (row in rows) {
            val after = row["after"].number()
            val suffix = if (group == "recovery") " / " + row.text("total") else ""
            ShareValueRow(row.text("title"), row.text("before") + " → " + after + suffix)
            val formula = (row["formula"] as? JsonPrimitive)?.contentOrNull
            when {
                !formula.isNullOrBlank() -> ShareHint("$formula · выпало " + row.text("rolled") +
                    " · восстановлено " + (after - row["before"].number()))
                row.text("status") == "expired" -> ShareHint("Срок действия истёк")
                group != "recovery" && after == 0 -> ShareHint("Снова доступно")
            }
        }
    }
}
