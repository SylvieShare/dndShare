package ru.dndshare.preview.sessions

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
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
                             edition: Long?, records: Map<Long,CatalogueItem> = emptyMap(),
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
        val entry = row["entry"].objectValue()
        val id = (entry.inventoryReference() ?: source["itemId"].referenceId())?.takeIf { it > 0 }
        val record = records[id]
        val detail = title + if (count > 1) " × $count" else ""
        val description = entry["override"].objectValue().text("desc")
        val canView = id != null || description.isNotBlank()
        var open by remember(row.text("id"), row.text("eventId"), title, id, edition, canView) {
            mutableStateOf(false)
        }
        val click = if (canView) Modifier.clip(MaterialTheme.shapes.small)
            .clickable(role=Role.Button, onClickLabel="Описание предмета") { open = true } else Modifier
        Row(Modifier.fillMaxWidth().then(click).heightIn(min = 40.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (record?.iconImageUrl != null) {
                Artwork(record.iconImageUrl, title, Modifier.size(28.dp), handbook=true, fit=true)
            } else Icon(painterResource(Res.drawable.lucide_box), null, Modifier.size(22.dp), tint=Share.colors.secondary)
            ShareTitle(detail, Modifier.weight(1f), fontSize=14.sp, fontWeight=FontWeight.SemiBold)
            if (canView) Icon(painterResource(Res.drawable.lucide_chevron_right), null, Modifier.size(16.dp),
                tint=Share.colors.secondary)
        }
        if (open && canView) TransferItemDetails(title, entry, id, edition, record) { open = false }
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

@Composable
internal fun TransferItemDetails(
    title: String, entry: JsonObject, id: Long?, edition: Long?, known: CatalogueItem?, close: () -> Unit,
) {
    val space = LocalSpace.current
    val nav = LocalNav.current
    val request = if (id != null && known == null) rememberRequest(space, id) { space.catalogue.itemsByIds(setOf(id)) }
        else null
    val item = known ?: request?.value?.get(id)
    val description = entry["override"].objectValue().text("desc").ifBlank { item?.data?.text("desc").orEmpty() }
    FormDialog(close,scrollable=true,title={ ShareHeading(title) },text={
        when {
            description.isNotBlank() -> RichDescription(description)
            request?.loading == true -> ShareHint("Загружаем описание…")
            request?.failure != null -> Column {
                ShareHint(request.failure.orEmpty())
                ShareTextButton(request::retry) { Text("Повторить") }
            }
            else -> ShareHint("Нет описания.")
        }
    },confirmButton={
        if (id != null) ShareTextButton({ close(); nav.go(itemAddress(id,edition)) }) { Text("В справочник") }
    },dismissButton={ ShareTextButton(close) { Text("Закрыть") } })
}

@Composable
internal fun TransferDecisionButtons(
    accept: () -> Unit, reject: () -> Unit, enabled: Boolean, acceptLabel: String = "Принять",
) {
    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp), verticalArrangement=Arrangement.spacedBy(4.dp)) {
        ShareButton(accept, enabled=enabled) { Text(acceptLabel) }
        ShareTextButton(reject, enabled=enabled) { Text("Отклонить") }
    }
}
