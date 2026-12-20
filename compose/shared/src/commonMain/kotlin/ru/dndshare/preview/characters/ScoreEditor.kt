package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.sylvieshare.ui.*

@Composable
internal fun ScoreEditor(editor:SheetEditor,field:String,label:String,amount:Long?) {
    val raw=editor.sheet.values[field]
    val score=remember(raw) { ScoreDraft.read(raw) }
    var editing by remember(field) { mutableStateOf(false) }
    val clickable=editor.enabled && score!=null
    ShareValueRow(label,amount?.toString() ?: "Проверьте значение",filled=true,
        onClick=if (clickable) ({ editing=true }) else null)
    if (!editing || !editor.owner) return
    val original=remember { raw }
    var draft by remember { mutableStateOf(ScoreDraft.read(original)!!) }
    val total=draft.total
    val changed=original!=raw
    fun close() { editing=false }
    ShareDialog(onDismissRequest=::close,title={ ShareHeading(label) },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding(),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            if (changed) ShareHint("Значение изменилось. Откройте поле заново.")
            else {
                BonusFields(draft,true) { draft=it }
                if (total==null) Text("Введите целые числа.",color=Share.colors.danger)
                else ShareValueRow("Итого",total.toString(),filled=true)
            }
        }
    },confirmButton={ ShareButton({
        editor.checked(::close) {
            require(raw==original)
            listOf(SheetPatch(path=sheetPath("values",field),value=draft.save()))
        }
    },enabled=editor.enabled && !changed && total!=null && draft.save()!=score?.save()) { Text("Сохранить") } },
        dismissButton={ ShareTextButton(::close) { Text("Отмена") } })
}

@Composable
internal fun BonusFields(draft:ScoreDraft,base:Boolean,compact:Boolean=false,update:(ScoreDraft)->Unit) {
    if (base) ShareLabeledField(draft.base,{ update(draft.base(it)) },"Основное значение",Modifier.fillMaxWidth())
    for ((i,bonus) in draft.rows.withIndex()) {
        if (bonus.locked) {
            ShareValueRow(bonus.name.ifBlank { "Бонус" },bonus.amount)
            ShareHint(bonus.origin.ifBlank { "От способности" })
        } else {
            HorizontalDivider(color=Share.colors.border)
            ShareLabeledField(bonus.name,{ name -> update(draft.adjust(i) { edit(name=name) }) },
                "Название бонуса",Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                ShareLabeledField(bonus.amount,{ n -> update(draft.adjust(i) { edit(amount=n) }) },
                    "Поправка",Modifier.weight(1f))
                ShareTextButton({ update(draft.remove(i)) }) { Text("Удалить") }
            }
        }
    }
    if (compact) ShareSecondaryButton({ update(draft.add()) }, Modifier.fillMaxWidth()) { Text("+  Добавить бонус") }
    else ShareSecondaryButton({ update(draft.add()) }) { Text("Добавить бонус") }
}
