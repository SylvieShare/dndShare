package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.explanation
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

/** The draft id stays compatible with existing flat fields. A missing RED
 * lifepath can be initialized without replacing a populated biography. */
internal data class PersonalField(val name:String,val parent:String?=null) {
    val draftKey=if (parent==null) name else "$parent-$name"
    fun value(values:JsonObject):JsonElement? {
        if (parent==null) return values[name]
        val container=values[parent]
        return if (container is JsonObject) container[name] else container
    }

    fun editable(values:JsonObject):Boolean {
        if (parent!=null && values[parent]!=null && values[parent]!=JsonNull && values[parent] !is JsonObject) return false
        val current=value(values)
        return current==null || current==JsonNull || current is JsonPrimitive && current.isString
    }

    fun patch(values:JsonObject,original:String,next:String):SheetPatch {
        require(editable(values) && (value(values) as? JsonPrimitive)?.contentOrNull.orEmpty()==original) { "Поле уже изменилось." }
        val text=JsonPrimitive(next)
        return when {
            parent==null -> SheetPatch(path=sheetPath("values",name),value=text)
            values[parent] is JsonObject -> SheetPatch(path=sheetPath("values",parent,name),value=text)
            else -> SheetPatch(path=sheetPath("values",parent),value=buildJsonObject { put(name,text) })
        }
    }
}

private fun content(value:String,panel:String?=null)=buildJsonObject {
    put("content",value)
    if (panel!=null) put("panel",panel)
}

@Composable
internal fun PersonalDraftBadge(editor:SheetEditor,field:String,current:String) {
    val forms=LocalSpace.current.formDrafts
    val hasDraft by produceState(false,forms,editor.id,field,current) {
        try {
            value=forms.personal(editor.id,editor.sheet.userId,field)?.hasChanges(content(current))==true
        } catch (e:Exception) {
            e.explanation()
        }
    }
    if (hasDraft) Text("Черновик",Modifier.padding(end=6.dp),
        style=androidx.compose.material3.MaterialTheme.typography.labelSmall,color=Share.colors.highlight)
}

/** Only confirmed changes enter the sheet queue. A form draft belongs to one
 * owner and field, so unrelated sheet updates do not invalidate the edit. */
@Composable
internal fun PersonalTextEditor(
    editor:SheetEditor,target:PersonalField,title:String,before:String,current:String,editable:Boolean,
    reading:@Composable ()->Unit,close:()->Unit,
) {
    val forms=LocalSpace.current.formDrafts
    val field=target.draftKey
    var generation by remember(editor.id,field) { mutableIntStateOf(0) }
    val slot=remember(forms,editor.id,field,editor.owner,editor.sheet.userId,generation) {
        if (editor.owner) forms.personal(editor.id,editor.sheet.userId,field) else null
    }
    // A remounted owner editor compares the stored base with the newly loaded field.
    var original by remember(slot,editor.id,field) { mutableStateOf(if (slot==null) before else current) }
    var draft by remember(slot,editor.id,field) { mutableStateOf(original) }
    val panel=remember(slot,editor.id,field) { RichPanelDraft() }
    val recovery=rememberRecovery(slot,content(original),{ content(draft,panel.html) },close,reviewConflict=false) {
        draft=it.text("content")
        panel.html=it["panel"]?.jsonPrimitive?.contentOrNull
    }
    val scope=rememberCoroutineScope()
    var finishing by remember(slot) { mutableStateOf(false) }
    fun finish() {
        if (finishing) return
        finishing=true
        scope.launch(start=CoroutineStart.UNDISPATCHED) {
            recovery.finish()
            close()
        }
    }
    val conflict=recovery.conflict
    if (finishing || !recovery.ready && conflict==null) {
        reading()
        return
    }
    if (conflict!=null || original!=current) {
        reading()
        val fields=conflict?.draft ?: content(draft,panel.html)
        val mine=fields["panel"]?.jsonPrimitive?.contentOrNull ?: fields.text("content")
        val action=rememberAction()
        PersonalConflict(title,mine,current,close,::finish,action,slot?.hasPreviousDraft==true) {
            action.run {
                slot?.rebase(content(current),fields)
                if (slot==null) original=current else generation++
            }
        }
        return
    }
    recovery.Notice()
    if (slot?.hasPreviousDraft==true) PreviousDraftHint()
    DescriptionField(draft,title,enabled=editable,panel=panel) { draft=it }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
        ShareTextButton(::finish) { Text("Отмена") }
        ShareButton({
            editor.checked(::finish) {
                listOf(target.patch(editor.sheet.values,original,draft))
            }
        },enabled=editable && draft!=original) { Text("Готово") }
    }
}

@Composable
private fun PreviousDraftHint() {
    ShareHint("Есть ещё один черновик из прежней версии. После сохранения или отмены этой правки откройте поле ещё раз.")
}

@Composable
internal fun PersonalConflict(
    title:String,mine:String,current:String,close:()->Unit,discard:()->Unit,action:Action,hasPrevious:Boolean,rich:Boolean=true,resume:()->Unit,
) {
    var confirm by remember { mutableStateOf(false) }
    FormDialog(onDismissRequest={ if (!action.busy) close() },scrollable=true,
        title={ ShareHeading(title) },text={
            Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                ShareHint("Поле изменилось. Продолжите редактирование черновика или оставьте текст листа. Запись произойдёт только после нажатия «Готово».")
                if (hasPrevious) PreviousDraftHint()
                SelectionContainer {
                    Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                        for ((label,value) in listOf("Черновик" to mine,"В листе" to current)) {
                            ShareTile(Modifier.fillMaxWidth(),color=Share.colors.raised) {
                                ShareTitle(label)
                                if (value.isBlank()) ShareHint("Пусто") else if (rich) RichDescription(value) else Text(value)
                            }
                        }
                    }
                }
                Feedback(action)
                ShareTextButton({ confirm=true },enabled=!action.busy) { Text("Удалить черновик",color=Share.colors.danger) }
            }
        },dismissButton={ ShareTextButton(close,enabled=!action.busy) { Text("Закрыть") } },
        confirmButton={ ShareButton(resume,enabled=!action.busy) { Text("Продолжить правку") } })
    if (confirm) ShareDialog(onDismissRequest={ confirm=false },title={ ShareHeading("Удалить черновик?") },
        text={ Text("В листе останется текущая запись.") },
        confirmButton={ ShareButton(discard,destructive=true) { Text("Удалить") } },
        dismissButton={ ShareTextButton({ confirm=false }) { Text("Отмена") } })
}
