package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.rotate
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
private fun TransferDirection(incoming:Boolean) {
    Icon(painterResource(Res.drawable.lucide_arrow_left),if (incoming) "Отправитель" else "Получатель",
        Modifier.size(16.dp).rotate(180f),tint=Share.colors.highlight)
}

/** Names come from the transfer snapshot. A current portrait can supplement a missing snapshot image. */
@Composable
internal fun TransferSummary(row: JsonObject, character: String?, participants: List<JsonObject>,
                             recipientImage: String = "", chronicle: Boolean = false) {
    val incoming = if (character!=null) row.text("recipientCharUuid")==character
        else !chronicle && row["addressedToDm"]==JsonPrimitive(true)
    val prefix = if (incoming) "sender" else "recipient"
    val id = row.text(prefix+"CharUuid")
    val person = participants.firstOrNull { id.isNotBlank() && it.text("charUuid")==id }
    val name = row.text(prefix+"Name").ifBlank { person?.participantName() ?: "Мастер" }
    val url = (if (incoming) row.text("senderImageUrl") else recipientImage).ifBlank {
        person?.participantImage().orEmpty()
    }
    val source = row["source"].objectValue()
    val title = row.text("itemName").ifBlank { source.text("name") }
    val count = (row["count"] ?: row["entry"].objectValue()["count"]).number(1)
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        if (!incoming) TransferDirection(incoming)
        Artwork(url.takeIf(String::isNotBlank),name,Modifier.size(32.dp),fit=true,character=true)
        ShareTitle(name,Modifier.weight(1f,fill=false),fontSize=14.sp,fontWeight=FontWeight.Bold)
        if (incoming) TransferDirection(incoming)
    }
    if (title.isNotBlank()) {
        val item=source["itemId"].referenceId() ?: row["entry"].objectValue().inventoryReference()
        val detail=title+if (count>1) " × $count" else ""
        val nav=LocalNav.current
        if (item!=null && item>0) ShareTextButton({ nav.go(itemAddress(item,null)) }) { Text(detail) }
        else Text(detail,fontWeight=FontWeight.SemiBold)
    }
    if (chronicle) {
        val (label,tint,icon) = when (row.text("status")) {
            "accepted" -> Triple("Приняли",Share.colors.success,Res.drawable.lucide_circle_check)
            "rejected" -> Triple("Отказали",Share.colors.danger,Res.drawable.lucide_x)
            else -> Triple("Ожидает",Share.colors.warning,Res.drawable.lucide_clock_3)
        }
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            Icon(painterResource(icon),null,Modifier.size(16.dp),tint=tint)
            Text(label,color=tint,fontSize=13.sp,fontWeight=FontWeight.SemiBold)
        }
    }
}
