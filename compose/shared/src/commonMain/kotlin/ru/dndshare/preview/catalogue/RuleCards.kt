package ru.dndshare.preview.catalogue

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal fun conditionIllustration(code:String):DrawableResource = when(code) {
    "blinded" -> Res.drawable.condition_blinded
    "charmed" -> Res.drawable.condition_charmed
    "deafened" -> Res.drawable.condition_deafened
    "frightened" -> Res.drawable.condition_frightened
    "grappled" -> Res.drawable.condition_grappled
    "incapacitated" -> Res.drawable.condition_incapacitated
    "invisible" -> Res.drawable.condition_invisible
    "paralyzed" -> Res.drawable.condition_paralyzed
    "petrified" -> Res.drawable.condition_petrified
    "poisoned" -> Res.drawable.condition_poisoned
    "prone" -> Res.drawable.condition_prone
    "restrained" -> Res.drawable.condition_restrained
    "stunned" -> Res.drawable.condition_stunned
    "unconscious" -> Res.drawable.condition_unconscious
    else -> Res.drawable.lucide_activity
}

@Composable
private fun sampleColor(row:JsonObject):Color = when(row.text("color")) {
    "var(--warning)" -> Share.colors.warning
    "var(--danger)" -> Share.colors.danger
    "var(--info)" -> Share.colors.info
    "var(--success)" -> Share.colors.success
    "var(--side-neutral)" -> Share.colors.secondary
    else -> Share.colors.highlight
}

@Composable
private fun SampleGrid(rows:List<JsonObject>,field:String,initial:String,
    cell:@Composable (JsonObject,Color)->Unit, explanation:@Composable (JsonObject,Color)->Unit) {
    var selected by rememberSaveable { mutableStateOf(initial) }
    val current=rows.firstOrNull { it.text(field)==selected } ?: rows.firstOrNull() ?: return
    ShareAdaptiveGrid(rows,minimum=148.dp,maximum=if(field=="code") 5 else 4,
        itemKey={it.text(field)},gap=8.dp) { row ->
        val active=current==row
        val color=sampleColor(row)
        ShareTile(Modifier.fillMaxWidth(),onClick={ selected=row.text(field) },selected=active,
            color=lerp(Share.colors.surface,color,if(active) .15f else .025f),
            padding=PaddingValues(10.dp),gap=5.dp) { cell(row,color) }
    }
    val tint=sampleColor(current)
    ShareTile(Modifier.fillMaxWidth(),color=lerp(Share.colors.surface,tint,.08f),gap=8.dp) {
        explanation(current,tint)
    }
}

@Composable
internal fun SheetExample(rows: List<JsonObject>) {
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Image(painterResource(Res.drawable.character_placeholder),null,Modifier.size(48.dp))
        Column {
            ShareHeading("Лира Вейн")
            ShareHint("Полуэльф · плут 3-го уровня")
        }
    }
    SampleGrid(rows,"key","stealth",cell={ row,tint ->
        val art=when(row.text("key")) {
            "ac" -> Res.drawable.metric_armor
            "speed" -> Res.drawable.metric_speed
            "initiative" -> Res.drawable.metric_initiative
            "proficiency" -> Res.drawable.metric_proficiency
            "weapon" -> Res.drawable.tab_weapon
            else -> null
        }
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            when {
                art!=null -> Image(painterResource(art),null,Modifier.size(27.dp))
                row.text("key")=="hp" -> HealthGem(.75f,tint,false,true)
                else -> Text(row.text("symbol"),color=tint,fontWeight=FontWeight.Bold)
            }
            Text(row.text("value"),color=tint,fontSize=22.sp,fontWeight=FontWeight.Bold)
        }
        ShareTitle(row.text("label"),fontWeight=FontWeight.Bold)
        ShareHint(row.text("detail").ifBlank { " " })
    }) { row,tint ->
        ShareHeading(row.text("title"))
        Text(row.text("text"))
        Text(row.text("formula"),color=tint,fontWeight=FontWeight.Bold)
    }
}

@Composable
internal fun Conditions(rows: List<JsonObject>) {
    SampleGrid(rows,"code","prone",cell={ row,tint ->
        Row(Modifier.fillMaxWidth().heightIn(min=36.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            Icon(painterResource(conditionIllustration(row.text("code"))),null,Modifier.size(24.dp),tint=tint)
            ShareTitle(row.text("name"),fontSize=14.sp,fontWeight=FontWeight.SemiBold)
        }
    }) { row,tint ->
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Icon(painterResource(conditionIllustration(row.text("code"))),null,Modifier.size(36.dp),tint=tint)
            Column { Kicker("Состояние"); ShareHeading(row.text("name")) }
        }
        row["effects"].arrayValue().forEach { Text("•  " + it.jsonPrimitive.content) }
    }
}

@Composable
internal fun RuleFact(icon:DrawableResource,label:String,detail:String,tint:Color=Share.colors.highlight) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Icon(painterResource(icon),null,Modifier.size(36.dp).background(tint.copy(alpha=.12f),
            MaterialTheme.shapes.small).padding(7.dp),tint=tint)
        Column(Modifier.weight(1f)) {
            ShareTitle(label,fontWeight=FontWeight.Bold)
            ShareHint(detail)
        }
    }
}
