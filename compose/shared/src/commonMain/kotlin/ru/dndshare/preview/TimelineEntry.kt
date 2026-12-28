package ru.dndshare.preview

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import kotlin.time.Instant
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun TimelineEntry(type:String,modifier:Modifier=Modifier,content:@Composable ColumnScope.()->Unit) {
    val (icon,tint)=when(type) {
        "dialog","chat_message" -> Res.drawable.lucide_message_circle to Share.colors.highlight
        "dice_roll" -> Res.drawable.lucide_dices to Share.colors.highlight
        "spell_used","spell_slot_changed" -> Res.drawable.lucide_sparkles to Share.colors.highlight
        "hp_changed" -> Res.drawable.lucide_heart to Share.colors.success
        "rps_challenge" -> Res.drawable.rps_rock to Share.colors.warning
        "battle","encounter_started","encounter_ended","encounter_finished","damage_applied" -> Res.drawable.lucide_swords to Share.colors.danger
        "newday" -> Res.drawable.lucide_sunrise to Share.colors.warning
        "quest" -> Res.drawable.lucide_bookmark_check to Share.colors.success
        "header" -> Res.drawable.lucide_book_open to Share.colors.secondary
        "item_transfer" -> Res.drawable.lucide_backpack to Share.colors.warning
        "money_transfer" -> Res.drawable.lucide_coins to Share.colors.warning
        else -> Res.drawable.lucide_scroll_text to Share.colors.highlight
    }
    val border=Share.colors.border
    Row(modifier.fillMaxWidth().drawBehind {
        val x=11.dp.toPx()
        val end=size.height-6.dp.toPx()
        if (end>36.dp.toPx()) {
            drawLine(tint.copy(alpha=.35f),Offset(x,36.dp.toPx()),Offset(x,end),1.dp.toPx())
            drawCircle(tint,2.dp.toPx(),Offset(x,end))
        }
        drawLine(border,Offset(32.dp.toPx(),size.height),Offset(size.width,size.height),1.dp.toPx())
    },horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Icon(painterResource(icon),null,Modifier.padding(top=12.dp).size(22.dp),tint=tint)
        Column(Modifier.weight(1f).padding(bottom=14.dp),verticalArrangement=Arrangement.spacedBy(7.dp),content=content)
    }
}

internal fun journalSourceLabel(row:JsonObject):String {
    val snapshot=row["sourceSnapshot"].objectValue()
    if (snapshot.isEmpty() && row["sourceSceneItemId"].referenceId()==null) return ""
    return listOf("Из сценария",snapshot["scene"].objectValue().text("name"),snapshot["block"].objectValue().text("title"))
        .filter(String::isNotBlank).joinToString(" · ")
}

@Composable
internal fun JournalAudit(row:JsonObject) {
    val source=journalSourceLabel(row)
    val created=row.text("createdAt")
    val changed=row.text("changedAt")
    if (source.isBlank() && created.isBlank() && changed.isBlank() && row.text("authorName").isBlank()) return
    var open by remember { mutableStateOf(false) }
    ShareIconButton({ open=true }) { Icon(painterResource(Res.drawable.lucide_info),"Информация о записи",Modifier.size(17.dp)) }
    if (!open) return
    val media=LocalMedia.current
    fun stamp(value:String)=runCatching { media.localTimestamp(Instant.parse(value).epochSeconds.toDouble()) }
        .getOrDefault("Время неизвестно")
    ActionMenu({ open=false },title={ ShareHeading("История записи") }) {
        Column(Modifier.padding(8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            if (created.isNotBlank() || row.text("authorName").isNotBlank()) {
                Kicker("Создано")
                Text(row.text("authorName").ifBlank { "Автор не сохранён" })
                ShareHint(stamp(created))
            }
            if (changed.isNotBlank() && (changed!=created ||
                    row["changedByUserId"].referenceId()?.let { it!=row["authorUserId"].referenceId() }==true)) {
                Kicker("Изменено")
                Text(row.text("changedByName").ifBlank { "Автор правки не сохранён" })
                ShareHint(stamp(changed))
            }
            if (source.isNotBlank()) ShareHint(source)
        }
    }
}
