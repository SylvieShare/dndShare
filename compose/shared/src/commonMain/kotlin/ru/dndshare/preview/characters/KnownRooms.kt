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
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun KnownRooms(actor:RedPlay,editor:SheetEditor,allowed:Boolean,roll:(JsonObject)->Unit) {
    val board=remember(actor) { RedArchitecture(actor.deck) }
    var creating by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf<String?>(null) }
    val current=board.selected?.text("uid")
    val rows=remember(board) { board.nodes.associateBy { it.text("uid") } }
    val supported=editor.enabled && board.canEdit
    SectionHeading("Известная архитектура",board.nodes.size)
    ShareHint("Здесь видны только открытые в партии узлы. Связи определяют, куда можно перейти.")
    if (!board.canEdit) ShareHint("Проверьте идентификаторы узлов. Редактирование схемы временно недоступно.")
    if (editor.owner) ShareSecondaryButton({ creating=true },enabled=supported) { Text("Добавить узел") }
    for (row in board.nodes) {
        val uid=row.text("uid")
        val type=NetRoom.from(row.text("type"))
        val parent=rows[row.text("parentUid")]
        val label=row.text("name").ifBlank { type?.title ?: "Узел" }
        val error=board.moveError(uid)
        ShareTile(Modifier.fillMaxWidth(),selected=uid==current) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(label,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                if (editor.owner && uid!=current && error==null) ShareTextButton({
                    editor.edit { board.move(uid) }
                },enabled=supported) { Text("Перейти") }
            }
            val location=when {
                uid==current -> "Текущий узел"
                parent!=null -> "Связан с «"+parent.text("name")+"»"
                else -> "Вход"
            }
            ShareHint(listOfNotNull(type?.title,location).joinToString(" · "))
            if (error!=null && uid!=current && parent!=null && current==parent.text("uid")) ShareHint(error)
            if (type?.hasRez==true) {
                ShareHint(type.fields.filterKeys { it!="rez" }.map { (key,title) ->
                    title+" "+row[key].number()
                }.joinToString(" · "))
                if (supported) Counter("REZ",row["rez"].number(),0..1000) { next ->
                    editor.edit { board.rez(uid,next) }
                } else ShareValueRow("REZ",row["rez"].number().toString())
            } else if (type!=null) {
                val state=when {
                    row["unlocked"]==JsonPrimitive(true) -> "Открыт"
                    row["identified"]==JsonPrimitive(true) -> "Опознан"
                    row["controlled"]==JsonPrimitive(true) -> "Под контролем"
                    else -> "Не пройден"
                }
                ShareValueRow("DV "+row["dv"].number(8),state)
            }
            if (editor.owner && board.canEdit) {
                FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    for (request in board.actions(uid)) ShareTextButton({ roll(request) },enabled=allowed) {
                        Text(request.text("title").substringBefore(" · "))
                    }
                }
                val hasChildren=board.nodes.any { it.text("parentUid")==uid }
                if (hasChildren) ShareHint("Для удаления сначала удалите дочерние узлы.")
                else ShareTextButton({ remove=uid },enabled=supported) { Text("Удалить узел",color=Share.colors.danger) }
            }
        }
        if (remove==uid) ShareDialog(onDismissRequest={ remove=null },title={ ShareHeading("Удалить узел?") },
            text={ Text(if (uid==current && parent!=null) "Вы вернётесь к «"+parent.text("name")+"»." else label) },
            confirmButton={ ShareButton({ editor.checked({ remove=null }) { board.remove(uid) } },
                enabled=supported,destructive=true) { Text("Удалить") } },
            dismissButton={ ShareTextButton({ remove=null }) { Text("Отмена") } })
    }
    if (creating) RoomDialog(actor,board,editor) { creating=false }
    NetProject(board,editor,allowed,roll)
}

