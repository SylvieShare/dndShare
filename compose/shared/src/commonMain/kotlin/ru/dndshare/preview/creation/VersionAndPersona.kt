package ru.dndshare.preview.creation

import androidx.compose.foundation.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun VersionAndBooks(
    context: CreationContext, versions: List<GameContext>, select: (GameContext) -> Unit, apply: (DraftRefresh) -> Unit,
) {
    val draft = context.draft
    val nav = LocalNav.current
    val books = context.metadata.books
    var chooseBooks by remember { mutableStateOf(false) }
    Text("Версия правил", style = MaterialTheme.typography.titleMedium)
    ShareHint("По какой редакции создаём персонажа.")
    val options = versions.filter { it.version in setOf("2014", "2024") }.sortedBy { it.version }
    val version: @Composable (GameContext, Modifier) -> Unit = { edition, modifier ->
        val active = edition.sourceVersionId == draft.editionId
        val colors = Share.colors
        val background by animateColorAsState(if (active) lerp(colors.surface, colors.accent, .17f) else colors.surface)
        ShareTile(modifier, onClick = { if (!active) select(edition) },
            color = background, gap = 4.dp,
            padding = PaddingValues(start = 18.dp, top = 14.dp, end = 16.dp, bottom = 14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(edition.version, Modifier.weight(1f), fontSize = 29.sp, lineHeight = 32.sp,
                    color = Share.colors.accent, fontWeight = FontWeight.Bold)
                if (active) Icon(painterResource(Res.drawable.lucide_circle_check), "Выбрано",
                    Modifier.size(18.dp), tint = Share.colors.highlight)
            }
            Text(if (edition.version == "2014") "Player’s Handbook" else "Обновлённые правила",
                fontWeight = FontWeight.Bold)
            ShareHint(if (edition.version == "2014") "Классические правила 5-й редакции."
                else "Предыстории с характеристиками, черты происхождения и обновлённые классы.")
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 610.dp) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            options.forEach { version(it, Modifier.fillMaxWidth()) }
        } else Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            options.forEach { version(it, Modifier.weight(1f).fillMaxHeight()) }
        }
    }
    Spacer(Modifier.height(2.dp))
    Text("Источники персонажа", style = MaterialTheme.typography.titleMedium)
    ShareHint("Ограничьте книги, из которых можно выбирать происхождение, классы, черты, заклинания и снаряжение.")
    val selected = draft.contentSources["ids"].arrayValue().mapNotNull { it.referenceId() }.toSet()
    val restricted = draft.contentSources.text("mode") == "selected"
    val label = if (!restricted) "Все источники"
        else books.filter { it.id in selected }.joinToString { it.code.ifBlank { it.name } }
    ShareValueRow("Источник", label.ifBlank { "Выбрать книги" }, onClick = { chooseBooks = true }) {
        Icon(painterResource(Res.drawable.lucide_pencil), "Изменить книги", Modifier.padding(start = 8.dp).size(16.dp))
    }
    ShareTextButton({ nav.picker = true }) { Text("Другая система") }
    if (chooseBooks) {
        var ids by remember { mutableStateOf(if (restricted) selected else emptySet()) }
        val selection = ids
        val preview = rememberRequest(context, selection) {
            withContext(Dispatchers.Default) {
                val next = JsonObject(draft.contentSources + mapOf(
                    "mode" to JsonPrimitive(if (selection.isEmpty()) "all" else "selected"),
                    "ids" to JsonArray(selection.sorted().map(::JsonPrimitive))))
                context.copy(draft = draft.copy(contentSources = next)).refreshSelections()
            }
        }
        FormDialog(
            onDismissRequest = { chooseBooks = false },
            title = { ShareHeading("Источники персонажа") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShareHint("Без отметок доступны все книги. Личные материалы останутся доступны.")
                    books.forEach { book ->
                        Row(Modifier.fillMaxWidth().clickable { ids = if (book.id in ids) ids - book.id else ids + book.id },
                            verticalAlignment = Alignment.CenterVertically) {
                            ShareCheckbox(book.id in ids, onCheckedChange = null)
                            Text(book.name)
                        }
                    }
                    if (books.isEmpty()) ShareHint("Для данной редакции пока нет книг.")
                    ShareTextButton({ ids = emptySet() }) { Text("Все источники") }
                    Loaded(preview) { result ->
                        if (result.removed.isNotEmpty()) BookImpact(result.removed, preview = true)
                    }
                }
            },
            confirmButton = { ShareButton({
                preview.value?.let { result ->
                    apply(result)
                    chooseBooks = false
                }
            }, enabled = preview.value != null && !preview.loading) { Text("Применить") } },
            dismissButton = { ShareTextButton({ chooseBooks = false }) { Text("Отмена") } },
        )
    }
}

