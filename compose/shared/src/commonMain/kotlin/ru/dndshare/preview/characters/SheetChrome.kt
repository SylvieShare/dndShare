package ru.dndshare.preview.characters

import ru.dndshare.preview.*

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal enum class SheetTab(val title: String, val icon: DrawableResource) {
    Stats("Статы", Res.drawable.lucide_list),
    Actions("Действия", Res.drawable.lucide_swords),
    Magic("Магия", Res.drawable.lucide_wand_sparkles),
    Features("Способности", Res.drawable.lucide_sparkles),
    Inventory("Предметы", Res.drawable.lucide_box),
    Personality("Личность", Res.drawable.lucide_user_round),
    Diary("Дневник", Res.drawable.lucide_pencil),
    Reference("Памятка", Res.drawable.lucide_zap),
    History("История", Res.drawable.lucide_clock_3),
}

@Composable
internal fun SheetTabs(tabs: List<SheetTab>, current: SheetTab, select: (SheetTab) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Share.colors.header).horizontalScroll(rememberScrollState()).padding(6.dp)) {
        for (tab in tabs) {
            val active = tab == current
            Column(
                Modifier.widthIn(min = if (active) 84.dp else 48.dp).heightIn(min = 48.dp)
                    .clip(MaterialTheme.shapes.small)
                    .then(if (active) Modifier.background(Share.colors.selection) else Modifier)
                    .clickable { select(tab) }.padding(horizontal = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Icon(painterResource(tab.icon), tab.title, Modifier.size(21.dp),
                    tint = if (active) Share.colors.highlight else Share.colors.muted)
                if (active) Text(tab.title, color = Share.colors.highlight, fontSize = 11.sp, lineHeight = 14.sp,
                    fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
internal fun SheetHeader(
    editor: SheetEditor, derived: DndDerivedValues, wide: Boolean, visibility: () -> Unit,
    clone: () -> Unit, history: () -> Unit,
) {
    val nav = LocalNav.current
    val sheet = editor.sheet
    val dnd = sheet.templateName == "DND5"
    var panel by remember { mutableStateOf("") }
    val hp = sheet.values["hp"].objectValue()
    val name = sheet.name
    val max = derived.hpMaximum()
    val current = hp["current"].number()
    val temp = hp["temp"].number()
    Column(Modifier.fillMaxWidth().background(Share.colors.header)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 78.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ShareIconButton(nav::back) { Icon(painterResource(Res.drawable.lucide_arrow_left), "Назад") }
            Artwork(sheet.iconImageUrl ?: sheet.portrait, name, Modifier.size(44.dp))
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.displayLarge.copy(fontSize = 21.sp, lineHeight = 25.sp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (dnd && hp.isNotEmpty()) {
                    val tint = if (current <= max / 3) Share.colors.danger else Share.colors.success
                    Row(Modifier.clip(MaterialTheme.shapes.small).background(tint.copy(alpha = .14f))
                        .border(1.dp, tint.copy(alpha = .45f), MaterialTheme.shapes.small)
                        .clickable(enabled = editor.enabled) { panel = "Хиты" }
                        .padding(horizontal = 12.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(painterResource(Res.drawable.lucide_heart), "Хиты", Modifier.size(18.dp), tint = tint)
                        Text(current.toString(), style = MaterialTheme.typography.displayLarge.copy(
                            fontSize = 26.sp, lineHeight = 29.sp, color = tint))
                        Text("/ $max", color = Share.colors.muted, fontSize = 12.sp)
                        if (temp > 0) Text("+$temp", fontSize = 12.sp, color = Share.colors.info, maxLines = 1, softWrap = false)
                    }
                } else ShareHint(sheet.subtitle().ifBlank { sheet.sourceName })
            }
            if (wide && dnd) SheetMetrics(derived) { panel = it }
            if (editor.saved.pending) ShareIconButton(editor::send, enabled = editor.enabled) {
                Icon(painterResource(Res.drawable.lucide_refresh_cw),
                    "Отправить изменения · ${editor.saved.draft.edits.size}", tint = Share.colors.highlight)
            }
            ShareIconButton({ panel = "Настройки листа" }) {
                Icon(painterResource(Res.drawable.lucide_settings), "Настройки листа")
            }
        }
        if (!wide && dnd) SheetMetrics(derived) { panel = it }
        HorizontalDivider(color = Share.colors.border)
    }
    if (panel.isEmpty()) return
    ShareDialog(
        onDismissRequest = { panel = "" }, title = { ShareHeading(panel) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (panel) {
                    "Хиты" -> {
                        val base = hp["max"].objectValue()["base"].number(hp["max"].number())
                        Counter("Текущие", current, 0..max) { editor.edit { sheet.hpPatches(it, temp, base) } }
                        Counter("Временные", temp, 0..9999) { editor.edit { sheet.hpPatches(current, it, base) } }
                        Counter("Базовый максимум", base, 1..9999) { editor.edit { sheet.hpPatches(current, temp, it) } }
                    }
                    "Кубики" -> Dice()
                    "Отдых" -> RestControls(editor, derived)
                    else -> {
                        if (editor.owner) {
                            if (dnd) EditableText(editor, "Имя", listOf("name"))
                            ShareTextButton({ editor.history(false) }, enabled = editor.enabled && editor.saved.draft.undo.isNotEmpty()) { Text("Отменить правку") }
                            ShareTextButton({ editor.history(true) }, enabled = editor.enabled && editor.saved.draft.redo.isNotEmpty()) { Text("Повторить правку") }
                            if (dnd) ShareTextButton({ panel = "Отдых" }) { Text("Отдых") }
                            ShareTextButton({ visibility(); panel = "" }, enabled = editor.enabled && !editor.saved.pending) {
                                Text(if (sheet.publicVisible) "Закрыть доступ" else "Открыть доступ по ссылке")
                            }
                            ShareTextButton({ clone(); panel = "" }, enabled = editor.enabled && !editor.saved.pending) { Text("Создать копию") }
                            ShareTextButton({ history(); panel = "" }) { Text("История изменений") }
                        }
                        ShareHint(sheet.sourceName + " · " + sheet.sourceVersion)
                        ShareTextButton({ panel = ""; nav.go("/chars") }) { Text("Персонажи") }
                    }
                }
            }
        },
        confirmButton = { ShareTextButton({ panel = "" }) { Text("Закрыть") } },
    )
}

@Composable
private fun SheetMetrics(derived: DndDerivedValues, open: (String) -> Unit) {
    val sheet = derived.sheet
    val initiative = sheet.values["initiative"].objectValue()
    val bonus = initiative["base"].number() + initiative["bonuses"].bonusTotal() +
        if (initiative["use_dex"] == JsonPrimitive(false)) 0 else abilityModifier(derived.score("DEX"))
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
        @Composable fun metric(icon: DrawableResource, title: String, value: String = "") {
            val modifier = if (value.isBlank()) Modifier.clickable { open(title) } else Modifier
            Column(modifier.widthIn(min = 66.dp).heightIn(min = 54.dp).padding(horizontal = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(icon), null, Modifier.size(21.dp), tint = Share.colors.muted)
                    if (value.isNotEmpty()) Text(" $value", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                }
                Text(title, fontSize = 10.sp, lineHeight = 14.sp, color = Share.colors.secondary)
            }
        }
        metric(Res.drawable.lucide_shield, "КД", derived.armor.total.toString())
        metric(Res.drawable.lucide_gauge, "Скорость", derived.speed().toString())
        metric(Res.drawable.lucide_zap, "Иниц.", signed(bonus))
        metric(Res.drawable.lucide_badge, "Маст.", signed(sheet.proficiency()))
        metric(Res.drawable.lucide_dices, "Кубики")
        metric(Res.drawable.lucide_moon, "Отдых")
    }
}

@Composable
internal fun StatCards(editor: SheetEditor, derived: DndDerivedValues) {
    var selected by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("auto") }
    var result by remember { mutableStateOf<SheetRollResult?>(null) }
    val sheet = editor.sheet
    ru.dndshare.client.character.creation.creationStats.forEachIndexed { index, id ->
        val title = ru.dndshare.client.character.creation.statTitles[index]
        val score = derived.score(id)
        val modifier = abilityModifier(score)
        val stat = sheet.values[id].objectValue()
        val checks = remember(derived, id) { derived.checks(id) }
        val bonus = checks.save.bonus
        fun roll(save: Boolean) {
            val request = if (save) checks.save else checks.ability
            result = rollSheet(request, derived, if (mode == "auto") request.manualMode else mode)
        }
        ShareTile(Modifier.fillMaxWidth(), onClick = { selected = id }, padding = PaddingValues(0.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 80.dp).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(3.dp).height(54.dp).background(Share.colors.muted, RoundedCornerShape(2.dp)))
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text(id, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Share.colors.muted)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(signed(modifier), fontSize = 32.sp, lineHeight = 37.sp, fontWeight = FontWeight.Bold, color = Share.colors.secondary)
                        Text("  ($score)", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Text("СПАС  |  " + signed(bonus), Modifier.clip(MaterialTheme.shapes.medium).clickable { roll(true) }
                    .background(Share.colors.raised).padding(horizontal = 10.dp, vertical = 8.dp), fontSize = 12.sp, lineHeight = 16.sp)
            }
        }
        if (selected == id) ShareDialog(
            onDismissRequest = { selected = "" }, title = { ShareHeading(title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (editor.enabled) {
                        val base = stat["value"].objectValue()["base"].number(stat["value"].number(10))
                        Counter("База", base, 1..30) { editor.edit { listOf(sheet.manualStatPatch(id, it)) } }
                    }
                    if (checks.skills.isNotEmpty()) ShareHeading("Навыки")
                    for (skill in checks.skills) {
                        val label = skill.title + when (skill.proficiencyRank) {
                            2 -> " · ×2"
                            1 -> " · ×1"
                            else -> ""
                        }
                        ShareValueRow(label, signed(skill.bonus), filled = true, onClick = {
                            selected = ""
                            result = rollSheet(skill, derived, if (mode == "auto") skill.manualMode else mode)
                        })
                    }
                    for ((key, label) in listOf("auto" to "Автоматически", "normal" to "Обычно", "advantage" to "Преимущество", "disadvantage" to "Помеха")) {
                        ShareValueRow(label, if (mode == key) "Выбрано" else "", filled = mode == key, onClick = { mode = key })
                    }
                }
            },
            confirmButton = { ShareButton({ selected = ""; roll(false) }) { Text("Проверка " + signed(checks.ability.bonus)) } },
            dismissButton = { ShareTextButton({ selected = ""; roll(true) }) { Text("Спас " + signed(bonus)) } },
        )
    }
    result?.let { roll ->
        ShareDialog(onDismissRequest = { result = null }, title = { ShareHeading(roll.title) },
            text = { Column { Display(roll.total.toString(), 52f); ShareHint(roll.rolls.joinToString(" · ") + "   " + signed(roll.bonus)) } },
            confirmButton = { ShareButton({ result = null }) { Text("Готово") } })
    }
}
