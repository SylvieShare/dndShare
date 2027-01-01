package ru.dndshare.preview

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal suspend fun statusCatalogue(space: Workspace, context: GameContext, allowLegacy: Boolean = false): Map<Long,CatalogueItem> {
    val version = context.sourceVersionId
    if (version <= 0) throw Problem(400, "Не определена редакция правил.")
    val scope = CatalogueScope(allowLegacy = allowLegacy)
    return (space.catalogue.offline(context.sourceId)?.filter(version, 15, "", sources = scope)
        ?: space.catalogue.families(context, setOf(15L), scope)).associateBy { it.id }
}

@Composable
internal fun StateLine(name: String, image: String?, detail: String = "", selected: Boolean? = null,
    onClick: (() -> Unit)? = null) {
    ShareTile(Modifier.fillMaxWidth(), onClick = onClick, selected = selected == true,
        color = Share.colors.raised, padding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 38.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!image.isNullOrBlank()) Artwork(image, name, Modifier.size(32.dp), handbook = true, fit = true)
            else Icon(painterResource(Res.drawable.lucide_activity), null, Modifier.size(24.dp), tint = Share.colors.highlight)
            Column(Modifier.weight(1f)) {
                ShareTitle(name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                if (detail.isNotEmpty()) ShareHint(detail)
            }
            if (selected != null) ShareCheckbox(selected, null)
        }
    }
}

@Composable
internal fun ConditionPicker(context: GameContext, ids: List<Long>, enabled: Boolean, close: () -> Unit,
    heading: @Composable RowScope.(Int) -> Unit, sources: JsonObject = JsonObject(emptyMap()),
    commit: (List<Long>, Map<Long,CatalogueItem>) -> Unit) {
    val space = LocalSpace.current
    var selected by remember(ids) { mutableStateOf(ids) }
    var search by remember { mutableStateOf("") }
    val scope = remember(sources) { sources.catalogueScope() }
    val request = rememberRequest(context, space, scope.allowLegacy) { statusCatalogue(space, context, scope.allowLegacy) }
    val allowed = scope.books
    val books = remember(request.value, allowed) { request.value?.values?.conditionBooks(allowed).orEmpty() }
    var filter by remember(books) { mutableStateOf(emptySet<Long>()) }
    var expanded by remember(context) { mutableStateOf(false) }
    ShareEditorPanel(compact = LocalWindow.current == ShareWindow.Phone, close = close, scrollable = false,
        title = { heading(selected.size) },
        actions = {
            ShareEditorActions("Отмена", "Применить", request.value != null &&
                selected.toSet() != ids.toSet() && enabled, close) {
                val effects = request.value ?: return@ShareEditorActions
                commit(selected, effects)
            }
        }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { SearchField(search, "Найти состояние") { search = it } }
            if (books.isNotEmpty()) ShareChip(expanded || filter.isNotEmpty(), { expanded = !expanded }) {
                Text(if (filter.isEmpty()) "Источники" else "Источники · " + filter.size)
            }
        }
        if (expanded && books.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().heightIn(max = 144.dp).verticalScroll(rememberScrollState())) {
                BookFilterSection(books, filter) { filter = it }
                if (filter.isNotEmpty()) ShareChip(false, { filter = emptySet() }) { Text("Сбросить источники") }
            }
        }
        Loaded(request) { effects ->
            val filtered = remember(effects, search, allowed, filter, ids) {
                val query = search.searchKey()
                effects.values.filter { item ->
                    // Keep existing effects removable even after the character changes books.
                    (item.availableCondition(allowed, filter) || item.id in ids && filter.isEmpty()) &&
                        (query.isBlank() || query in item.name.searchKey() || query in item.nameEn.orEmpty().searchKey())
                }.sortedByDescending { it.id in ids }
            }
            if (filtered.isEmpty()) ShareHint(if (search.isBlank() && filter.isEmpty()) "В справочнике нет состояний" else "Ничего не найдено")
            androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(filtered.size, key = { filtered[it].id }) { index ->
                    val effect = filtered[index]
                    val active = effect.id in selected
                    StateLine(effect.name, effect.iconImageUrl, effect.statusSummary(), selected = active) {
                        selected = if (active) selected - effect.id else selected + effect.id
                    }
                }
            }
        }
    }
}

@Composable
internal fun EffectEditor(title: String, original: JsonObject, item: CatalogueItem?, version: Long?, enabled: Boolean,
    close: () -> Unit, actions: (@Composable (Boolean) -> Unit)? = null, commit: (JsonObject?) -> Unit) {
    val before = EffectDurationDraft(original["duration"].objectValue())
    val initial = original.effectLevel(item).coerceAtLeast(1)
    val cap = item?.data?.get("max_level").number().takeIf { it > 0 } ?: 99
    var duration by remember(original) { mutableStateOf(before) }
    var level by remember(original,initial) { mutableIntStateOf(initial) }
    var remove by remember(original) { mutableStateOf(false) }
    val changed = level != initial || duration != before
    val valid = (duration == before || duration.document() != null) && (level == initial || level in 1..cap)
    val nav = LocalNav.current
    FormDialog(onDismissRequest = close, scrollable = true, title = { ShareHeading(title) },
        confirmButton = {
            ShareButton({
                commit(if (remove) null else original.adjustedEffect(item,
                    level.takeIf { it != initial }, duration.takeIf { it != before }))
            }, enabled = enabled && (remove || changed && valid), destructive = remove) {
                Text(if (remove) "Снять эффект" else "Сохранить")
            }
        }, dismissButton = { ShareTextButton(close) { Text("Отмена") } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (remove) {
                    Text("Снять этот экземпляр эффекта?")
                    ShareTextButton({ remove = false }) { Text("Вернуться к настройкам") }
                } else {
                    val source = original["source"].objectValue().text("label")
                    if (source.isNotBlank()) ShareHint(source)
                    if (original["concentration"] == JsonPrimitive(true)) ShareHint("Концентрация")
                    if (item != null) ShareTextButton({ close(); nav.go(itemAddress(item.id, version)) }) { Text("Открыть описание") }
                    actions?.invoke(enabled && !changed)
                    if (item?.data?.get("level").number() > 0 && initial <= cap)
                        Counter("Уровень", level, 1..cap) { level = it }
                    ChooseRow("Длительность", effectDurations.toList(), listOf(duration.kind)) {
                        duration = duration.copy(kind = it)
                    }
                    if (duration.kind in timedEffectDurations) ShareLabeledField(duration.value, {
                        duration = duration.copy(value = it.filter(Char::isDigit).take(10))
                    }, "Количество")
                    if (duration.kind == "custom") ShareLabeledField(duration.text, {
                        duration = duration.copy(text = it.take(200).dropLastWhile { ch -> ch.isHighSurrogate() })
                    }, "Когда заканчивается")
                    if (!valid) ShareHint("Проверьте длительность эффекта.")
                    ShareTextButton({ remove = true }, enabled = enabled) { Text("Снять эффект", color = Share.colors.danger) }
                }
            }
        })
}