@Composable
internal fun BookImpact(entries: List<String>, preview: Boolean) {
    var expanded by remember(entries) { mutableStateOf(false) }
    val title = if (preview) "После применения будут сняты" else "Снято из-за недоступных источников"
    Text(title, color = Share.colors.warning, fontWeight = FontWeight.SemiBold)
    for (entry in if (expanded) entries else entries.take(4)) ShareHint("• $entry")
    if (entries.size > 4) ShareTextButton({ expanded = !expanded }) {
        Text(if (expanded) "Свернуть" else "Ещё ${entries.size - 4}")
    }
}

@Composable
internal fun Persona(context: CreationContext, busy: Boolean, change: (CreationDraft) -> Unit) {
    val draft = context.draft
    fun update(key: String, text: String) = change(draft.copy(persona = draft.persona + (key to text)))
    ShareHeading("Личность")
    if (draft.template=="VTM20") ShareLabeledField(draft.name,{ change(draft.copy(name=it)) },"Имя персонажа",enabled=!busy)
    else {
        val race=context.item("race")
        DndNameField(draft.name,listOfNotNull(race?.name,race?.nameEn).joinToString(" "),"Имя персонажа",!busy) {
            change(draft.copy(name=it))
        }
    }
    val media: @Composable () -> Unit = {
        PortraitField(draft.portraitUpload, false, !busy) { change(draft.copy(portraitUpload = it)) }
        val icon = draft.iconUploadId?.let { upload ->
            buildJsonObject { put("upload_id", upload); put("url", "/api/storage/images/$upload") }
        }
        PortraitField(icon, true, !busy) { change(draft.copy(iconUploadId = it?.text("upload_id")?.toLongOrNull())) }
    }
    if (draft.template == "VTM20") {
        media()
        for ((key, title) in listOf("clan" to "Клан", "nature" to "Натура", "mask" to "Маска",
            "persona" to "Амплуа", "sire" to "Сир")) {
            ShareLabeledField(draft.persona[key].orEmpty(), { update(key, it) }, title, enabled = !busy)
        }
        for ((key, title) in listOf("clan_weakness" to "Слабость клана", "notes" to "Заметки")) {
            ShareField(draft.persona[key].orEmpty(), { update(key, it) }, Modifier.fillMaxWidth(),
                minLines = 3, label = { Text(title) }, enabled = !busy)
        }
        return
    }
    val hints = remember(context.rules, context.item("race"), context.item("subrace")) { context.appearanceHints() }
    var alignment by remember { mutableStateOf(false) }
    Box {
        ShareValueRow("Мировоззрение", draft.persona["alignment"].orEmpty().ifBlank { "Выбрать" },
            filled = true, onClick = if (busy) null else ({ alignment = true }))
        if (alignment) ShareActionMenu({ alignment = false }, anchor = ShareMenuAnchor.Start, width = 362.dp) {
            val select: (String) -> Unit = { update("alignment", it); alignment = false }
            Box(Modifier.padding(6.dp)) { AlignmentGrid(draft.persona["alignment"].orEmpty(), select) }
        }
    }
    fun value(key: String) = draft.persona[key].orEmpty()
    val appearance: @Composable () -> Unit = {
        DescriptionField(value("appearance"), "Внешность", enabled = !busy) { update("appearance", it) }
        for ((key, title) in listOf("age" to "Возраст", "height" to "Рост", "weight" to "Вес",
            "eyes" to "Глаза", "hair" to "Волосы", "skin" to "Кожа")) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                ShareLabeledField(value(key), { update(key, it) }, title, enabled = !busy)
                hints.text(key).takeIf { it.isNotBlank() }?.let { ShareHint(it) }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wide = maxWidth >= 720.dp
        if (wide) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(.4f)) { ShareSection("Портрет и иконка") { media() } }
            Column(Modifier.weight(.6f)) { ShareSection("Облик") { appearance() } }
        } else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ShareSection("Портрет и иконка") { media() }
            ShareSection("Облик") { appearance() }
        }
    }
    val sections = listOf(
        "Характер" to listOf("traits" to "Черты характера", "ideals" to "Идеалы",
            "bonds" to "Привязанности", "flaws" to "Слабости"),
        "История" to listOf("backstory" to "Предыстория персонажа", "allies" to "Союзники и организации"),
        "Дополнительно" to listOf("notes" to "Заметки"),
    )
    for ((title, fields) in sections) ShareSection(title) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cols = if (maxWidth >= 680.dp && fields.size > 1) 2 else 1
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                for (line in fields.chunked(cols)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for ((key, label) in line) key(key) {
                        Box(Modifier.weight(1f)) {
                            DescriptionField(value(key), label, enabled = !busy) { update(key, it) }
                        }
                    }
                }
            }
        }
    }
}
