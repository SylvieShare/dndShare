package ru.dndshare.preview.creation

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal data class WizardCard(
    val key: String, val title: String, val cover: String?, val summary: String,
    val facts: List<String> = emptyList(), val icon: String? = null,
)

private fun CatalogueItem.card(): WizardCard {
    val facts = buildList {
        val speed = data["speed"].number()
        if (speed > 0) add("$speed фт")
        val die = data.text("hit_die").removePrefix("d").removePrefix("к")
        if (typeId == 9L && die.isNotBlank()) add("Кость хитов · к$die")
        for (entry in data["asi"].arrayValue()) {
            val bonus = entry.objectValue()
            val stat = creationStats.getOrNull(bonus["ability"].number() - 1) ?: continue
            add(stat + " " + signed(bonus["bonus"].number()))
        }
        val stats = data["primary_abilities"].arrayValue().mapNotNull { creationStats.getOrNull(it.number() - 1) }
        if (stats.isNotEmpty()) add(stats.joinToString(" / "))
        if (data.text("feature").isNotBlank()) add(data.text("feature"))
    }
    return WizardCard(id.toString(), name, coverImageUrl, plain(data.text("short_description")),
        facts, iconImageUrl)
}

@Composable
internal fun WizardGallery(
    cards: List<WizardCard>, selected: String?, panoramic: Boolean = false, choose: (String) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = (maxWidth.value / if (panoramic) 340 else 246).toInt().coerceIn(1, if (panoramic) 3 else 4)
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            for (line in cards.chunked(columns)) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    for (card in line) key(card.key) {
                        WizardCover(card, selected == card.key, Modifier.weight(1f).fillMaxHeight(),
                            if (panoramic) 2.45f else 1.85f) { choose(card.key) }
                    }
                    repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
internal fun WizardCover(card: WizardCard, selected: Boolean, modifier: Modifier, ratio: Float, open: (() -> Unit)? = null) {
    ShareTile(modifier, selected = selected, onClick = open, padding = PaddingValues(0.dp), gap = 0.dp) {
        Box(Modifier.fillMaxWidth().aspectRatio(ratio).background(Brush.linearGradient(
            listOf(Share.colors.highlight.copy(alpha = .19f), Share.colors.raised))), contentAlignment = Alignment.Center) {
            when {
                !card.cover.isNullOrBlank() -> Artwork(card.cover, card.title, Modifier.matchParentSize(), handbook = true)
                !card.icon.isNullOrBlank() -> Artwork(card.icon, card.title, Modifier.size(82.dp), handbook = true, fit = true)
                else -> Display(card.title.take(1), 54f)
            }
            if (selected) Icon(painterResource(Res.drawable.lucide_circle_check), "Выбрано",
                Modifier.align(Alignment.TopEnd).padding(10.dp).background(Share.colors.surface,
                    MaterialTheme.shapes.large).padding(3.dp).size(20.dp), Share.colors.highlight)
        }
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Display(card.title, 23f)
            if (card.facts.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (fact in card.facts) Text(fact, Modifier.background(Share.colors.selection, MaterialTheme.shapes.small)
                    .padding(horizontal = 7.dp, vertical = 3.dp), color = Share.colors.highlight, fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold)
            }
            if (card.summary.isNotBlank() && open != null)
                Text(card.summary, fontSize = 13.sp, lineHeight = 18.sp, color = Share.colors.secondary,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun WizardPanel(title: String, content: @Composable ColumnScope.() -> Unit) {
    ShareTile(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
        val accent = Share.colors.highlight
        Column(Modifier.fillMaxWidth().drawBehind { drawRect(accent, size = Size(3.dp.toPx(), size.height)) }
            .padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            ShareHeading(title)
            content()
        }
    }
}

@Composable
internal fun IllustratedStage(
    ctx: CreationContext, field: String, type: Long, title: String, about: String,
    change: (CreationDraft) -> Unit, details: @Composable () -> Unit,
) {
    val selected = ctx.item(field)
    val cards = remember(ctx.catalogue, type) { ctx.catalogue.filter { it.typeId == type }.map { it.card() } }
    var browsing by rememberSaveable(field) { mutableStateOf(selected == null) }
    var offset by rememberSaveable(field) { mutableIntStateOf(0) }
    val scroll = LocalWizardScroll.current
    val list = browsing || selected == null
    val fade = remember(list) { Animatable(0f) }
    LaunchedEffect(list) {
        scroll.scrollTo(if (list) offset else 0)
        fade.animateTo(1f, tween(180))
    }
    Column(Modifier.fillMaxWidth().graphicsLayer { alpha = fade.value }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (list) {
            Display(title, 28f)
            if (cards.isEmpty()) ShareHint("Нет доступных вариантов. Проверьте источники на шаге «Версия».")
            WizardGallery(cards, selected?.id?.toString(), field == "background") {
                offset = scroll.value
                change(chooseCreationItem(ctx, field, it.toLong()))
                browsing = false
            }
        } else {
            ShareTextButton({ browsing = true }) { Text("‹  " + when (field) {
                "race" -> if (ctx.draft.version == "2024") "К выбору вида" else "К выбору расы"
                "charClass" -> "К выбору класса"
                else -> "К выбору предыстории"
            }) }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val wide = maxWidth >= 720.dp
                val info: @Composable () -> Unit = {
                    val description = selected.data.text("description").ifBlank { selected.data.text("desc") }
                    if (description.isNotBlank()) WizardPanel(about) { RichDescription(description) }
                }
                if (wide) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    WizardCover(selected.card(), true, Modifier.weight(.42f), 1.6f)
                    Box(Modifier.weight(.58f)) { info() }
                } else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    WizardCover(selected.card(), true, Modifier.fillMaxWidth(), 2.1f)
                    info()
                }
            }
            details()
        }
    }
}

@Composable
internal fun FamilyBranch(ctx: CreationContext, key: String, title: String, change: (CreationDraft) -> Unit) {
    val items = ctx.children(key)
    if (items.isEmpty()) return
    WizardPanel(title) {
        WizardGallery(items.map { it.card() }, ctx.item(key)?.id?.toString()) {
            change(chooseCreationItem(ctx, key, it.toLong()))
        }
        ctx.item(key)?.let { item ->
            val text = item.data.text("description").ifBlank { item.data.text("desc") }
            if (text.isNotBlank()) RichDescription(text)
        }
    }
}

@Composable
internal fun FeatureSummary(items: List<CatalogueItem>, title: String = "Способности") {
    if (items.isEmpty()) return
    WizardPanel(title) {
        for (item in items) key(item.id) {
            var expanded by rememberSaveable { mutableStateOf(false) }
            val description = item.data.text("desc").ifBlank { item.data.text("description") }
            ShareTile(Modifier.fillMaxWidth(), color = Share.colors.raised, padding = PaddingValues(9.dp),
                onClick = if (description.isBlank()) null else ({ expanded = !expanded })) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    if (!item.iconImageUrl.isNullOrBlank()) Artwork(item.iconImageUrl, item.name, Modifier.size(32.dp), handbook = true, fit = true)
                    Text(item.name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    if (description.isNotBlank()) Text(if (expanded) "−" else "+", color = Share.colors.highlight)
                }
                if (expanded) RichDescription(description)
            }
        }
    }
}

