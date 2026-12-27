package ru.dndshare.preview

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.sylvieshare.ui.*

@Composable
internal fun JournalCombatants(entry: JsonObject) {
    val rows = entry["payload"].objectValue()["combatants"].arrayValue().filterIsInstance<JsonObject>()
    val ids = rows.mapNotNull { it["itemId"].referenceId() }.toSet()
    val repo = LocalSpace.current.catalogue
    val known = rememberRequest(repo, ids) { repo.itemsByIds(ids) }
    for (row in rows) {
        val creature = known.value?.get(row["itemId"].referenceId())
        val name = row.text("name").ifBlank { creature?.name ?: row.text("itemName").ifBlank { "Существо" } }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (creature != null) Artwork(creature.iconImageUrl ?: creature.coverImageUrl, name, Modifier.size(36.dp), fit = true)
            Column(Modifier.weight(1f)) {
                Text(name)
                val details = listOfNotNull(row.text("ac").takeIf { it.isNotBlank() }?.let { "КД $it" },
                    row.text("hp").takeIf { it.isNotBlank() }?.let { "Хиты $it" })
                if (details.isNotEmpty()) ShareHint(details.joinToString(" · "))
                if (row.text("desc").isNotBlank()) RichDescription(row.text("desc"))
            }
            if (row["count"].number() > 1) Text("× " + row.text("count"), color = Share.colors.highlight)
        }
    }
}

@Composable
internal fun JournalCombatantFields(context: GameContext?, rows: List<JsonObject>, update: (List<JsonObject>) -> Unit) {
    var catalogue by remember { mutableStateOf(false) }
    fun add(item: CatalogueItem?, amount: Int) {
        update(rows + buildJsonObject {
            put("id", Uuid.random().toString())
            put("count", amount)
            put("source", if (item == null) "custom" else "handbook")
            put("itemId", item?.id)
            put("itemName", item?.name.orEmpty())
        })
    }
    Kicker("Участники боя")
    for ((index, row) in rows.withIndex()) key(row.text("id").ifBlank { index.toString() }) {
        fun set(field: String, value: JsonElement) = update(rows.updated(index, JsonObject(row + (field to value))))
        ShareTile(Modifier.fillMaxWidth(), color = Share.colors.raised) {
            if (row["itemId"].referenceId() != null) Text(row.text("itemName").ifBlank { "Из бестиария" })
            ShareLabeledField(row.text("name"), { set("name", JsonPrimitive(it)) },
                if (row["itemId"].referenceId() == null) "Имя" else "Своё название")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((field,label) in listOf("ac" to "КД","hp" to "Хиты")) {
                    ShareLabeledField(row.text(field), { input ->
                        if (input.isEmpty()) set(field, JsonNull)
                        else input.toIntOrNull()?.takeIf { it >= 0 }?.let { set(field, JsonPrimitive(it)) }
                    }, label, Modifier.weight(1f))
                }
            }
            Counter("Количество", row["count"].number(1).coerceIn(1,999), 1..999) { set("count", JsonPrimitive(it)) }
            ShareLabeledField(row.text("desc"), { set("desc", JsonPrimitive(it)) }, "Описание")
            ShareTextButton({ update(rows.updated(index, null)) }) { Text("Убрать", color = Share.colors.danger) }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (context != null) ShareSecondaryButton({ catalogue = true }) { Text("Из бестиария") }
        ShareSecondaryButton({ add(null, 1) }) { Text("Своё существо") }
    }
    if (catalogue) NarrativeCatalogue(context, true, { catalogue = false }, maxCount = 999) { item, count ->
        add(item, count)
        catalogue = false
    }
}
