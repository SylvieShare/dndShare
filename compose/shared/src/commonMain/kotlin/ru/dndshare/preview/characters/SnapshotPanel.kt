package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

/** Only render text. A saved value can contain markup or a link to a private file. */
internal fun snapshotDifferences(current:JsonObject,snapshot:JsonObject):List<FieldChange> {
    val result=mutableListOf<FieldChange>()
    fun visit(path:List<JsonElement>,left:JsonElement?,right:JsonElement?) {
        if (result.size>=101 || left==right) return
        if (path.size<10 && (left is JsonObject || left==null) && (right is JsonObject || right==null) &&
            (left.objectValue().isNotEmpty() || right.objectValue().isNotEmpty())) {
            for (key in left.objectValue().keys+right.objectValue().keys) {
                if (result.size>=101) break
                visit(path+JsonPrimitive(key),left.objectValue()[key],right.objectValue()[key])
            }
        } else if (path.size<10 && (left is JsonArray || left==null) && (right is JsonArray || right==null) &&
            (left.arrayValue().isNotEmpty() || right.arrayValue().isNotEmpty())) {
            for (i in 0 until maxOf(left.arrayValue().size,right.arrayValue().size)) {
                if (result.size>=101) break
                visit(path+JsonPrimitive("№${i+1}"),left.arrayValue().getOrNull(i),right.arrayValue().getOrNull(i))
            }
        } else result+=FieldChange(changePath(path),left,right,"set")
    }
    visit(emptyList(),current,snapshot)
    return result
}

@Composable
private fun ComparisonValue(label:String,value:JsonElement?) {
    val display=remember(value) { historyValue(value) }
    var expanded by remember(value) { mutableStateOf(false) }
    ShareHint(label)
    SelectionContainer { Text(if (expanded || display.length<=360) display else display.take(360)+"…") }
    if (display.length>360) ShareTextButton({expanded=!expanded}) {
        Text(if (expanded) "Свернуть" else "Показать полностью")
    }
}

@Composable
internal fun SnapshotPanel(editor:SheetEditor,refreshSheet:()->Unit,close:()->Unit) {
    val service=LocalSpace.current.snapshots
    val nav=LocalNav.current
    val request=rememberRequest(service,editor.id,editor.saved,retainOnFailure=false) {
        service.list(editor.id,editor.saved)
    }
    val action=rememberAction()
    var selected by remember(request.value) { mutableStateOf<LocalSheetVersion?>(null) }
    var confirming by remember(selected) { mutableStateOf(false) }
    val row=selected
    val stale=row==null && request.failureStatus==409
    fun back() {
        if (action.busy) return
        action.error=null
        if (row==null) close() else selected=null
    }
    FormDialog(onDismissRequest=::back,title={ ShareHeading(row?.title ?: "Снимки на устройстве") },
        dismissButton={ShareTextButton(::back,enabled=!action.busy) { Text(if (row==null) "Закрыть" else "Назад") }},
        confirmButton={
            when {
                stale -> ShareButton({close();refreshSheet()},enabled=!request.loading && !action.busy) { Text("Обновить лист") }
                row==null -> if (request.failure==null) {
                    ShareTextButton({action.error=null;request.retry()},enabled=!request.loading) { Text("Обновить") }
                }
                row.copyId!=null -> ShareButton({close();nav.go("/char/"+row.copyId)}) { Text("Открыть копию") }
                row.unconfirmed -> ShareButton({confirming=true},enabled=editor.enabled,busy=action.busy) { Text("Повторить") }
                !row.matches -> ShareButton({confirming=true},enabled=editor.enabled && !request.loading,busy=action.busy) {
                    Text("Создать копию")
                }
            }
        },
        text={
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                if (request.failure==null && !request.loading) Feedback(action)
                if (stale) {
                    ShareHint(request.failure.orEmpty())
                } else if (row==null) Loaded(request) { result ->
                    if (result.rows.isEmpty()) ShareHint("Здесь пока нет снимков этого персонажа.")
                    else ShareHint("Сравните данные с текущим листом. Восстановление создаёт отдельного персонажа.")
                    result.warning?.let { ShareHint(it) }
                    for (legacy in listOf(true,false)) {
                        val group=result.rows.filter { it.legacy==legacy }
                        if (group.isEmpty()) continue
                        Kicker(if (legacy) "Прежний сайт" else "Последние правки на устройстве")
                        for (item in group) ShareTile(Modifier.fillMaxWidth(),color=Share.colors.raised,onClick={selected=item}) {
                            ShareValueRow(item.title,when {
                                item.copyId!=null -> "Копия создана"
                                item.unconfirmed -> "Нет подтверждения"
                                item.matches -> "Совпадает"
                                else -> "Сравнить"
                            })
                            ShareHint(editor.sheet.copy(data=item.document).name)
                        }
                    }
                } else key(row) {
                    if (row.unconfirmed) {
                        ShareHint("Сервер не подтвердил создание копии. Проверьте список персонажей.")
                        ShareTextButton({close();nav.go("/chars")}) { Text("К персонажам") }
                    }
                    if (row.matches) ShareHint("Снимок совпадает с текущим листом.")
                    else {
                        val changes=remember(row) { snapshotDifferences(editor.saved.sheet.data,row.document) }
                        var limit by remember { mutableIntStateOf(8) }
                        ShareHint(if (changes.size>100) "Показаны первые 100 отличий" else "Отличий · ${changes.size}")
                        for (field in changes.take(limit)) ShareTile(Modifier.fillMaxWidth(),color=Share.colors.raised) {
                            Text(field.title,style=MaterialTheme.typography.titleSmall)
                            ComparisonValue("Сейчас",field.before)
                            ComparisonValue("В снимке",field.after)
                        }
                        if (limit<minOf(changes.size,100)) ShareTextButton({limit=minOf(100,limit+8)}) { Text("Ещё отличия") }
                    }
                }
            }
        })
    if (confirming && row!=null) ShareDialog(onDismissRequest={confirming=false},
        title={ShareHeading(if (row.unconfirmed) "Создать копию повторно?" else "Создать отдельного персонажа?")},
        text={Text(if (row.unconfirmed) "Отправим прежний запрос. Если копия уже создана, сервер вернёт её без повторного создания."
            else "Копия получит все данные снимка и текущую редакцию листа. Исходный лист не изменится. Доступ по ссылке и участие в сессии не переносятся.")},
        dismissButton={ShareTextButton({confirming=false}) { Text("Отмена") }},
        confirmButton={ShareButton({
            confirming=false
            action.run {
                try {
                    val id=service.copy(row,retryConfirmed=row.unconfirmed)
                    close()
                    nav.go("/char/$id")
                } catch (e:Problem) {
                    request.retry()
                    throw e
                }
            }
        },enabled=editor.enabled && !action.busy){Text("Создать копию")}})
}
