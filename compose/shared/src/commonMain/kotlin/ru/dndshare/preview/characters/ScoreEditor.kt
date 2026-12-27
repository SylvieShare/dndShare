package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import ru.dndshare.preview.LocalWindow
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
    if (!editing || !editor.canEdit) return
    val original=remember { raw }
    var draft by remember { mutableStateOf(ScoreDraft.read(original)!!) }
    val total=draft.total
    val changed=original!=raw
    fun close() { editing=false }
    val enabled = editor.enabled && !changed
    ShareEditorPanel(compact = LocalWindow.current == ShareWindow.Phone, close = ::close,
        title = {
            Box(Modifier.weight(1f).padding(vertical = 12.dp)) { ShareHeading(label) }
            ShareEditorTotal("Итого", total?.toString() ?: "—", Share.colors.highlight)
        },
        actions = {
            ShareEditorActions("Отмена", "Сохранить", enabled && total != null && draft.save() != score?.save(), ::close) {
                editor.checked(::close) {
                    require(raw == original)
                    listOf(SheetPatch(path = sheetPath("values",field), value = draft.save()))
                }
            }
        },
    ) {
        if (changed) ShareHint("Значение изменилось. Откройте поле заново.")
        else {
            ShareLabeledField(draft.base, { draft = draft.base(it) }, "Основное значение", Modifier.fillMaxWidth())
            StatBonusFields(draft, enabled) { draft = it }
            if (total == null) Text("Введите целые числа.", color = Share.colors.danger)
        }
    }
}
