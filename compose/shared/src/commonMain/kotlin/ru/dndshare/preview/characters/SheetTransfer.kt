package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal sealed interface SheetOffer {
    val version: Long
    data class Stack(override val version: Long,val source: String,val uid: String,
                     val name: String,val count: Int,val image: String?): SheetOffer
    data class Coins(override val version: Long,val coin: Coin,val amount: Long): SheetOffer
}

internal class SheetTransfer {
    var current by mutableStateOf<SheetOffer?>(null)
    var recovery by mutableStateOf(false)
    fun offer(value: SheetOffer) { current=value }
    fun close() { current=null; recovery=false }
}

internal val LocalSheetTransfer = compositionLocalOf<SheetTransfer?> { null }

@Composable
internal fun TransferCommand(editor: SheetEditor, source: String, entry: JsonObject, title: String, image: String?, close: () -> Unit) {
    val picker = LocalSheetTransfer.current ?: return
    val uid = entry.text("uid")
    if (!editor.owner || uid.isBlank() || !entry.activeUnit()) return
    SheetCommand("Передать",Res.drawable.lucide_users,editor.enabled && !editor.saved.pending) {
        picker.offer(SheetOffer.Stack(editor.sheet.version,source,uid,title,entry["count"].number(1),image))
        close()
    }
}

@Composable
internal fun rememberSheetTransfer(editor: SheetEditor, room: CharacterSession, refresh: () -> Unit): SheetTransfer {
    val space = LocalSpace.current
    val picker = remember(space,room.uuid,editor.id) { SheetTransfer() }
    val notices = LocalNotices.current
    var applied by remember(picker) { mutableStateOf<JsonObject?>(null) }
    applied?.let { receipt ->
        ShareDialog(onDismissRequest={ applied=null },title={ ShareHeading(receipt.text("itemName")) },
            text={ ApplicationDecision(receipt) },
            confirmButton={ ShareButton({ applied=null }) { Text("Готово") } })
    }
    val task = rememberAction()
    var revision by remember(picker) { mutableIntStateOf(0) }
    val pending = rememberRequest(picker,revision,editor.sheet.version) {
        listOfNotNull(space.exchange.pendingTransfer(room.uuid,editor.id))
    }
    val saved = pending.value?.singleOrNull()
    if (saved!=null && !picker.recovery && picker.current==null) {
        ShareTextButton({ picker.recovery=true }) { Text("Нет подтверждения · "+saved.description) }
    }
    if (picker.current!=null || picker.recovery) key(picker) {
        val offer=picker.current
        val roster=rememberRequest(picker) {
            val view=space.sessions.get(room.uuid)
            if (view.master || view.myCharUuid!=editor.id || view.session.uuid!=room.uuid)
                throw Problem(403,"Участие в сессии изменилось.")
            view
        }
        var recipient by remember(offer) { mutableStateOf("") }
        val view=roster.value
        val targets=view?.applicationRecipients(editor.id).orEmpty()
        val itemsAllowed=view?.allowsApplications("items")==true
        val allowed=editor.enabled && !editor.saved.pending && !task.busy && !pending.loading &&
            pending.failure==null && view!=null && !roster.loading && roster.failure==null
        val valid=offer!=null && offer.version==editor.sheet.version &&
            (offer !is SheetOffer.Stack || itemsAllowed) &&
            (recipient in targets || recipient=="dm" && offer is SheetOffer.Stack)
        fun close() { if (!task.busy) { picker.close(); task.error=null } }
        FormDialog(onDismissRequest=::close,scrollable=true,title={ ShareHeading(if (saved==null) "Передача" else "Проверка отправки") },
            dismissButton={ ShareTextButton(::close,enabled=!task.busy) { Text("Отмена") } },
            confirmButton={
                ShareButton({
                    val session=requireNotNull(view)
                    val target=recipient
                    task.run {
                        try {
                            when {
                                saved!=null -> {
                                    val receipt=space.exchange.retry(session,saved)
                                    if (receipt?.text("purpose")=="use") applied=receipt
                                }
                                offer is SheetOffer.Stack -> space.exchange.give(session,target,offer.version,offer.source,offer.uid,offer.name)
                                offer is SheetOffer.Coins -> space.exchange.coins(session,target,offer.version,offer.coin.id.toLong(),offer.amount)
                            }
                            if (saved==null && offer!=null) {
                                val name=targets[target]?.participantName() ?: "Мастер"
                                val message=when (offer) {
                                    is SheetOffer.Stack -> offer.name+" × "+offer.count+" → "+name
                                    is SheetOffer.Coins -> offer.amount.toString()+" "+offer.coin.title+" → "+name
                                }
                                notices.post(AppNotice(if (offer is SheetOffer.Stack) "Предложение отправлено" else "Монеты переданы",
                                    message,duration=3200))
                            }
                            picker.close()
                            refresh()
                        } finally { revision++ }
                    }
                },enabled=allowed && (saved!=null || valid),busy=task.busy) {
                    Text(if (saved!=null) "Проверить" else "Передать")
                }
            },text={
                Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Feedback(task)
                    if (pending.failure!=null) ShareTextButton(pending::retry) { Text("Проверить очередь") }
                    Loaded(roster) {
                        if (saved!=null) {
                            ShareHeading(saved.description)
                            ShareHint("Повтор использует прежний запрос. Новая передача не создаётся.")
                        } else if (offer==null || offer.version!=editor.sheet.version) {
                            ShareHint("Лист изменился. Откройте передачу заново.")
                        } else if (offer is SheetOffer.Stack && !itemsAllowed) {
                            ShareHint("Мастер отключил передачу предметов.")
                        } else {
                            when (offer) {
                                is SheetOffer.Stack -> Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                    if (offer.image!=null) Artwork(offer.image,offer.name,Modifier.size(42.dp),handbook=true,fit=true)
                                    ShareTitle(offer.name + " × " + offer.count)
                                }
                                is SheetOffer.Coins -> ShareHeading(offer.amount.toString()+" · "+offer.coin.title)
                            }
                            ShareHint(if (offer is SheetOffer.Stack) "Получатель должен принять всю стопку." else "Монеты зачислятся сразу.")
                            Kicker("Получатель")
                            for ((id,player) in targets) key(id) {
                                ShareTile(Modifier.fillMaxWidth(),color=Share.colors.raised,selected=recipient==id,enabled=allowed,onClick={ recipient=id }) {
                                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                                        Artwork(player.participantImage(),player.participantName(),Modifier.size(48.dp),fit=true,character=true)
                                        ShareTitle(player.participantName(),Modifier.weight(1f))
                                        if (recipient==id) Icon(painterResource(Res.drawable.lucide_circle_check),null,tint=Share.colors.highlight)
                                    }
                                }
                            }
                            if (offer is SheetOffer.Stack) ShareTile(Modifier.fillMaxWidth(),color=Share.colors.raised,selected=recipient=="dm",enabled=allowed,
                                onClick={ recipient="dm" }) {
                                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                                    Icon(painterResource(Res.drawable.lucide_book_open),null,Modifier.width(48.dp),tint=Share.colors.highlight)
                                    ShareTitle("Мастер",Modifier.weight(1f))
                                    if (recipient=="dm") Icon(painterResource(Res.drawable.lucide_circle_check),null,tint=Share.colors.highlight)
                                }
                            }
                            else if (targets.isEmpty()) ShareHint("В сессии пока нет других персонажей.")
                        }
                    }
                }
            })
    }
    return picker
}
