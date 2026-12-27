package ru.dndshare.preview.catalogue

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.jetbrains.compose.resources.decodeToImageBitmap
import ru.dndshare.client.model.CatalogueItem
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import ru.dndshare.data.*

internal class PendingArt(val bytes: ByteArray?, val preview: ImageBitmap?)

internal val ItemImage.label get() = if (this == ItemImage.Cover) "Обложка" else "Иконка"

@Composable
internal fun ItemArt(item: CatalogueItem?, action: Action, draft: MutableMap<ItemImage, PendingArt>) {
    val picker = LocalPhotos.current ?: return
    ShareHint("До 5 МБ и 2048 × 2048 пикселей. Рисунки сохранятся вместе с записью.")
    for (slot in ItemImage.entries) {
        val url = if (slot == ItemImage.Cover) item?.coverImageUrl else item?.iconImageUrl
        val existing = url != null || slot == ItemImage.Icon && !item?.svg.isNullOrBlank()
        val change = draft[slot]
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                when {
                    change?.preview != null -> Image(change.preview,slot.label,Modifier.fillMaxSize(),contentScale = ContentScale.Fit)
                    change == null && url != null -> Artwork(url,slot.label,Modifier.fillMaxSize(),handbook = true,fit = true)
                    else -> Icon(painterResource(Res.drawable.lucide_image),null,Modifier.size(32.dp), tint = Share.colors.muted)
                }
            }
            Column(Modifier.weight(1f)) {
                ShareTitle(slot.label,style = MaterialTheme.typography.titleMedium)
                if (change != null) ShareHint(if (change.bytes == null) "Будет удалена" else "Новый рисунок")
                FlowRow {
                    ShareTextButton({
                        action.run {
                            val bytes = picker.pick(5 * 1024 * 1024) ?: return@run
                            validateItemImage(bytes)
                            val preview = withContext(Dispatchers.Default) { bytes.decodeToImageBitmap() }
                            draft[slot] = PendingArt(bytes,preview)
                        }
                    }, enabled = !action.busy) { Text(if (existing || change != null) "Заменить" else "Выбрать") }
                    if (change != null) ShareTextButton({ draft.remove(slot) },enabled = !action.busy) { Text("Отменить") }
                    else if (existing) ShareTextButton({ draft[slot] = PendingArt(null,null) },
                        enabled = !action.busy) { Text("Убрать",color = Share.colors.danger) }
                }
            }
        }
    }
}