@Composable
internal fun DraftChoices(ctx: CreationContext, step: Int, change: (CreationDraft) -> Unit) {
    val choices = remember(ctx, step) { creationChoices(ctx, step) }
    for (choice in choices) key(choice.key) {
        val selected = ctx.picked(choice.key)
        val isItem = choice.key in setOf("feats", "originFeat", "cantrips", "spells1") ||
            choice.key.startsWith("selection:") || choice.key.startsWith("background:")
        var query by rememberSaveable { mutableStateOf("") }
        WizardPanel(choice.title + " · " + selected.size + " / " + choice.count) {
            if (choice.options.size > 10) SearchField(query, "Найти вариант") { query = it }
            val visible = choice.options.filter { it.first in selected || it.second.contains(query.trim(), true) }
            if (visible.isEmpty()) ShareHint(if (query.isBlank()) "Нет подходящих вариантов" else "Ничего не найдено")
            val missing = selected.filter { id -> choice.options.none { it.first == id } }
            for (id in missing) ShareTextButton({ change(pickCreationChoice(ctx, choice.key, id, choice.count)) }) {
                Text("Убрать недоступный выбор · " + (ctx.items[id.toLongOrNull()]?.name ?: id))
            }
            val limit = if (isItem) 8 else 18
            var all by rememberSaveable(query) { mutableStateOf(false) }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columns = (maxWidth.value / if (isItem) 290 else 230).toInt().coerceIn(1, 3)
                val cellWidth = (maxWidth - 8.dp * (columns - 1)) / columns
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((value, label) in visible.filterIndexed { index, pair -> all || index < limit || pair.first in selected }) key(value) {
                        val picked = value in selected
                        val reason = choice.invalidOptions[value]
                        val item = if (isItem) ctx.items[value.toLongOrNull()] else null
                        val available = picked || (reason == null && (choice.count == 1 || selected.size < choice.count))
                        val dictionary = when (choice.key) {
                            "classSkills", "raceSkills" -> "15"
                            "classTools" -> "5"
                            "raceLanguages", "backgroundLanguages" -> "6"
                            else -> null
                        }
                        val suggestion = dictionary?.let { ctx.metadata.suggests[it]?.find { row -> row.id.toString() == value } }
                        val image = item?.iconImageUrl ?: suggestion?.iconImageUrl
                        val description = item?.data?.let { it.text("description").ifBlank { it.text("desc") } }
                            ?: suggestion?.desc.orEmpty()
                        var expanded by remember { mutableStateOf(false) }
                        ShareTile(Modifier.width(cellWidth), color = if (picked) Share.colors.selection else Share.colors.raised,
                            selected = picked, padding = PaddingValues(horizontal = 10.dp, vertical = 6.dp), onClick = if (available) ({
                                change(pickCreationChoice(ctx, choice.key, value, choice.count))
                            }) else null) {
                            Row(Modifier.heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                if (image != null) Artwork(image, label, Modifier.size(34.dp), handbook = true, fit = true)
                                Text(label, Modifier.weight(1f), color = if (available) Share.colors.text else Share.colors.muted,
                                    fontSize = 14.sp, lineHeight = 18.sp)
                                if (description.isNotBlank()) ShareIconButton({ expanded = !expanded }, Modifier.size(36.dp)) {
                                    Icon(painterResource(Res.drawable.lucide_book_open), "Описание · " + label, Modifier.size(18.dp))
                                }
                                if (picked) Icon(painterResource(Res.drawable.lucide_circle_check), "Выбрано", Modifier.size(19.dp), Share.colors.highlight)
                            }
                            if (reason != null) ShareHint(reason)
                            if (expanded) RichDescription(description)
                        }
                    }
                }
            }
            if (visible.size > limit) ShareTextButton({ all = !all }) {
                Text(if (all) "Свернуть" else "Показать все · " + visible.size)
            }
        }
    }
}
