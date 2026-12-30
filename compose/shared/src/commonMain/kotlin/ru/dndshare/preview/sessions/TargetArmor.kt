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

/** The combat and reserve lists already have all referenced models, including active effects. */
@Composable
internal fun NpcVitals(view:SessionView,row:JsonObject,models:Request<Map<Long,CatalogueItem>>,open:()->Unit) {
    val items=models.value.orEmpty()
    val item=items[row["itemId"].referenceId()]
    if (!view.master || view.session.systemName !in listOf("DND5e","Cyberpunk")) {
        EncounterHealthBar(row,item,open)
        return
    }
    val red=view.session.systemName=="Cyberpunk"
    val sp=row["override"].objectValue()["redArmor"].objectValue()
    val health:@Composable ()->Unit={ EncounterHealthBar(row,item,open) }
    val indicator:@Composable ()->Unit={
        if (red) {
            if (sp.isNotEmpty()) ShareHint("SP тела "+sp["body"].number()+" · головы "+sp["head"].number())
        } else NpcArmorIndicator(row,item,models)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val hp=row.npcHealth(item)
        val width=when {
            red -> 370.dp
            hp==null || hp.maximum>999 || hp.temporary>99 -> 228.dp
            else -> 170.dp
        } * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
        if (maxWidth<width) Column { health();indicator() }
        else Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { health() }
            indicator()
        }
    }
}

@Composable
private fun NpcArmorIndicator(row:JsonObject,item:CatalogueItem?,models:Request<Map<Long,CatalogueItem>>) {
    val override=row["override"].objectValue()["ac"]
    val effects=row["effectInstances"].arrayValue()
    val snapshot=remember(override,item,effects) {
        buildJsonObject {
            put("combatant",buildJsonObject {
                put("override",buildJsonObject { override?.let { put("ac",it) } })
                put("effectInstances",JsonArray(effects))
            })
            item?.let { put("item",it.data) }
        }
    }
    val base=snapshot.npcArmorBase()
    val engine=LocalSheetEngine.current
    val items=models.value
    val computation=if (base==null || effects.isEmpty() || items==null) null else rememberRequest(snapshot,items,engine) {
        val target=targetSheet("npc",snapshot,false,"DEX")
        val model=DndDerivedValues(target.sheet,items,npcArmorBase=base)
        if (model.missingEffects) throw Problem(409,"Нужны данные эффектов.")
        model.evaluate(engine).armor.total
    }
    when {
        base!=null && effects.isEmpty() -> ArmorShield(base)
        models.failure!=null || computation?.failure!=null ->
            ShareTextButton({ models.retry();computation?.retry() }) { Text("Обновить КД") }
        models.loading || computation?.loading==true -> ShareSkeleton(Modifier.size(34.dp))
        else -> ArmorShield(computation?.value)
    }
}
