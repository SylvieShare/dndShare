package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun NodeLinks(placement:StoryPlacement,edges:List<JsonObject>,rows:List<JsonObject>,source:Long) {
    val names=rows.associate { it.recordId() to it.recordTitle() }
    var editing by remember { mutableStateOf<StoryLink?>(null) }
    ShareHeading("Связи")
    for (edge in edges) {
        val link=StoryLink.read(placement.storage.kind,edge)
        if (source!=link.from && source!=link.to) continue
        ShareValueRow(names[link.from].orEmpty()+(if (link.both) " ↔ " else " → ")+names[link.to].orEmpty(),
            link.label.ifBlank { "Связь" },filled=true,onClick={ editing=link })
    }
    ChooseRow("Новая связь",names.filterKeys { it!=source }.map { it.key.toString() to it.value },emptyList()) {
        editing=StoryLink(null,source,it.toLong())
    }
    editing?.let { LinkActions(it,names,placement) { editing=null } }
}

@Composable
internal fun LinkActions(edge:StoryLink,names:Map<Long,String>,placement:StoryPlacement,close:()->Unit) {
    var edit by remember(edge) { mutableStateOf(edge.id==null) }
    var removing by remember(edge) { mutableStateOf(false) }
    val before=edge.takeIf { it.id!=null }
    val title=names[edge.from].orEmpty()+(if (edge.both) " ↔ " else " → ")+names[edge.to].orEmpty()
    val ready=!placement.blocked
    if (removing) {
        ShareConfirmation("Удалить связь?",title+"\nОбе карточки останутся.","Удалить","Отмена",
            { removing=false },busy=!ready,destructive=true) { placement.link(edge,null,close) }
        return
    }
    if (!edit) {
        ShareActionMenu(close,anchor=ShareMenuAnchor.Pointer,header={ Box(Modifier.padding(8.dp)) { ShareHeading(title) } }) {
            placement.error?.let { ShareHint(it) }
            ShareActionItem(edge.label.ifBlank { "Подпись и направление" },enabled=ready,
                icon={ Icon(painterResource(Res.drawable.lucide_pencil),null) }) { edit=true }
            if (!edge.both) ShareActionItem("Развернуть",enabled=ready,
                icon={ Icon(painterResource(Res.drawable.lucide_refresh_cw),null) }) {
                placement.link(edge,edge.copy(from=edge.to,to=edge.from),close)
            }
            ShareActionItem(if (edge.both) "В одну сторону" else "В обе стороны",enabled=ready,
                icon={ Icon(painterResource(Res.drawable.lucide_arrow_left),null) }) {
                placement.link(edge,edge.copy(both=!edge.both),close)
            }
            ShareActionItem("Удалить связь",danger=true,enabled=ready,
                icon={ Icon(painterResource(Res.drawable.lucide_trash),null) }) { removing=true }
        }
        return
    }
    var draft by remember(edge) { mutableStateOf(edge) }
    fun choices(except:Long)=names.filterKeys { it!=except }.map { it.key.toString() to it.value }
    FormDialog(onDismissRequest={ if (ready) close() },scrollable=true,
        title={ ShareHeading(if (before==null) "Новая связь" else "Изменить связь") },
        text={ Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            placement.error?.let { ShareHint(it) }
            ChooseRow("Откуда",choices(draft.to),listOf(draft.from.toString())) { draft=draft.copy(from=it.toLong()) }
            ChooseRow("Куда",choices(draft.from),listOf(draft.to.toString())) { draft=draft.copy(to=it.toLong()) }
            ShareLabeledField(draft.label,{ draft=draft.copy(label=it.take(240).dropLastWhile { c -> c.isHighSurrogate() }) },
                "Подпись",Modifier.fillMaxWidth(),enabled=ready)
            ShareValueRow("В обе стороны",if (draft.both) "Да" else "Нет",filled=true,
                onClick=if (ready) ({ draft=draft.copy(both=!draft.both) }) else null)
        } },
        dismissButton={ ShareTextButton(close,enabled=ready) { Text("Отмена") } },
        confirmButton={ ShareButton({ placement.link(before,draft.copy(label=draft.label.trim()),close) },
            enabled=ready && (before==null || draft.copy(label=draft.label.trim())!=edge)) { Text("Сохранить") } })
}
