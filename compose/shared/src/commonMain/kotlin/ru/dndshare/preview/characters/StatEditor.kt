package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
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
    val heading = derived.metadata.suggests["16"]?.find { it.id == index + 1L }?.value ?: statTitles[index]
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
    val total = preview.value?.let { result ->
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
    ShareEditorPanel(
        compact = LocalWindow.current == ShareWindow.Phone,
        close = close,
        title = {
            Box(Modifier.weight(1f)) { Display(if (savingThrow) "$title — спасбросок" else title, 19f) }
            Text("Итого ", color = Share.colors.secondary, fontSize = 12.sp)
            Text(if (current?.valid == true && !changed) total ?: "…" else "—", fontWeight = FontWeight.Bold)
            ShareIconButton(close) { Icon(painterResource(Res.drawable.lucide_x), "Закрыть", Modifier.size(18.dp)) }
        },
        actions = if (patches.isEmpty()) null else ({
            ShareTextButton(close) { Text("Отмена") }
            ShareButton({ editor.apply(patches, close) }, enabled = editor.enabled) {
                Text("Сохранить")
            }
        }),
    ) {
        if (changed) ShareHint("Характеристика изменилась. Откройте её заново.")
        else if (current == null) ShareHint("У поля другой формат. Проверьте данные листа.")
        else {
            if (section == StatSection.Ability) {
                val active = derived.metrics.stats.getValue(id)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Основное значение", Modifier.weight(1f), fontSize = 13.sp, color = Share.colors.secondary)
                    val value = current.score.base.toIntOrNull()
                    fun setBase(base: String) { draft = current.edit(score = current.score.base(base)) }
                    Row(Modifier.clip(MaterialTheme.shapes.small).background(Share.colors.raised),
                        verticalAlignment = Alignment.CenterVertically) {
                        ShareIconButton({ setBase(((value ?: 10) - 1).toString()) }, enabled = value != null && value > 1) {
                            Text("−")
                        }
                        ShareField(current.score.base, { if (it.length <= 2 && it.all(Char::isDigit)) setBase(it) },
                            Modifier.width(64.dp), singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        ShareIconButton({ setBase(((value ?: 10) + 1).toString()) }, enabled = value != null && value < 30) {
                            Text("+")
                        }
                    }
                }
                if (active.bonus != 0) ShareValueRow("От состояний", signed(active.bonus))
                if (active.minimum > 0) ShareValueRow("Минимум", active.minimum.toString())
            } else {
                if (skill != null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Переименовать навык", Modifier.width(108.dp), fontSize = 13.sp,
                        lineHeight = 16.sp, color = Share.colors.secondary)
                    ShareField(current.title, { draft = current.edit(title = it.take(180)) },
                        Modifier.weight(1f), singleLine = true, placeholder = { Text("Название навыка", fontSize = 13.sp) })
                }
                val ctx = RuleContext(kind = if (savingThrow) "saving_throw" else "skill_check", ability = index + 1L, skill = skill?.toLongOrNull())
                val sources = derived.rules(if (savingThrow) "save_proficiency" else "skill_proficiency", ctx)
                Text("ВЛАДЕНИЕ", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Share.colors.muted)
                if (savingThrow) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    ShareSwitch(current.rank == 1 || sources.isNotEmpty(), {
                        draft = current.edit(rank = if (it) 1 else 0)
                    }, enabled = sources.isEmpty())
                    Text("Владение спасброском", Modifier.padding(start = 8.dp), fontSize = 13.sp)
                } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    for ((rank, label) in listOf("Без владения","Владение","Компетентность").withIndex()) {
                        val color = if (current.rank == rank) Share.colors.accent else androidx.compose.ui.graphics.Color.Transparent
                        Column(Modifier.weight(1f).clip(MaterialTheme.shapes.small).background(color)
                            .clickable { draft = current.edit(rank = rank) }.padding(vertical = 7.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            if (rank == 0) Spacer(Modifier.height(20.dp))
                            else Icon(painterResource(if (rank == 1) Res.drawable.lucide_circle_check else Res.drawable.lucide_gem),
                                null, Modifier.size(20.dp))
                            Text(label, fontSize = 10.sp, lineHeight = 14.sp)
                        }
                    }
                }
                if (sources.isNotEmpty()) ShareHint("Источник · " + sources.map { it.sourceLabel }.distinct().joinToString())
            }
            Text("БОНУСЫ", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Share.colors.muted)
            BonusFields(current.score, false, compact = true) { draft = current.edit(score = it) }
            if (!current.valid) Text("Проверьте значения. База должна быть от 1 до 30.", color = Share.colors.danger)
            if (current.removable) ShareTextButton({ removing = true }) { Text("Удалить навык", color = Share.colors.danger) }
        }
    }
}
