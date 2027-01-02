package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.statTitles
import ru.dndshare.client.model.*
import ru.dndshare.client.red.RedDamageKind
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal fun ChronicleSaves.impactHint(key:String,decision:String,damage:Boolean,effect:Boolean):String =
    when (outcome(key,decision)) {
        "success" -> when {
            !damage -> "Успех · без эффекта"
            halfOnSuccess -> "Успех · половина урона"+if (effect) ", без эффекта" else ""
            else -> "Успех · без урона"+if (effect) " и эффекта" else ""
        }
        "failure" -> if (!damage) "Провал" else "Провал · полный урон"+if (effect) " и эффект" else ""
        else -> ""
    }

private data class Picker(val step:ChronicleStep,val single:String?=null,val decision:String="")
private data class Options(val targets:List<JsonObject>,val profiles:Map<String,SaveProfile>,val effects:List<ImpactEffectChoice>)
private fun JsonObject.targets(field:String)=get(field).arrayValue().filterIsInstance<JsonObject>()
private fun JsonObject.targetName()=text("name").ifBlank { text("charUuid").ifBlank { text("npcUid") } }

@Composable
internal fun EventActions(view:SessionView,event:JsonObject,enabled:Boolean,send:(suspend ()->JsonObject)->Unit) {
    val repo=LocalSpace.current.chronicle
    val data=event["data"].objectValue()
    if (data["sequence"] is JsonObject) return
    val owner=repo.master(view,event)
    val save=data["savingThrow"].objectValue()
    val saves=remember(save) { ChronicleSaves(save) }
    val impacts=data.targets("impacts")
    val ability=save["ability"].number()
    val dc=save["dc"].number()
    var picker by remember(event) { mutableStateOf<Picker?>(null) }
    val damage=data["damageRoll"]==JsonPrimitive(true)
    val roll = (data["result"] as? JsonObject)?.takeUnless { redEffectOnly(data) }
    val red=data["red"] as? JsonObject
    val parts=redEventParts(data)
    if (parts.isNotEmpty()) {
        FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            RolledDice(parts,fallbackColor=roll.objectValue().text("color").ifBlank { data.text("color") })
            roll.objectValue().text("total").takeIf(String::isNotBlank)?.let { ShareHeading("= $it") }
        }
    } else roll?.totalLabel()?.takeIf(String::isNotBlank)?.let { ShareHint(it) }
    redEventOutcome(data).takeIf { it.isNotBlank() }?.let { ShareHint(it) }
    if (red!=null) RedSecondaryRolls(red)
    if (data["attackRoll"]==JsonPrimitive(true)) {
        val targets=data.targets("attackTargets")
        if (targets.isNotEmpty()) ShareHint("Цели · "+targets.joinToString { it.targetName() })
        if (owner) ShareTextButton({picker=Picker(ChronicleStep.Targets)},enabled=enabled) { Text("Цели атаки") }
    }
    if (ability in 1..6 && dc in 1..100) {
        Text("${statTitles[ability-1]} · Сл $dc",style=MaterialTheme.typography.titleMedium)
        if (save.text("onSuccess")=="half") ShareHint("При успехе — половина урона")
        save.text("condition").takeIf(String::isNotBlank)?.let { ShareHint(it) }
        if (owner) ShareSecondaryButton({picker=Picker(ChronicleStep.Save)},enabled=enabled) { Text("Бросить") }
        val applied=impacts.associateBy { it.text("key") }
        for (entry in save.targets("results")) {
            val key=entry.text("key")
            val success=entry["success"]==JsonPrimitive(true)
            val label=if(success) "Успех" else "Провал"
            val changed=applied[key]?.let { saves.changedByMaster(it) }==true
            Text(entry["target"].objectValue().targetName()+" · "+label+if (changed) " по броску" else "")
            ShareHint(entry["result"].objectValue().totalLabel())
            if (owner && key !in applied) FlowRow {
                for ((id,label) in listOf("success" to "успех","failure" to "провал"))
                    ShareTextButton({picker=Picker(ChronicleStep.Impact,key,id)},enabled=enabled) { Text("Применить $label") }
            }
        }
    }
    if (owner && damage) when(val kind=redEventDamageKind(data)) {
        RedDamageKind.ManualEffect -> ShareHint("Особый эффект разыгрывается отдельно.")
        else -> ShareSecondaryButton({picker=Picker(ChronicleStep.Impact)},enabled=enabled) {
            Text(if (kind==RedDamageKind.ArmorWear) "Применить износ" else "Применить к целям")
        }
    }
    ImpactList(impacts,saves)
    if (owner) picker?.let { choice ->
        EventTargetDialog(view,event,choice,enabled,send) { picker=null }
    }
}

