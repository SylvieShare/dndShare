package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun StatEditor(editor:SheetEditor,derived:DndDerivedValues,id:String,skill:String?,savingThrow:Boolean=false,close:()->Unit) {
    val sheet=editor.sheet
    val index = creationStats.indexOf(id)
    val ability = derived.metadata.suggests["16"]?.find { it.id == index + 1L }
    val heading = ability?.value ?: statTitles[index]
    val tint = ability?.color?.removePrefix("#")?.takeIf { it.length == 6 }?.toIntOrNull(16)
        ?.let { Color(it or 0xff000000.toInt()) } ?: statPalette[index]
    val title=if (skill==null) heading else derived.checks(id).let {
        it.skills.getOrNull(it.skillKeys.indexOf(skill))?.title ?: "Навык"
    }
    val section = when {
        skill != null -> StatSection.Skill
        savingThrow -> StatSection.Save
        else -> StatSection.Ability
    }
    var draft by remember(id, section, skill) { mutableStateOf(StatDraft.read(sheet,id,section,skill)) }
    val current = draft
    val changed = current != null && !current.current(sheet)
    val patches = if (!changed && current?.valid == true) current.changes(sheet) else emptyList()
    val engine = LocalSheetEngine.current
    val preview = rememberRequest(derived, patches, engine) {
        if (patches.isEmpty()) derived else {
            val next = sheet.copy(data = applySheetPatches(sheet.data, patches))
            DndDerivedValues(next, derived.items, derived.metadata).evaluate(engine, partial = true)
        }
    }
    val total = (if (patches.isEmpty()) derived else preview.value)?.let { result ->
        val stats = result.metrics.stats.getValue(id)
        when (section) {
            StatSection.Ability -> result.score(id).toString()
            StatSection.Save -> signed(stats.save.total)
            StatSection.Skill -> stats.skills[skill]?.total?.let(::signed)
        }
    }
    var removing by remember { mutableStateOf(false) }
    if (removing && current!=null) {
        ShareDialog(onDismissRequest={ removing=false },title={ ShareHeading("Удалить навык?") },
            text={ Text(title) },confirmButton={ ShareButton({
                editor.checked(close) { current.changes(sheet,remove=true) }
            },enabled=editor.enabled && !changed) { Text("Удалить") } },
            dismissButton={ ShareTextButton({ removing=false }) { Text("Отмена") } })
        return
    }
    val enabled = editor.enabled && !changed
    val canSave = enabled && patches.isNotEmpty()
    val focus = LocalFocusManager.current
    ShareEditorPanel(
        compact = LocalWindow.current == ShareWindow.Phone,
        close = close,
        width = 460.dp,
        title = {
            Row(Modifier.weight(1f).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!ability?.iconImageUrl.isNullOrBlank()) {
                    Artwork(ability.iconImageUrl, heading, Modifier.size(36.dp), handbook = true, fit = true)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(when (section) {
                        StatSection.Ability -> "Характеристика"
                        StatSection.Save -> "Спасбросок"
                        StatSection.Skill -> "Навык · $heading"
                    }, fontSize = 11.sp, lineHeight = 14.sp, color = Share.colors.secondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(title, style = MaterialTheme.typography.displayLarge, fontSize = 23.sp,
                        lineHeight = 25.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                val result = if (current?.valid == true && !changed) total ?: "…" else "—"
                Row(Modifier.background(tint.copy(alpha = .12f), MaterialTheme.shapes.small)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("Итого", fontSize = 11.sp, color = Share.colors.secondary)
                    Text(result, color = tint, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
            }
            ShareIconButton(close) { Icon(painterResource(Res.drawable.lucide_x), "Закрыть", Modifier.size(18.dp)) }
        },
        actions = {
            Column(Modifier.fillMaxWidth()) {
                HorizontalDivider(color = Share.colors.border)
                Row(Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically) {
                    ShareTextButton(close, Modifier.heightIn(min = Share.sizes.touch)) { Text("Отмена") }
                    ShareButton({
                        focus.clearFocus()
                        editor.apply(patches, close)
                    }, Modifier.widthIn(min = 116.dp), enabled = canSave) { Text("Сохранить") }
                }
            }
        },
    ) {
        when {
            changed -> ShareHint("Характеристика изменилась. Откройте её заново.")
            current == null -> ShareHint("У поля другой формат. Проверьте данные листа.")
            else -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (section == StatSection.Ability) {
                    val active = derived.metrics.stats.getValue(id)
                    StatBaseField(current.score, enabled) { draft = current.edit(score = it) }
                    if (active.bonus != 0) ShareValueRow("От состояний", signed(active.bonus))
                    if (active.minimum > 0) ShareValueRow("Минимум", active.minimum.toString())
                } else {
                    if (skill != null) {
                        val originalName = derived.metadata.suggests["15"]?.find { it.id == skill.toLongOrNull() }?.value
                        ShareLabeledField(current.title, { draft = current.edit(title = it.take(180)) },
                            "Своё название", Modifier.fillMaxWidth(), hint = originalName ?: title, enabled = enabled,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done))
                    }
                    val context = RuleContext(kind = if (savingThrow) "saving_throw" else "skill_check",
                        ability = index + 1L, skill = skill?.toLongOrNull())
                    val sources = derived.rules(if (savingThrow) "save_proficiency" else "skill_proficiency", context)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatSectionLabel("Владение")
                        if (savingThrow) {
                            Row(Modifier.fillMaxWidth().heightIn(min = Share.sizes.touch)
                                .background(Share.colors.raised, MaterialTheme.shapes.small)
                                .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                Icon(painterResource(Res.drawable.lucide_shield), null, Modifier.size(18.dp),
                                    tint = Share.colors.secondary)
                                Text("Владение спасброском", Modifier.weight(1f), fontSize = 13.sp)
                                ShareSwitch(current.rank == 1 || sources.isNotEmpty(), {
                                    draft = current.edit(rank = if (it) 1 else 0)
                                }, enabled = enabled && sources.isEmpty())
                            }
                        } else {
                            StatRankChoices(current.rank, enabled) { draft = current.edit(rank = it) }
                        }
                        val names = sources.map { it.sourceLabel }.filter(String::isNotBlank).distinct()
                        if (names.isNotEmpty()) ShareHint("Источник · " + names.joinToString())
                    }
                }
                StatBonusFields(current.score, enabled) { draft = current.edit(score = it) }
                if (!current.valid) {
                    val badBase = section == StatSection.Ability && current.score.base.toIntOrNull() !in 1..30
                    Text(if (badBase) "Основное значение должно быть от 1 до 30." else "Введите целое число в поле поправки.",
                        color = Share.colors.danger, fontSize = 12.sp)
                }
                if (current.removable) {
                    ShareTextButton({ removing = true }, enabled = enabled) { Text("Удалить навык", color = Share.colors.danger) }
                }
            }
        }
    }
}

@Composable
private fun StatSectionLabel(title: String) {
    Text(title.uppercase(), fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = .9.sp,
        fontWeight = FontWeight.Bold, color = Share.colors.secondary)
}

@Composable
private fun StatRankChoices(rank: Int, enabled: Boolean, change: (Int) -> Unit) {
    val labels = listOf("Без владения", "Владение", "Компетентность")
    val icons = listOf(Res.drawable.lucide_minus, Res.drawable.lucide_circle_check, Res.drawable.lucide_gem)
    val shape = MaterialTheme.shapes.medium
    Row(Modifier.fillMaxWidth().selectableGroup().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (index in labels.indices) {
            val selected = rank == index
            val color = if (selected) Share.colors.highlight else Share.colors.secondary
            Column(Modifier.weight(1f).fillMaxHeight().heightIn(min = 56.dp).clip(shape)
                .background(if (selected) Share.colors.selection else Share.colors.raised)
                .border(1.dp, if (selected) Share.colors.highlight.copy(alpha = .6f) else Share.colors.border, shape)
                .selectable(selected, enabled = enabled, role = Role.RadioButton) { change(index) }
                .padding(horizontal = 3.dp, vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
                Icon(painterResource(icons[index]), null, Modifier.size(18.dp), tint = color)
                Text(labels[index], color = if (selected) Share.colors.text else color, fontSize = 11.sp,
                    lineHeight = 14.sp, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun StatBaseField(score: ScoreDraft, enabled: Boolean, update: (ScoreDraft) -> Unit) {
    val current = score.base.toIntOrNull()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.weight(1f)) { StatSectionLabel("Основное значение") }
        Row(Modifier.clip(MaterialTheme.shapes.small).background(Share.colors.raised),
            verticalAlignment = Alignment.CenterVertically) {
            ShareIconButton({ update(score.base(((current ?: 10) - 1).toString())) },
                enabled = enabled && current != null && current > 1) {
                Icon(painterResource(Res.drawable.lucide_minus), "Уменьшить значение", Modifier.size(16.dp))
            }
            ShareField(score.base, { if (it.length <= 2 && it.all(Char::isDigit)) update(score.base(it)) },
                Modifier.width(64.dp).semantics { contentDescription = "Основное значение" },
                enabled = enabled, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done))
            ShareIconButton({ update(score.base(((current ?: 10) + 1).toString())) },
                enabled = enabled && current != null && current < 30) {
                Icon(painterResource(Res.drawable.lucide_plus), "Увеличить значение", Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun StatBonusFields(score: ScoreDraft, enabled: Boolean, update: (ScoreDraft) -> Unit) {
    val focus = LocalFocusManager.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { StatSectionLabel("Бонусы") }
            ShareTextButton({ update(score.add()) }, enabled = enabled) {
                Icon(painterResource(Res.drawable.lucide_plus), null, Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Добавить бонус")
            }
        }
        for ((index, bonus) in score.rows.withIndex()) {
            if (bonus.locked) {
                Row(Modifier.fillMaxWidth().background(Share.colors.raised, MaterialTheme.shapes.small)
                    .padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Icon(painterResource(Res.drawable.lucide_lock_keyhole), null, Modifier.size(16.dp),
                        tint = Share.colors.secondary)
                    Column(Modifier.weight(1f)) {
                        Text(bonus.name.ifBlank { "Бонус" }, fontSize = 13.sp)
                        Text(bonus.origin.ifBlank { "От способности" }, fontSize = 11.sp, color = Share.colors.secondary)
                    }
                    Text(bonus.amount.toIntOrNull()?.let(::signed) ?: bonus.amount, fontWeight = FontWeight.SemiBold)
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Bottom) {
                    ShareLabeledField(bonus.name, { name -> update(score.adjust(index) { edit(name = name) }) },
                        "Название бонуса", Modifier.weight(1f), enabled = enabled,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
                    ShareLabeledField(bonus.amount, { amount ->
                        val value = amount.trim()
                        val digits = if (value.startsWith("-") || value.startsWith("+")) value.drop(1) else value
                        if (value.length <= 11 && digits.all(Char::isDigit)) {
                            update(score.adjust(index) { edit(amount = value) })
                        }
                    }, "Поправка", Modifier.width(76.dp), enabled = enabled,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done))
                    ShareIconButton({
                        focus.clearFocus()
                        update(score.remove(index))
                    }, enabled = enabled) {
                        Icon(painterResource(Res.drawable.lucide_trash), "Удалить бонус ${index + 1}",
                            Modifier.size(18.dp), tint = Share.colors.danger)
                    }
                }
            }
        }
    }
}
