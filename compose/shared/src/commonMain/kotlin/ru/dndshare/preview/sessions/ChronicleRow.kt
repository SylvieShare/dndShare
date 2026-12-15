package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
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

@Composable
internal fun ChronicleRow(view:SessionView,event:JsonObject,sequence:@Composable ()->Unit={}) {
    val space=LocalSpace.current
    val repo=space.exchange
    val id=event["id"].referenceId()
    val data=event["data"].objectValue()
    val transfer=event.text("type")=="item_transfer"
    val use=data.text("purpose")=="use"
    val addressed=data["addressedToDm"]==JsonPrimitive(true)
    val master=view.master && event["sessionOwnerUserId"].referenceId()==space.user?.id && space.user!=null
    var completed by remember(view.session.uuid,id) { mutableStateOf<JsonObject?>(null) }
    var choose by remember(view.session.uuid,id) { mutableStateOf(false) }
    val action=rememberAction()
    val current=completed ?: data
    val pending=current.text("status")=="pending"

    fun decide(accept:Boolean,target:JsonObject?=null) {
        if (!master || !pending || id==null || id<=0 || !transfer) return
        action.run {
            val result=if (!accept || use && addressed) repo.resolveApplication(view,id,target)
                else repo.approve(view,id)
            if (result.text("status") !in setOf("accepted","rejected"))
                throw Problem(409,"Обновите хронику, чтобы проверить результат.")
            completed=result
            choose=false
        }
    }

    ShareTile(Modifier.fillMaxWidth()) {
        Text(event.text("actorName").ifBlank { event.text("authorName") })
        ShareHint(event.text("action"))
        if (data.label().isNotBlank()) Text(data.label())
        if (event.text("type")=="chat_message") Text(data.text("message"))
        when {
            transfer && use -> ApplicationDecision(current)
            transfer -> Text(when(current.text("status")) {
                "accepted" -> "Передача принята"
                "rejected" -> "Передача отменена"
                else -> "Ожидает решения · "+data.text("recipientName")
            })
            data["applicationResult"] is JsonObject -> ApplicationSummary(data["applicationResult"].objectValue())
        }
        sequence()
        if (transfer && pending && master && id!=null && id>0) {
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                ShareButton({ if (use && addressed) choose=true else decide(true) },enabled=!action.busy) {
                    Text(if (use && addressed) "Выбрать цель" else "Принять")
                }
                ShareSecondaryButton({ decide(false) },enabled=!action.busy) { Text("Отклонить") }
            }
        }
        if (!choose) Feedback(action)
    }

    if (choose && pending && master) {
        val targets=rememberRequest(view.session.uuid,id) { repo.applicationTargets(view) }
        ShareDialog(onDismissRequest={ if (!action.busy) choose=false },title={ ShareHeading("К кому применить") },text={
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                ShareHint("Выберите персонажа или существо. Применится одна доза или эффект.")
                Feedback(action)
                Loaded(targets) { rows ->
                    if (rows.isEmpty()) ShareHint("Нет доступных целей.")
                    for (target in rows) ShareTile(Modifier.fillMaxWidth(),onClick={ decide(true,target) },
                        enabled=!action.busy,padding=PaddingValues(10.dp)) {
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                            val name=target.text("name")
                            val image=target.text("imageUrl")
                            if (image.isNotBlank()) Artwork(image,name,Modifier.size(42.dp))
                            Column(Modifier.weight(1f)) {
                                val letter=target.text("letter")
                                Text(if (letter.isBlank()) name else letter+" · "+name)
                                val hp=target["hp"].objectValue()
                                val kind=if (target.text("kind")=="npc") "Существо" else "Персонаж"
                                val temp=hp["temp"].number()
                                if (hp.isEmpty()) ShareHint(kind) else ShareHint(kind+" · "+hp.text("current")+
                                    " / "+hp.text("max")+" хитов"+if (temp>0) " + $temp врем." else "")
                            }
                        }
                    }
                }
            }
        },confirmButton={ ShareTextButton({ choose=false },enabled=!action.busy) { Text("Закрыть") } })
    }
}