@Composable
private fun EventTargetDialog(view:SessionView,event:JsonObject,picker:Picker,enabled:Boolean,
                              send:(suspend ()->JsonObject)->Unit,close:()->Unit) {
    val space=LocalSpace.current
    val engine=LocalSheetEngine.current
    val repo=space.chronicle
    val data=event["data"].objectValue()
    val save=data["savingThrow"].objectValue()
    val step=picker.step
    val saves=remember(save) { ChronicleSaves(save) }
    val request=rememberRequest(view.session.uuid,event,picker) {
        val used=when(step) {
            ChronicleStep.Save -> save.targets("results")
            ChronicleStep.Targets -> emptyList()
            ChronicleStep.Impact -> data.targets("impacts")
        }.map { it.text("key") }
        val targets=repo.targets(view,event).filter {
            val key=sequenceTargetKey(it)
            key !in used && (picker.single==null || picker.single==key)
        }
        val profiles=if (step==ChronicleStep.Save && targets.isNotEmpty())
            saveProfiles(targets,save["ability"].number(),space.catalogue,engine) else emptyMap()
        val effects=if (step==ChronicleStep.Impact && picker.decision!="success") repo.effects(event) else emptyList()
        Options(targets,profiles,effects)
    }
    val options=request.value
    var selected by remember(picker) { mutableStateOf(
        if (picker.single!=null) setOf(picker.single)
        else if (step==ChronicleStep.Targets) data.targets("attackTargets").mapNotNull(::sequenceTargetKey).toSet()
        else emptySet()
    ) }
    val chosen=options?.targets.orEmpty().filter { sequenceTargetKey(it) in selected }
    var mode by remember { mutableStateOf("auto") }
    val modes=listOf("auto" to "Автоматически","normal" to "Обычно","advantage" to "Преимущество","disadvantage" to "Помеха")
    val damage=data["damageRoll"]==JsonPrimitive(true)
    var effect by remember(options) { mutableStateOf(if(damage) "" else options?.effects?.firstOrNull()?.key.orEmpty()) }
    val condition=options?.effects?.find { it.key==effect }?.condition.orEmpty()
    var confirm by remember(effect,condition,selected) { mutableStateOf(false) }
    val title=when(step) {
        ChronicleStep.Save -> "Бросить"
        ChronicleStep.Targets -> "Сохранить цели"
        ChronicleStep.Impact -> when {
            picker.decision=="success" -> "Применить успех"
            picker.decision=="failure" -> "Применить провал"
            redEventDamageKind(data)==RedDamageKind.ArmorWear -> "Применить износ"
            else -> "Применить"
        }
    }
    ShareDialog(onDismissRequest=close,title={ ShareHeading(title) },text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Loaded(request) { available ->
                if (step==ChronicleStep.Impact) redEventOutcome(data).takeIf { it.isNotBlank() }?.let { ShareHint(it) }
                if (step==ChronicleStep.Save) ChooseRow("Режим спасброска",modes,listOf(mode)) { mode=it }
                if (available.targets.isEmpty()) ShareHint("Нет доступных целей для этого действия.")
                val armor=rememberTargetArmor(view,available.targets,available.profiles)
                val redOptions=redEventDamageOptions(data)
                val redTargets=rememberRedTargets(view,available.targets,(redOptions["location"] as? JsonPrimitive)?.contentOrNull)
                for (target in available.targets) {
                    val key=requireNotNull(sequenceTargetKey(target))
                    val profile=available.profiles[key]
                    val summary=when {
                        step==ChronicleStep.Impact -> saves.impactHint(key,picker.decision,damage,effect.isNotBlank())
                        profile!=null -> signed(profile.request.bonus)+" · "+modes.first { it.first==profile.mode(mode) }.second
                        else -> ""
                    }
                    ImpactTarget(target, key in selected, summary, armor, redTargets, if (picker.single != null) null else ({
                        selected = if (key in selected) selected-key else selected+key
                    }))
                }
                if (step==ChronicleStep.Impact && available.targets.isNotEmpty()) {
                    if (damage && redOptions.isEmpty()) ShareHint("Урон учитывает защиту и сначала расходует временные хиты.")
                    if (!damage && available.effects.isEmpty() && picker.decision!="success")
                        ShareHint("Для этого источника не настроен эффект.")
                }
                if (available.effects.isNotEmpty()) {
                    val entries=available.effects.map { it.key to it.title }
                    ChooseRow("Эффект",if (damage) listOf("" to "Только урон")+entries else entries,listOf(effect)) { effect=it }
                }
                if (condition.isNotBlank()) {
                    Row(Modifier.fillMaxWidth().toggleable(confirm,role=Role.Checkbox) { confirm=it }
                        .heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        ShareCheckbox(confirm,null)
                        Column(Modifier.weight(1f)) {
                            Text("Условие выполнено")
                            ShareHint(condition)
                        }
                    }
                }
            }
        }
    },confirmButton={
        ShareButton({
            val profiles=options?.profiles.orEmpty()
            val manual=mode
            val key=effect
            close()
            send {
                val plans=profiles.filterKeys { it in selected }.mapValues { it.value.prepare(manual) }
                repo.submit(view,event,step,chosen,plans,key,picker.decision)
            }
        },enabled=enabled && options!=null && !request.loading && request.failure==null &&
            (step!=ChronicleStep.Impact || damage || effect.isNotBlank() || picker.decision=="success") &&
            (chosen.isNotEmpty() || step==ChronicleStep.Targets) && chosen.size<=50 && (condition.isBlank() || confirm)) {
            Text(title+" · "+chosen.size)
        }
    },dismissButton={ ShareTextButton(close) { Text("Отмена") } })
}
