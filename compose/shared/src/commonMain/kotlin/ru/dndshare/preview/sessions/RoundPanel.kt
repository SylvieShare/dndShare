package ru.dndshare.preview.sessions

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
import ru.sylvieshare.ui.*

internal data class RoundState(val prompt:String,val decisions:List<String> = emptyList()) {
    val active get()=decisions.isNotEmpty()
}

internal fun roundState(data:JsonObject,character:String):RoundState {
    val status=data.text("status")
    if (status=="declined") return RoundState("Вызов отклонён")
    if (status=="cancelled") return RoundState("Вызов отозван")
    if (status=="completed") return RoundState("Партия завершена")
    if (character.isBlank() || interactionPeer(data,character)==null) return RoundState("Партия недоступна")
    val mine=data.text("senderCharUuid")==character
    val exit=if(mine) "cancel" else "decline"
    if (status=="pending") return if(mine) RoundState("Вызов отправлен. Дождитесь ответа соперника.",listOf(exit))
        else RoundState("Вас вызвали на игру. Примите приглашение, чтобы выбрать ход.",listOf("accept",exit))
    if (status!="choosing") return RoundState("Состояние партии неизвестно")
    val ready=data[if (mine) "senderReady" else "recipientReady"]==JsonPrimitive(true)
    val other=data[if (mine) "recipientReady" else "senderReady"]==JsonPrimitive(true)
    val prompt=(if (ready) "Ваш ход выбран. " else "Выберите ход. ")+
        if (other) "Соперник уже выбрал." else "Соперник ещё выбирает."
    return RoundState(prompt,(if (ready) emptyList() else roundChoices.keys.toList())+exit)
}

@Composable
internal fun RoundPanel(
    view:SessionView,peer:String,revision:Int,live:LiveSession,enabled:Boolean,
    send:(suspend ()->Unit)->Unit,
) {
    val me=view.myCharUuid ?: return
    val repo=LocalSpace.current.exchange
    var known by remember(view.session.uuid,me,peer) { mutableStateOf<Long?>(null) }
    val rounds=remember(live.events,me,peer) {
        chatHistory(live.events,me,peer).filter { it.text("type")=="rps_challenge" }
    }
    val request=rememberForegroundRequest(repo,view.session.uuid,me,peer,paused=false) {
        repo.round(view,peer,known)
    }
    val signal=Triple(revision,rounds,live.reload)
    var last by remember(request) { mutableStateOf(signal) }
    LaunchedEffect(signal) {
        if (last!=signal) { last=signal;request.retry() }
    }
    Loaded(request) { event ->
        val id=event["id"].referenceId()
        val data=event["data"].objectValue()
        val status=data.text("status")
        val state=roundState(data,me)
        LaunchedEffect(id) { if (id!=null) known=id }
        val canAct=enabled && !request.loading && request.failure==null
        if (id==null || status in setOf("declined","cancelled","completed")) {
            if (status=="completed") RoundResult(event)
            else if (id!=null) ShareHint(state.prompt)
            else ShareHint("Отправьте вызов. Оба игрока выбирают ход после принятия приглашения.")
            ShareButton({ send { repo.message(view,peer,"",challenge=true) } },enabled=canAct) {
                Text(if(id==null) "Отправить вызов" else "Ещё раз")
            }
        } else {
            Text(state.prompt)
            fun decide(code:String) {
                if (code in state.decisions && canAct) send { repo.decide(view,id,code) }
            }
            if ("accept" in state.decisions)
                ShareButton({ decide("accept") },enabled=canAct) { Text("Принять вызов") }
            if ("rock" in state.decisions) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    for ((code,title) in roundChoices) {
                        ShareTile(Modifier.weight(1f),onClick={decide(code)},enabled=canAct,
                            color=Share.colors.raised,padding=PaddingValues(8.dp)) {
                            Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally,
                                verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                Icon(painterResource(roundIcon(code)),null,Modifier.size(42.dp),tint=Share.colors.highlight)
                                ShareTitle(title)
                            }
                        }
                    }
                }
            }
            if ("decline" in state.decisions) ShareSecondaryButton({ decide("decline") },enabled=canAct) {
                Text(if(status=="pending") "Отклонить вызов" else "Отказаться от партии")
            }
            if ("cancel" in state.decisions) ShareSecondaryButton({ decide("cancel") },enabled=canAct) { Text("Отозвать вызов") }
        }
        ShareTextButton(request::retry,enabled=!request.loading) { Text("Обновить") }
    }
}
