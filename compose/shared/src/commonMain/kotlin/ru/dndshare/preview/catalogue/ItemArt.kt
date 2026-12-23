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

private class PendingArt(val cover: Boolean, val bytes: ByteArray?, val preview: ImageBitmap?)

@Composable
internal fun ItemArt(item: CatalogueItem, action: Action, complete: suspend () -> Unit) {
    val picker = LocalPhotos.current ?: return
    val space = LocalSpace.current
    var pending by remember(item) { mutableStateOf<PendingArt?>(null) }
    ShareHint("Изменения сохраняются отдельно для каждого изображения. До 5 МБ.")
    for (cover in listOf(false,true)) {
        val url = if (cover) item.coverImageUrl else item.iconImageUrl
        val label = if (cover) "Обложка" else "Иконка"
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HandbookArtwork(url,label,Modifier.size(64.dp))
            Column(Modifier.weight(1f)) {
                ShareTitle(label,style = MaterialTheme.typography.titleMedium)
                FlowRow {
                    ShareTextButton({
                        action.run {
                            val png = picker.pick(5 * 1024 * 1024) ?: return@run
                            val preview = withContext(Dispatchers.Default) { png.decodeToImageBitmap() }
                            pending = PendingArt(cover,png,preview)
                        }
                    }, enabled = !action.busy) { Text(if (url == null) "Выбрать" else "Заменить") }
                    if (url != null) ShareTextButton({ pending = PendingArt(cover,null,null) },
                        enabled = !action.busy) { Text("Убрать",color = Share.colors.danger) }
                }
            }
        }
    }
    pending?.let { art ->
        val target = if (art.cover) "обложку" else "иконку"
        val clear = art.bytes == null
        ShareDialog(onDismissRequest = { if (!action.busy) pending = null },
            title = { ShareHeading(if (clear) "Убрать $target?" else "Сохранить $target?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(item.name)
                    if (art.preview != null) Image(art.preview,null,Modifier.fillMaxWidth().height(170.dp),
                        contentScale = ContentScale.Fit)
                    if (item.userId == null) ShareHint("Изменение общей записи будет видно всем.")
                    Feedback(action)
                }
            },
            confirmButton = { ShareButton({ action.run {
                space.catalogueEdits.artwork(item,art.cover,art.bytes)
                pending = null
                complete()
            } },busy = action.busy,destructive = clear) { Text(if (clear) "Убрать" else "Сохранить") } },
            dismissButton = { ShareTextButton({ pending = null }, enabled = !action.busy) { Text("Назад") } })
    }
}
