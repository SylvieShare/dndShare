package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun ChangeList(editor: SheetEditor, repo: Characters, refreshSheet: () -> Unit) {
    if (!editor.canEdit) return
    val id = editor.id
    var snapshots by remember(repo,id,editor.saved) { mutableStateOf(false) }
    val owner=editor.owner && repo.masterSession==null
    if (owner && snapshots) SnapshotPanel(editor,refreshSheet) { snapshots=false }
    var cursors by remember(repo, id, editor.sheet.version) { mutableStateOf(emptyList<Long>()) }
    val before = cursors.lastOrNull()
    val request = rememberRequest(repo, id, before, editor.sheet.version) { repo.history(id, before) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            ShareHeading("История изменений")
            ShareHint(if (editor.saved.pending) "Есть несинхронизированные правки" else "Сохранённые версии листа")
        }
        if (owner) ShareTextButton({ snapshots=true },enabled=editor.enabled && !editor.saved.pending) {
            Icon(painterResource(Res.drawable.lucide_layers),null,Modifier.size(16.dp))
            Spacer(Modifier.width(5.dp))
            Text("Снимки")
        }
        ShareIconButton(request::retry, enabled = !request.loading) {
            Icon(painterResource(Res.drawable.lucide_refresh_cw), "Обновить историю")
        }
    }
    if (before != null) ShareTextButton({ cursors = cursors.dropLast(1) }) { Text("К более новым") }
    Loaded(request) { rows ->
        if (rows.isEmpty()) ShareHint(if (before == null) "История пока пуста." else "Это начало истории.")
        for (row in rows) key(row.text("id")) {
            val fields = remember(row) { changeFields(row) }
            val names = remember(fields) {
                val actions = fields.filter { it.op == "event" }.map { historyValue(it.after).take(100) }
                val groups = fields.filter { it.op != "event" }.map { it.title.substringBefore(" › ") }
                (actions + groups).distinct()
            }
            val title = names.take(3).joinToString(" · ").ifBlank { "Правка листа" } +
                if (names.size > 3) " · ещё ${names.size - 3}" else ""
            var expanded by remember(row) { mutableStateOf(false) }
            ShareTile(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp),
                onClick = if (fields.isEmpty()) null else ({ expanded = !expanded })) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Kicker("Версия " + row.text("version"))
                    Spacer(Modifier.weight(1f))
                    val time = row.text("createdAt")
                    if (time.isNotBlank()) ShareHint(time.take(16).replace('T', ' ') + if (time.endsWith("Z")) " UTC" else "")
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                    if (fields.isNotEmpty()) Icon(painterResource(if (expanded) Res.drawable.lucide_minus
                        else Res.drawable.lucide_chevron_right), if (expanded) "Свернуть" else "Показать изменения",
                        Modifier.size(18.dp), tint = Share.colors.muted)
                }
                if (expanded) HistoryDetails(fields)
            }
        }
        if (rows.size == 50) ShareSecondaryButton({
            rows.last()["id"].referenceId()?.let { cursors = cursors + it }
        }, Modifier.fillMaxWidth(), enabled = !request.loading) { Text("Более ранние изменения") }
    }
}

@Composable
private fun HistoryDetails(fields: List<FieldChange>) {
    var count by remember(fields) { mutableIntStateOf(12) }
    fields.take(count).forEach { field ->
        HorizontalDivider(color = Share.colors.border)
        ShareHint(field.title)
        when (field.op) {
            "order" -> Text("Изменён порядок записей")
            "insert" -> Text("Добавлено · " + historyValue(field.after))
            "remove" -> Text("Удалено · " + historyValue(field.before))
            "event" -> Text(historyValue(field.after))
            else -> {
                if (field.before != null) Text("Было · " + historyValue(field.before), color = Share.colors.secondary)
                Text("Стало · " + historyValue(field.after))
            }
        }
    }
    if (fields.size > count) ShareTextButton({ count += 12 }) { Text("Ещё изменений · ${fields.size - count}") }
}
