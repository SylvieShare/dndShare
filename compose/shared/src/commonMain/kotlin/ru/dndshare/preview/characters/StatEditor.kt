package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
internal fun StatEditor(editor:SheetEditor,derived:DndDerivedValues,id:String,skill:String?,close:()->Unit) {
    val sheet=editor.sheet
    val heading=statTitles[creationStats.indexOf(id)]
    val title=if (skill==null) heading else derived.checks(id).let {
        it.skills.getOrNull(it.skillKeys.indexOf(skill))?.title ?: "Навык"
    }
    var section by remember { mutableStateOf(if (skill==null) StatSection.Ability else StatSection.Skill) }
    val start=remember { sheet }
    var ability by remember { mutableStateOf(StatDraft.read(start,id,StatSection.Ability)) }
    var save by remember { mutableStateOf(StatDraft.read(start,id,StatSection.Save)) }
    var row by remember { mutableStateOf(skill?.let { StatDraft.read(start,id,StatSection.Skill,it) }) }
    val drafts=if(skill==null) listOfNotNull(ability,save) else listOfNotNull(row)
    val changed=drafts.any { !it.current(sheet) }
    val draft=when (section) {
        StatSection.Ability -> ability
        StatSection.Save -> save
        StatSection.Skill -> row
    }
    fun update(next:StatDraft) {
        when (section) {
            StatSection.Ability -> ability=next
            StatSection.Save -> save=next
            StatSection.Skill -> row=next
        }
    }
    val ready=!changed && drafts.isNotEmpty() && drafts.all { it.valid }
    val patches=if (ready) drafts.flatMap { it.changes(sheet) } else emptyList()
    var removing by remember { mutableStateOf(false) }
    if (removing && draft!=null) {
        ShareDialog(onDismissRequest={ removing=false },title={ ShareHeading("Удалить навык?") },
            text={ Text(title) },confirmButton={ ShareButton({
                editor.checked(close) { draft.changes(sheet,remove=true) }
            },enabled=editor.enabled && !changed) { Text("Удалить") } },
            dismissButton={ ShareTextButton({ removing=false }) { Text("Отмена") } })
        return
    }
    ShareDialog(onDismissRequest=close,title={ ShareHeading(title) },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding(),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            if (skill==null) ScrollTabs(listOf("Характеристика","Спасбросок"),section.ordinal) {
                section=StatSection.entries[it]
            }
            if (changed) ShareHint("Характеристика изменилась. Откройте её заново.")
            else if (draft==null) ShareHint("У поля другой формат. Проверьте данные листа.")
            else {
                val active=derived.metrics.stats.getValue(id)
                if (section==StatSection.Ability) {
                    if (active.bonus!=0) ShareValueRow("От состояний",signed(active.bonus))
                    if (active.minimum>0) ShareValueRow("Минимум",active.minimum.toString())
                } else {
                    if (skill!=null) ShareLabeledField(draft.title,{ update(draft.edit(title=it.take(180))) },
                        "Название навыка",Modifier.fillMaxWidth(),hint="Оставьте пустым для исходного названия")
                    val ctx=RuleContext(kind=if(skill==null)"saving_throw" else "skill_check",
                        ability=creationStats.indexOf(id)+1L,skill=skill?.toLongOrNull())
                    val sources=derived.rules(if(skill==null)"save_proficiency" else "skill_proficiency",ctx)
                    if (sources.isNotEmpty()) ShareHint("Владение от способностей · "+
                        sources.map { it.sourceLabel.ifBlank { "Способность" } }.distinct().joinToString(", "))
                    Text("Владение вручную")
                    if (skill==null) Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        Text(if(draft.rank==1)"Есть" else "Нет",Modifier.weight(1f))
                        ShareSwitch(draft.rank==1,{ update(draft.edit(rank=if(it)1 else 0)) })
                    } else FlowRow(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                        for ((index,name) in listOf("Нет","Владение","Компетентность").withIndex()) {
                            ShareChip(draft.rank==index,{ update(draft.edit(rank=index)) }) { Text(name) }
                        }
                    }
                }
                BonusFields(draft.score,section==StatSection.Ability) { update(draft.edit(score=it)) }
                if (!draft.valid) Text("Проверьте значения. База должна быть от 1 до 30.",color=Share.colors.danger)
                if (draft.removable) ShareTextButton({removing=true}) { Text("Удалить навык",color=Share.colors.danger) }
            }
        }
    },confirmButton={ ShareButton({ editor.checked(close) { drafts.flatMap { it.changes(sheet) } } },
        enabled=editor.enabled && patches.isNotEmpty()) {Text("Сохранить")} },
        dismissButton={ ShareTextButton(close) {Text("Отмена")} })
}
