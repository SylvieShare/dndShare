package ru.dndshare.preview.characters

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun ConcentrationCard(page:SpellPage,active:JsonObject,request:Request<JsonObject>) {
    val cast=active.text("id")
    var end by remember(page.id,cast) { mutableStateOf(false) }
    val nav=LocalNav.current
    val spellId=active["spellId"].referenceId()
    val spell=page.derived.items[spellId]
    val effects=active["effects"].arrayValue().filterIsInstance<JsonObject>()
    val enabled=page.enabled && !request.loading && request.failure==null && cast.isNotBlank()
    fun reference(id:Long)=nav.go(itemAddress(id,page.sheet.sourceVersionId))
    ShareTile(Modifier.fillMaxWidth(),padding=PaddingValues(12.dp),gap=4.dp) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("КОНЦЕНТРАЦИЯ",Modifier.weight(1f),fontSize=12.sp,color=Share.colors.muted,fontWeight=FontWeight.Bold)
            ShareIconButton(request::retry,enabled=!request.loading && page.enabled) {
                Icon(painterResource(Res.drawable.lucide_refresh_cw),"Обновить эффекты концентрации",Modifier.size(18.dp))
            }
            ShareTextButton({ end=true },enabled=enabled) { Text("Прекратить") }
        }
        val title=active.text("name").ifBlank { spell?.name.orEmpty() }
        Row(Modifier.fillMaxWidth().heightIn(min=40.dp).clickable(enabled=spellId!=null) {
            spellId?.let(::reference)
        },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Artwork(spell?.iconImageUrl,title,Modifier.size(36.dp),handbook=true,fit=true) {
                DisplayGlyph(spell?.svg.orEmpty(),title,Share.colors.highlight,Modifier.size(30.dp)) {
                    Icon(painterResource(Res.drawable.lucide_wand_sparkles),null,Modifier.size(28.dp),tint=Share.colors.highlight)
                }
            }
            Box(Modifier.weight(1f)) { Display(title,21f) }
            if (spellId!=null) ReferenceArrow()
        }
        if (effects.isEmpty()) ShareHint("Связанных эффектов пока нет.")
        else ShareHint("Связанные эффекты")
        for (effect in effects) {
            val target=effect["target"].objectValue()
            val id=effect["effectId"].referenceId()?.takeIf { it>0 }
            Row(Modifier.fillMaxWidth().clickable(enabled=id!=null) { id?.let(::reference) }
                .padding(vertical=5.dp),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                TargetPortrait(target)
                Column(Modifier.weight(1f)) {
                    Text(effect.text("name").ifBlank { "Эффект" },fontWeight=FontWeight.SemiBold,fontSize=14.sp)
                    Text(target.text("name").ifBlank { "Цель" },fontSize=13.sp,color=Share.colors.secondary)
                }
                if (id!=null) ReferenceArrow()
            }
        }
    }
    if (end) ShareDialog(onDismissRequest={ end=false },title={ ShareHeading("Прекратить концентрацию?") },
        text={ Text("Связанные эффекты будут сняты.") },
        confirmButton={ ShareButton({
            end=false
            page.perform { page.api.concentrate(page.id,page.editor.sheet,end=cast) }
        },enabled=enabled) { Text("Прекратить") } },
        dismissButton={ ShareTextButton({ end=false }) { Text("Отмена") } })
}

@Composable
private fun ReferenceArrow() {
    Icon(painterResource(Res.drawable.lucide_chevron_right),"В справочник",Modifier.size(16.dp),tint=Share.colors.muted)
}
