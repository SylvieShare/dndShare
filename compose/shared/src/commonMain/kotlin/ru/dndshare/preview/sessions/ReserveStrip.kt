package ru.dndshare.preview.sessions

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.session.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal enum class ReserveArea { Battle, Sidebar, Overlay }

internal class ReserveRename(val area:ReserveArea,val tab:ReserveTab) {
    init { require(tab.id!=DefaultReserve) }
    var value by mutableStateOf(TextFieldValue(tab.name,TextRange(0,tab.name.length)))
        private set
    fun update(next:TextFieldValue) {
        val text=next.text.replace('\n',' ').replace('\r',' ').take(255).dropLastWhile { it.isHighSurrogate() }
        value=if (text==next.text) next else next.copy(text=text)
    }
    fun changed(active:ReserveTab)=active==tab && value.text.isNotBlank() && value.text.trim()!=tab.name
}

@Composable
internal fun ReserveStrip(desk:EncounterSession,reserves:EncounterReserves,area:ReserveArea) {
    val state=desk.state
    val enabled=desk.ready
    val active=reserves.tabs.first { it.id==reserves.resolve(state.home) }
    val draft=state.rename?.takeIf { it.area==area }
    var removal by remember { mutableStateOf<ReserveTab?>(null) }
    if (draft!=null) {
        val stale=active!=draft.tab
        key(draft) {
            ShareInlineRename(draft.value,draft::update,"Название запаса",onSave={
                if (state.rename===draft && enabled && draft.changed(active)) {
                    state.rename=null
                    desk.apply(reserves.rename(active.id,draft.value.text))
                }
            },onCancel={ if (state.rename===draft) state.rename=null },
                saveIcon={ Icon(painterResource(Res.drawable.lucide_circle_check),"Сохранить название") },
                cancelIcon={ Icon(painterResource(Res.drawable.lucide_x),"Отменить переименование") },
                canSave=draft.changed(active),commitEnabled=enabled && !stale)
        }
        if (stale) ShareHint("Вкладка изменилась. Скопируйте нужное название и отмените правку.")
        return
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically) {
            for (tab in reserves.tabs) key(tab.id) {
                val focus=remember { BringIntoViewRequester() }
                val current=tab.id==active.id
                LaunchedEffect(current,tab.name) { if (current) focus.bringIntoView() }
                ShareChip(current,{ state.home=tab.id },Modifier.bringIntoViewRequester(focus).widthIn(max=160.dp)) {
                    Text(tab.name,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
            }
        }
        if (active.id!=DefaultReserve) {
            ShareIconButton({ state.rename=ReserveRename(area,active) },enabled=enabled) {
                Icon(painterResource(Res.drawable.lucide_pencil),"Переименовать запас")
            }
            ShareIconButton({ removal=active },enabled=enabled) {
                Icon(painterResource(Res.drawable.lucide_trash),"Удалить вкладку",tint=Share.colors.muted)
            }
        }
        ShareIconButton({
            val next=reserves.create(reserves.suggestedName())
            desk.apply(next,EncounterReserves(next).tabs.last().id,area)
        },enabled=enabled) {
            Icon(painterResource(Res.drawable.lucide_folder_plus),"Создать запас")
        }
    }
    val original=removal ?: return
    val stale=original!=active
    val close={ removal=null }
    FormDialog(onDismissRequest=close,title={ ShareHeading("Удалить вкладку?") },text={
        if (stale) ShareHint("Вкладка изменилась. Откройте настройки заново.")
        else Text("Все существа из «${original.name}» (${reserves.members(active.id).size}) вернутся в «Запас». Их хиты и положение в бою сохранятся.")
    },confirmButton={
        ShareButton({
            desk.apply(reserves.remove(active.id),DefaultReserve)
            close()
        },enabled=enabled && !stale,destructive=true) { Text("Удалить вкладку") }
    },dismissButton={ ShareTextButton(close) { Text("Отмена") } })
}
