package ru.dndshare.preview.sessions

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

/** Only the supplied GM roster projection may be evaluated. Never open or persist a foreign sheet. */
internal fun defenseSheet(view:SessionView,player:JsonObject):CharacterSheet? {
    if (!view.master || player["canOpenSheet"]!=JsonPrimitive(true)) return null
    val session=view.session
    val template=player.text("templateName")
    if (template!="DND5" && (template.isNotBlank() || session.systemName!="DND5e")) return null
    val data=player["data"] as? JsonObject ?: return null
    if (data["values"].objectValue().isEmpty()) return null
    return CharacterSheet("DND5",0,data,player["version"].referenceId() ?: 0L,
        sourceId=session.systemId ?: 0L,sourceVersionId=player["sourceVersionId"].referenceId() ?: session.sourceVersionId,
        sourceVersion=player.text("sourceVersion").ifBlank { session.rulesVersion.orEmpty() })
}

/** A single catalogue read per roster, independent of health, turn and ordering changes. */
@Composable
internal fun rememberDefenseLibrary(view:SessionView,players:List<JsonObject>):Request<Library>? {
    if (!view.master) return null
    val repo=LocalSpace.current.catalogue
    val ids=remember(repo,view.session,players) {
        val sheets=players.mapNotNull { defenseSheet(view,it) }
        if (sheets.isEmpty()) null else sheets.flatMap { repo.referenceIds(it.data) }.toSet()
    } ?: return null
    return rememberDefenseDefinitions(view,ids)
}

@Composable
internal fun rememberDefenseDefinitions(view:SessionView,ids:Set<Long>):Request<Library> {
    val repo=LocalSpace.current.catalogue
    val source=view.session.systemId
    val revision by repo.revision.collectAsState()
    return rememberRequest(repo,view.session.uuid,source,ids,revision) {
        val cache=source?.takeUnless(repo::needsRefresh)?.let { repo.offline(it) }
        if (cache!=null && cache.entries.keys.containsAll(ids)) cache
        else {
            val definitions=repo.sheetItems(ids)
            val metadata=cache?.metadata ?: HandbookMetadata(suggests=repo.suggestions(setOf(3L,15L)))
            Library(metadata,definitions)
        }
    }
}

@Composable
internal fun MemberVitals(view:SessionView,player:JsonObject,rules:Request<RedEncounterRules>?,
                          library:Request<Library>?,confirmed:HealthPools?=null) {
    val sheet=remember(view.master,view.session,player,library) { if (library==null) null else defenseSheet(view,player) }
    val health:@Composable ()->Unit={ MemberHealth(view,player,rules,confirmed) }
    if (sheet==null || library==null) { health();return }
    val hp=sheet.values["hp"].objectValue()
    val current=confirmed?.current ?: hp["current"].number()
    val temporary=confirmed?.temporary ?: hp["temp"].number()
    val scale=LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val inline=current>0 && maxWidth >= (if (temporary>0) 320.dp else 296.dp)*scale
        if (inline) Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { health() }
            DefenseIndicators(sheet,library)
        } else Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.End) {
            health()
            DefenseIndicators(sheet,library)
        }
    }
}

internal fun hasEquippedDefinitions(sheet:CharacterSheet,items:Map<Long,CatalogueItem>):Boolean =
    inventoryInstances(sheet).all { (entry,equipped) ->
        if (!equipped) return@all true
        val id=entry.inventoryReference() ?: return@all true
        val item=items[id] ?: return@all false
        if (item.typeId!=19L || item.data["armor_base"] !is JsonObject) return@all true
        chosenBase(item,entry,MagicEquipmentKind.Armor)?.let { it in items } ?: false
    }

@Composable
private fun DefenseIndicators(sheet:CharacterSheet,library:Request<Library>) {
    val source=library.value
    val engine=LocalSheetEngine.current
    val stats=if (source==null) null else rememberRequest(sheet,source,engine) {
        val model=DndDerivedValues(sheet,source.entries,source.metadata)
        if (model.missingEffects || !hasEquippedDefinitions(sheet,source.entries))
            throw Problem(409,"Нужны данные эффектов и снаряжения.")
        model.evaluate(engine)
    }
    val derived=stats?.value
    if (library.failure!=null || stats?.failure!=null) {
        ShareTextButton({ library.retry();stats?.retry() }) { Text("Обновить КД и навыки") }
        return
    }
    if (derived==null) {
        ShareSkeleton(Modifier.width(144.dp).height(40.dp))
        return
    }
    var expanded by remember { mutableStateOf(false) }
    val passive=derived.passiveChecks()
    val armor=derived.armor
    val label=listOf("Класс доспеха "+armor.total)+passive.map { it.label+" "+it.score.passive }
    Row(Modifier.heightIn(min=40.dp).clip(MaterialTheme.shapes.small)
        .clickable(onClickLabel="Показать расчёт",role=Role.Button) { expanded=true }
        .semantics(mergeDescendants=true) { contentDescription=label.joinToString(", ") }
        .padding(horizontal=3.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(5.dp)) {
        ArmorShield(armor.total)
        for (check in passive) {
            VerticalDivider(Modifier.height(15.dp),color=Share.colors.border)
            DefenseValueIcon(check.score.passive,if (check.skill==10L) Res.drawable.lucide_eye else Res.drawable.lucide_search)
        }
    }
    if (expanded) ActionMenu({expanded=false},title={ShareHeading("КД и пассивные показатели")}) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(5.dp)) {
            ShareValueRow("Класс доспеха",armor.total.toString())
            ArmorBreakdown(derived)
            for ((name,bonus) in armorAdjustments(sheet.values["armor"].objectValue()["bonuses"]))
                ShareValueRow(name,signed(bonus))
            for (check in passive) {
                ShareMenuDivider()
                ShareValueRow(check.label,check.score.passive.toString())
                ShareHint(check.formula)
            }
        }
    }
}

@Composable
private fun DefenseValueIcon(value:Int,icon:DrawableResource) {
    Icon(painterResource(icon),null,Modifier.size(16.dp),tint=Share.colors.secondary)
    Text(value.toString(),fontSize=14.sp,fontWeight=FontWeight.SemiBold,maxLines=1)
}

@Composable
internal fun ArmorShield(value:Int?) {
    val label=value?.toString() ?: "—"
    Box(Modifier.clearAndSetSemantics { contentDescription="Класс доспеха $label" },contentAlignment=Alignment.Center) {
        Icon(painterResource(Res.drawable.lucide_shield),null,Modifier.size(34.dp),tint=Share.colors.secondary)
        Text(label,fontSize=12.sp,fontWeight=FontWeight.Bold,maxLines=1)
    }
}
