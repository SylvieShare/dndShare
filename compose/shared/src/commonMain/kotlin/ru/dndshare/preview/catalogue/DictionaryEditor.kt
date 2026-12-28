package ru.dndshare.preview.catalogue

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*

internal enum class WordAction { Edit, Publish, Delete }

@Composable
internal fun DictionaryEditor(type: Long,word: Suggest?,operation:WordAction,close: () -> Unit,done: (Long?) -> Unit) {
    val space = LocalSpace.current
    val service = space.catalogueEdits
    val source = LocalEdition.current?.sourceId ?: return
    if (!service.signedIn || word != null && !service.canEdit(word)) return
    val action = rememberAction()
    val initial=remember(word) { WordForm(word?.value.orEmpty(),word?.desc.orEmpty(),
        word?.code.orEmpty(),word?.color.orEmpty()) }
    var form by remember(word) { mutableStateOf(initial) }
    val slot=remember(space,source,type,word) {
        space.formDrafts.word(source,type,word?.id,word!=null && word.userId!=space.user?.id)
    }
    val original=remember(initial) { WireJson.encodeToJsonElement(initial).jsonObject }
    val recovery=rememberRecovery(slot,original,{ WireJson.encodeToJsonElement(form).jsonObject },close,
        latestBase=word?.let { before -> suspend {
            val fresh=space.catalogue.dictionary(type).singleOrNull { it.id==before.id }
            if (fresh==null || !service.canEdit(fresh)) throw Problem(403,"Нет доступа к значению.")
            WireJson.encodeToJsonElement(WordForm(fresh.value,fresh.desc.orEmpty(),
                fresh.code.orEmpty(),fresh.color.orEmpty())).jsonObject
        } }) {
        form=WireJson.decodeFromJsonElement<WordForm>(it)
    }
    if (!recovery.ready) return
    val dirty=form!=initial
    val direct=word!=null && operation!=WordAction.Edit && !dirty
    var confirm by remember { mutableStateOf(false) }
    suspend fun complete(id:Long?) { recovery.finish();space.catalogue.refreshAfterEdit(source);done(id) }
    fun save() { action.run { complete(service.word(type,word,form).id) } }
    if (direct) {
        val delete=operation==WordAction.Delete
        ShareDialog(onDismissRequest={if(!action.busy)close()},
            title={ ShareHeading(if(delete) "Удалить значение?" else "Сделать общим?") },
            text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text(word.value)
                if(!delete) ShareHint("Значение станет доступно всем игрокам.")
                Feedback(action)
            }},
            confirmButton={ShareButton({action.run {
                if(delete) {service.delete(word);complete(null)}
                else {service.publish(word);complete(word.id)}
            }},destructive=delete,busy=action.busy) { Text("Подтвердить") }},
            dismissButton={ShareTextButton(close,enabled=!action.busy){Text("Назад")}})
        return
    }
    FormDialog(onDismissRequest={ if (!action.busy) close() },
        title={ ShareHeading(if (word == null) "Новое значение" else "Изменить значение") },text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                recovery.Notice()
                if (operation!=WordAction.Edit && dirty) ShareHint("Есть черновик. Завершите редактирование перед действием.")
                val sample=(word ?: Suggest(0,type,"")).copy(value=form.value.ifBlank { "Новое значение" },
                    code=form.code,color=form.color)
                DictionaryRow(sample,description=false)
                ShareLabeledField(form.value,{ form=form.copy(value=it) },"Значение")
                ShareLabeledField(form.code,{ form=form.copy(code=it) },"Код")
                ShareLabeledField(form.color,{ form=form.copy(color=it) },"Цвет")
                WordColors(form.color) { form=form.copy(color=it) }
                DescriptionField(form.desc,"Описание") { form=form.copy(desc=it) }
                Feedback(action)
            }
        },
        confirmButton={ ShareButton({ if (word != null && word.userId==null) confirm=true else save() },
            enabled = form.value.isNotBlank() && dirty,busy=action.busy) { Text("Сохранить") } },
        dismissButton={ ShareTextButton({ action.run { recovery.finish();close() } },enabled=!action.busy) { Text("Отмена") } })
    if (word != null && confirm) ShareConfirmation("Изменить общий словарь?",word.value,"Подтвердить","Назад",
        {confirm=false},destructive=false) {confirm=false;save()}
}

@Composable
private fun WordColors(selected:String,change:(String)->Unit) {
    val colors=listOf(Share.colors.highlight,Share.colors.success,Share.colors.warning,Share.colors.danger,
        Color(0xff5d9de2),Color(0xff51caba),Color(0xffe994bb))
    FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        for (color in colors) {
            val value="#"+(color.toArgb() and 0xffffff).toString(16).padStart(6,'0')
            ShareIconButton({ change(value) },Modifier.size(38.dp)) {
                Box(Modifier.size(26.dp).background(color,CircleShape).semantics { contentDescription="Цвет $value" },
                    contentAlignment=Alignment.Center) {
                    if (selected.equals(value,true)) Icon(painterResource(Res.drawable.lucide_circle_check),null,
                        Modifier.size(19.dp),tint=Color.Black)
                }
            }
        }
        if (selected.isNotBlank()) ShareIconButton({change("")},Modifier.size(38.dp)) {
            Icon(painterResource(Res.drawable.lucide_x),"Сбросить цвет",Modifier.size(18.dp))
        }
    }
}