@Composable
private fun RoomDialog(actor:RedPlay,board:RedArchitecture,editor:SheetEditor,close:()->Unit) {
    var draft by remember { mutableStateOf(DiscoveredRoom(parent=board.selected?.text("uid").orEmpty())) }
    val presets=actor.catalogue.values.filter { !it.hidden && it.redKind in setOf("blackIce","demon") }
    ShareDialog(onDismissRequest=close,title={ ShareHeading("Обнаруженный узел") },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            ShareLabeledField(draft.name,{ draft=draft.copy(name=it) },"Название",hint=draft.type.title)
            if (presets.isNotEmpty()) ChooseRow("Из справочника",listOf("" to "Свой узел")+
                presets.map { it.redKey to it.name },listOf(draft.preset)) { key ->
                val item=actor.catalogue[key]
                draft=if (item==null) draft.copy(preset="") else draft.choose(item)
            }
            ChooseRow("Тип",NetRoom.entries.map { it.wire to it.title },listOf(draft.type.wire)) { type ->
                if (type!=draft.type.wire) draft=draft.copy(type=requireNotNull(NetRoom.from(type)),preset="",stats=emptyMap())
            }
            ChooseRow("Связь",listOf("" to "Вход") + board.nodes.map { row ->
                row.text("uid") to row.text("name").ifBlank { "Узел" }
            },listOf(draft.parent)) { draft=draft.copy(parent=it) }
            for ((field,title) in draft.type.fields) {
                Counter(title,draft.field(field),if (field=="dv") 1..30 else 0..100) {
                    draft=draft.copy(stats=draft.stats+(field to it))
                }
            }
        }
    },confirmButton={ ShareButton({ editor.checked(close) { board.add(draft,actor.catalogue) } },
        enabled=editor.enabled) { Text("Добавить узел") } },dismissButton={ ShareTextButton(close) { Text("Отмена") } })
}

@Composable
private fun NetProject(board:RedArchitecture,editor:SheetEditor,allowed:Boolean,roll:(JsonObject)->Unit) {
    val project=board.project
    var editing by remember { mutableStateOf(false) }
    ShareTile(Modifier.fillMaxWidth()) {
        ShareHeading("Вирус")
        project.text("description").takeIf { it.isNotBlank() }?.let { Text(it) }
        ShareValueRow("Подготовлено",board.progress.toString()+" / "+board.cost)
        ShareValueRow("DV ведущего",board.difficulty.toString())
        if (!board.bottom) ShareHint("Проект доступен в нижнем узле архитектуры.")
        if (editor.owner) {
            ShareTextButton({ editing=true },enabled=editor.enabled && board.canEdit) { Text("Параметры проекта") }
            ShareSecondaryButton({ editor.edit { board.invest() } },
                enabled=editor.enabled && board.canInvest && board.canEdit) { Text("Вложить доступные действия") }
            ShareButton({ roll(board.projectRoll()) },enabled=allowed && board.ready && board.canEdit) {
                Text("Разместить вирус")
            }
        }
    }
    if (!editing) return
    var description by remember { mutableStateOf(project.text("description")) }
    var dv by remember { mutableIntStateOf(board.difficulty) }
    var required by remember { mutableStateOf(board.cost.toString()) }
    ShareDialog(onDismissRequest={ editing=false },title={ ShareHeading("Параметры проекта") },text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            ShareField(description,{ description=it },Modifier.fillMaxWidth(),minLines=2,label={ Text("Игровой эффект") })
            ShareLabeledField(required,{ required=it.filter(Char::isDigit).take(4) },"Нужно NET-действий")
            Counter("DV ведущего",dv,1..30) { dv=it }
            if (board.progress>0 && required.toIntOrNull()!=board.cost) ShareHint("Изменение числа действий сбросит подготовку.")
        }
    },confirmButton={ ShareButton({
        editor.checked({ editing=false }) { board.project(description,required.toInt(),dv) }
    },enabled=editor.enabled && (required.toIntOrNull() ?: 0) in 1..1000) { Text("Сохранить") } },
        dismissButton={ ShareTextButton({ editing=false }) { Text("Отмена") } })
}
