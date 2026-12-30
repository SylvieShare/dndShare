package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.RedHealth
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal data class RedTargetSet(val location:String,val rules:Request<RedEncounterRules>?)

internal fun JsonObject.redTargetValues():JsonObject? {
    if (text("kind")!="character") return null
    val values=this["snapshot"].objectValue()["values"] as? JsonObject ?: return null
    return values.takeIf { (it["health"].objectValue()["current"] as? JsonPrimitive)?.intOrNull!=null }
}

@Composable
internal fun rememberRedTargets(view:SessionView,targets:List<JsonObject>,location:String?,
                               existing:Request<RedEncounterRules>?=null):RedTargetSet? {
    if (!view.master || view.session.systemName!="Cyberpunk") return null
    val repo=LocalSpace.current.catalogue
    val rules=existing ?: if (targets.any { it.redTargetValues()?.get("stats") is JsonObject })
        rememberRequest(repo,view.session.uuid) { repo.redEncounterRules() } else null
    return RedTargetSet(if (location=="head") "head" else "body",rules)
}

@Composable
internal fun rememberRedHealth(values:JsonObject,rules:Request<RedEncounterRules>?):Request<RedHealth>? {
    val source=rules?.value ?: return null
    if (values["stats"] !is JsonObject) return null
    val engine=LocalSheetEngine.current
    return rememberRequest(source,values,engine) { source.health(values,engine) }
}

@Composable
internal fun RedParticipantBar(values:JsonObject,rules:Request<RedEncounterRules>?,calculation:Request<RedHealth>?,
                               confirmed:HealthPools?=null,open:(()->Unit)?=null) {
    val health=values["health"].objectValue()
    val current=confirmed?.current ?: health["current"].number()
    val dead=health["dead"]==JsonPrimitive(true)
    val maximum=calculation?.value?.stats?.maximum ?: health["max"].number()
    when {
        confirmed!=null || maximum>0 -> EncounterPools(confirmed ?: HealthPools(current,maximum,0),dead,open) {
            if (!dead && current<=0) Text("Проверка смерти · d10",Modifier.weight(2f),color=Share.colors.secondary)
        }
        else -> Row(verticalAlignment=Alignment.CenterVertically) {
            if (open==null) ShareHint("Здоровье · $current")
            else ShareTextButton(open) { Text("Здоровье · $current") }
            if (rules?.failure!=null || calculation?.failure!=null)
                ShareTextButton({ if (rules?.failure!=null) rules.retry() else calculation?.retry() }) { Text("Повторить") }
        }
    }
}

/** Armor is the remaining SP for the selected zone, before any penetration rule. */
internal fun redTargetSP(target:JsonObject,health:RedHealth?,zone:String):Int? {
    if (target.text("kind")=="npc") {
        val fields=target["snapshot"].objectValue()["combatant"].objectValue()["override"].objectValue()
        return (fields["redArmor"].objectValue()[zone] as? JsonPrimitive)?.intOrNull?.coerceAtLeast(0)
    }
    val actor=health?.actor ?: return null
    if (actor.entries.any { it["equipped"]==JsonPrimitive(true) && it.text("key") !in actor.catalogue }) return null
    return health.armor(zone)
}

@Composable
internal fun RedTargetRow(target:JsonObject,set:RedTargetSet,summary:String,modifier:Modifier) {
    val values=target.redTargetValues()
    val health=values?.let { rememberRedHealth(it,set.rules) }
    val sp=redTargetSP(target,health?.value,set.location)
    Row(modifier,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        TargetPortrait(target,36.dp)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Text(target.text("name").ifBlank { target.text("charUuid").ifBlank { target.text("npcUid") } },
                    Modifier.weight(1f),fontWeight=FontWeight.SemiBold)
                if (sp!=null) ShareHint((if (set.location=="head") "Голова" else "Тело")+" · $sp SP")
            }
            if (summary.isNotBlank()) ShareHint(summary)
            if (values!=null) RedParticipantBar(values,set.rules,health)
            else target["hp"].objectValue().pools()?.let { EncounterPools(it,false,null) }
        }
    }
}
