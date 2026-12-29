package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*
import ru.dndshare.resources.*

@Composable
internal fun ItemUseButton(
    editor:SheetEditor,derived:DndDerivedValues,source:String,entry:JsonObject,close:()->Unit,
) {
    val item=derived.items[entry.inventoryReference()] ?: return
    if (!editor.owner || item.data["usable"] !is JsonObject || !entry.activeUnit()) return
    val space=LocalSpace.current
    val uid=entry.text("uid")
    var open by remember(uid,item.id) { mutableStateOf(false) }
    val action=rememberAction()
    SheetCommand("Использовать на…", Res.drawable.lucide_crosshair,
        editor.enabled && !editor.saved.pending && !action.busy, dismiss = false) { open = true }
    if (!open) return
    val id=editor.id
    val options=rememberRequest(id,source,uid,item.id) {
        val fresh=space.catalogue.itemsByIds(setOf(item.id))[item.id] ?: throw Problem(404,"Предмет не найден в справочнике.")
        try { editor.sheet.usableItem(source,uid,fresh) }
        catch (e:IllegalArgumentException) { throw Problem(400,e.message ?: "Проверьте предмет.") }
    }
    val party = rememberApplicationParty(editor)
    val view = party.view
    val allowed = view?.allowsApplications("potions") == true
    val recipients=buildList {
        add("self" to "На себя")
        if (allowed) {
            add("dm" to "Мастер выберет цель")
            view.applicationRecipients(id).forEach { (uuid, row) -> add(uuid to row.participantName()) }
        }
    }
    var target by remember { mutableStateOf("self") }
    var targetRoom by remember { mutableStateOf<String?>(null) }
    val plan=options.value
    var choice by remember(plan) { mutableStateOf(plan?.options?.singleOrNull()?.key.orEmpty()) }
    val ready=plan!=null && (plan.options.isEmpty() || plan.options.any { it.key==choice })
    val available=target=="self" || (targetRoom==party.selected?.uuid && recipients.any { it.first==target })
    fun dismiss() {
        if (!action.busy) {
            open=false
            if (editor.rolls.applying) close()
        }
    }
    ShareDialog(onDismissRequest=::dismiss,title={ ShareHeading(item.name) },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Loaded(options) { current ->
                ShareHint((if (item.isPotion()) "Дозы · 1 из " else "Расход · 1 из ")+current.count)
                if (current.options.isNotEmpty()) {
                    Kicker("Вариант применения")
                    for (option in current.options) ShareTile(Modifier.fillMaxWidth(),selected=option.key==choice,
                        enabled=!action.busy,onClick={ choice=option.key },padding=PaddingValues(10.dp)) { Text(option.name) }
                }
                if (ready) ApplicationSummary(current.chosen(choice))
                ApplicationSessionChoice(party, action.busy)
                Kicker("Кому")
                for ((key,name) in recipients) {
                    val person=view?.participants?.firstOrNull { it.text("charUuid")==key }
                    ShareValueRow(name,if (available && key==target) "Выбрано" else "Выбрать",
                        filled=available && key==target,onClick=if (action.busy) null else ({
                            target=key
                            targetRoom=party.selected?.uuid
                        }),
                        trailing=if (person==null) null else ({ CharacterFace(person.participantImage(),name,Modifier.size(28.dp)) }))
                }
                if (view!=null && !allowed) ShareHint("Мастер отключил применение предметов на других участников.")
                if (!available) ShareHint("Сессия или получатель изменились. Выберите цель заново.")
                else if (target!="self") ShareHint("Одна доза будет зарезервирована до решения. При отказе она вернётся в инвентарь.")
            }
            Feedback(action)
            if (editor.rolls.applying && !action.busy) ShareHint("Закройте окно и получите результат в листе.")
        }
    },confirmButton={
        ShareButton({
            val active=requireNotNull(plan)
            val key=choice
            val who=target.takeUnless { it=="self" }
            editor.applyToSheet(space.applications,action,{ open=false;close() }) {
                space.applications.item(id,editor.sheet,active,key,view.takeIf { who!=null },who)
            }
        },enabled=ready && available && editor.enabled && !editor.saved.pending,busy=action.busy) {
            Text(if (target=="self") "Применить" else "Отправить запрос")
        }
    },dismissButton={ ShareTextButton(::dismiss,enabled=!action.busy) { Text("Закрыть") } })
}
