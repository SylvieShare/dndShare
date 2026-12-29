package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

private fun note(text:String)=buildJsonObject { put("content",text) }

/** Notes are plain text. A role rank, record or specialty edit must not reset a pending note. */
@Composable
internal fun RedRoleNotes(actor:RedPlay,editor:SheetEditor,role:JsonObject) {
    val current=role.text("notes")
    val forms=LocalSpace.current.formDrafts
    val uid=role.text("uid")
    val type=role.text("key")
    if (!editor.owner || uid.isBlank() || type.isBlank()) {
        if (current.isNotBlank()) Text(current)
        return
    }
    var generation by remember(forms,editor.id,uid,type) { mutableIntStateOf(0) }
    val slot=remember(forms,editor.id,uid,type,current,generation) {
        forms.roleNotes(editor.id,editor.sheet.userId,type,uid)
    }
    var draft by remember(slot) { mutableStateOf(current) }
    var comparing by remember(slot) { mutableStateOf(false) }
    var finishing by remember(slot) { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    val recovery=rememberRecovery(slot,note(current),{ note(draft) },{ comparing=false },reviewConflict=false) {
        draft=it.text("content")
    }
    fun finish() {
        if (finishing) return
        finishing=true
        scope.launch(start=CoroutineStart.UNDISPATCHED) {
            recovery.finish()
            generation++
        }
    }
    val conflict=recovery.conflict
    if (conflict!=null) {
        ShareValueRow("Заметки роли","Сравнить черновик",filled=true,onClick={comparing=true})
        if (current.isNotBlank()) Text(current)
        if (comparing) {
            val action=rememberAction()
            PersonalConflict("Заметки роли",conflict.draft.text("content"),current,
                {comparing=false},::finish,action,false,rich=false) {
                action.run {
                    requireNotNull(slot).rebase(note(current),conflict.draft)
                    generation++
                }
            }
        }
        return
    }
    recovery.Notice()
    ShareField(draft,{ draft=it },Modifier.fillMaxWidth(),enabled=recovery.ready && !finishing,
        label={ Text("Заметки роли") },minLines=2)
    if (draft!=current) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
        ShareTextButton(::finish,enabled=!finishing && editor.enabled) { Text("Отмена") }
        ShareButton({
            editor.checked(::finish) { actor.updateRole(role,"notes",JsonPrimitive(draft)) }
        },enabled=editor.enabled && recovery.ready && !finishing) { Text("Готово") }
    }
}
