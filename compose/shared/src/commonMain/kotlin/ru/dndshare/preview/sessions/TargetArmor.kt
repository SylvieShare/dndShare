package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

/** Only work with the GM snapshot from save-targets. Never enrich the payload sent back. */
internal fun combatDefenseSheet(target:JsonObject):TargetSheet? {
    val key=sequenceTargetKey(target) ?: return null
    val snapshot=target["snapshot"] as? JsonObject ?: return null
    when (target.text("kind")) {
        "character" -> if (snapshot["values"].objectValue().isEmpty()) return null
        "npc" -> if (snapshot.npcArmorBase()==null) return null
        else -> return null
    }
    return targetSheet(key,snapshot,target.text("kind")=="character","DEX")
}

@Composable
internal fun rememberTargetArmor(view:SessionView,rows:List<JsonObject>,profiles:Map<String,SaveProfile> = emptyMap()):TargetArmor? {
    if (!view.master || view.session.systemName!="DND5e") return null
    val repo=LocalSpace.current.catalogue
    val sheets=remember(rows) { rows.mapNotNull(::combatDefenseSheet).associateBy { it.key } }
    val ids=remember(repo,sheets,profiles) {
        sheets.values.filter { it.key !in profiles }.flatMap { repo.referenceIds(it.sheet.data) }.toSet()
    }
    val library=if (sheets.keys.all { it in profiles }) null else rememberDefenseDefinitions(view,ids)
    return TargetArmor(sheets,profiles,library)
}

internal class TargetArmor(
    private val sheets:Map<String,TargetSheet>,
    private val profiles:Map<String,SaveProfile>,
    private val library:Request<Library>?,
) {
    @Composable
    fun Badge(target:JsonObject) {
        val key=sequenceTargetKey(target)
        val model=sheets[key]
        if (model==null) { ArmorShield(null);return }
        val source=library?.value
        val engine=LocalSheetEngine.current
        val ready=profiles[key]?.derived
        val request=if (ready!=null || source==null) null else rememberRequest(model,source,engine) {
            val derived=DndDerivedValues(model.sheet,source.entries,source.metadata,npcArmorBase=model.npcArmorBase)
            if (derived.missingEffects || !hasEquippedDefinitions(model.sheet,source.entries)) null
            else derived.evaluate(engine)
        }
        val data=ready ?: request?.value
        when {
            data!=null && !data.missingEffects && hasEquippedDefinitions(data.sheet,data.items) -> ArmorShield(data.armor.total)
            library?.failure!=null || request?.failure!=null ->
                ShareTextButton({ library?.retry();request?.retry() }) { Text("Обновить КД") }
            library?.loading==true || request?.loading==true -> ShareSkeleton(Modifier.size(34.dp))
            else -> ArmorShield(null)
        }
    }
}
