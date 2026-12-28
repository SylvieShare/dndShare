package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun PersonPhotos(editor:SheetEditor) {
    val photos=editor.sheet.values["person_photos"].arrayValue().filterIsInstance<JsonObject>()
    if (!editor.owner && photos.isEmpty()) return
    val controls=galleryControls(editor.id,photos)
    val space=LocalSpace.current
    val media=LocalMedia.current
    val picker=LocalPhotos.current
    val offline=LocalOffline.current
    val cache=space.artwork.takeIf { editor.owner }
    val task=rememberAction()
    val latest by rememberUpdatedState(editor)
    var viewing by remember { mutableStateOf<JsonObject?>(null) }
    var removing by remember { mutableStateOf<JsonObject?>(null) }
    var batch by remember { mutableStateOf(emptyList<JsonObject>()) }
    var progress by remember { mutableStateOf("") }
    fun commit() {
        val current=latest
        if (!current.enabled || batch.isEmpty()) return
        val entries=batch
        current.checked({ batch=emptyList() }) { current.sheet.addPhotos(entries) }
    }
    fun add() {
        if (picker==null || !editor.enabled || task.busy || batch.isNotEmpty()) return
        task.run {
            val errors=mutableListOf<String>()
            val uploaded=mutableListOf<JsonObject>()
            try {
                picker.selectGallery { input ->
                    currentCoroutineContext().ensureActive()
                    progress="Загружаем · "+input.name
                    try { uploaded+=picker.prepareGalleryPhoto(input,space.photos) }
                    catch (e:CancellationException) { throw e }
                    catch (e:Exception) { errors+=input.name+" · "+e.explanation() }
                }
            } finally { progress="" }
            batch=uploaded.toList()
            commit()
            if (errors.isNotEmpty()) task.error=errors.joinToString("\n")
        }
    }

    ShareTile(Modifier.fillMaxWidth(),gap=12.dp) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text("Галерея",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
            if (photos.isNotEmpty()) ShareHint(photos.size.toString())
            controls?.Header()
        }
        controls?.takeIf { it.active }?.state?.error?.let { Text(it,color=Share.colors.danger) }
        FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            for ((index,row) in photos.withIndex()) key(row.text("uid"),index) {
                val title=row.text("name").ifBlank { "Фото "+(index+1) }
                PhotoTile(row,title,cache,controls,editor.owner && picker!=null,editor.enabled && !task.busy,
                    view={viewing=row},remove={removing=row},download={
                        if (picker!=null) task.run {
                            val file=galleryContent(row,false,media,cache) { galleryExport(title,it) }
                            picker.saveImage(file)
                        }
                    })
            }
            if (editor.owner && picker!=null) {
                Box(Modifier.size(GalleryAddWidth,GalleryHeight).clip(MaterialTheme.shapes.medium)
                    .background(Share.colors.raised).clickable(enabled=editor.enabled && !task.busy && !offline && batch.isEmpty(),
                        role=Role.Button,onClickLabel="Добавить фотографии",onClick=::add),
                    contentAlignment=Alignment.Center) {
                    if (task.busy) ShareSpinner(Modifier.size(24.dp))
                    else Column(horizontalAlignment=Alignment.CenterHorizontally) {
                        Icon(painterResource(Res.drawable.lucide_plus),null,tint=Share.colors.highlight)
                        Text("Добавить",fontSize=12.sp,color=Share.colors.highlight)
                    }
                }
            }
        }
        if (progress.isNotBlank()) ShareHint(progress)
        if (editor.owner && offline) ShareHint("Для загрузки фотографий нужна сеть.")
        if (!task.busy && batch.isNotEmpty() && editor.enabled)
            ShareSecondaryButton(::commit) { Text("Сохранить загруженные фото · "+batch.size) }
        Feedback(task)
    }
    viewing?.let { row ->
        if (row in photos) GalleryViewer(row,cache) { viewing=null }
        else LaunchedEffect(row) { viewing=null }
    }
    removing?.let { row ->
        ShareDialog(onDismissRequest={ removing=null },title={ ShareHeading("Удалить фотографию?") },
            text={ Text("Фотография будет убрана из галереи этого персонажа.") },
            confirmButton={ ShareButton({
                editor.checked({ removing=null }) { listOf(editor.sheet.removePhoto(row)) }
            },destructive=true,enabled=editor.enabled && row in photos) { Text("Удалить") } },
            dismissButton={ ShareTextButton({ removing=null }) { Text("Отмена") } })
    }
}

@Composable
private fun photoRequest(row:JsonObject,cache:ArtworkCache?,small:Boolean):Request<ImageBitmap> {
    val media=LocalMedia.current
    return rememberRequest(row,cache,small,media) {
        galleryContent(row,small,media,cache,::decodeGalleryImage)
    }
}

@Composable
private fun PhotoTile(
    row:JsonObject,title:String,cache:ArtworkCache?,controls:GalleryControls?,owner:Boolean,enabled:Boolean,
    view:()->Unit,remove:()->Unit,download:()->Unit,
) {
    val request=photoRequest(row,cache,true)
    val image=request.value
    var menu by remember(row) { mutableStateOf(false) }
    val width=if (image==null) GalleryHeight else GalleryHeight*(image.width.toFloat()/image.height)
    Box {
        Box(Modifier.width(width.coerceAtLeast(48.dp)).height(GalleryHeight).clip(MaterialTheme.shapes.medium)
            .background(Share.colors.raised).clickable(role=Role.Button,onClickLabel="Действия с фотографией") { menu=true },
            contentAlignment=Alignment.Center) {
            if (image!=null) Image(image,title,Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
            else if (request.loading) ShareSkeleton(Modifier.fillMaxSize())
            else Icon(painterResource(Res.drawable.lucide_image),title,tint=Share.colors.muted)
            if (controls!=null && controls.selected(row.text("uid")) && controls.state.visible) DisplayBadge()
        }
        if (menu) ShareActionMenu({ menu = false }, width = if (controls==null) 224.dp else 268.dp) {
            ShareActionItem("Посмотреть",icon={ Icon(painterResource(Res.drawable.lucide_maximize_2),null) },onClick = shareMenuExitAction { menu=false; view() })
            if (image==null && !request.loading) {
                ShareActionItem("Обновить превью",icon={ Icon(painterResource(Res.drawable.lucide_refresh_cw),null) },onClick = shareMenuExitAction { menu=false; request.retry() })
            }
            controls?.PhotoActions(row.text("uid")) { menu=false }
            if (owner) {
                ShareActionItem("Скачать изображение",icon={ Icon(painterResource(Res.drawable.lucide_download),null) }) { menu=false; download() }
                ShareMenuDivider()
                ShareActionItem("Удалить",icon={ Icon(painterResource(Res.drawable.lucide_trash),null,tint=Share.colors.danger) },enabled=enabled, danger=true, onClick = shareMenuExitAction { menu=false; remove() })
            }
        }
    }
}

@Composable
private fun GalleryViewer(row:JsonObject,cache:ArtworkCache?,close:()->Unit) {
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        val request=photoRequest(row,cache,false)
        Surface(Modifier.fillMaxSize(),color=Share.colors.background,contentColor=Share.colors.text) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text(row.text("name").ifBlank { "Фотография персонажа" },Modifier.weight(1f),maxLines=2)
                    ShareIconButton(close) { Icon(painterResource(Res.drawable.lucide_x),"Закрыть") }
                }
                Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) {
                    val picture=request.value
                    when {
                        picture!=null -> Image(picture,row.text("name"),Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
                        request.loading -> ShareSpinner(Modifier.size(40.dp))
                        else -> Column(Modifier.padding(20.dp)) {
                            ShareHint(request.failure ?: "Фотография недоступна.")
                            ShareButton(request::retry) { Text("Повторить") }
                        }
                    }
                }
            }
        }
    }
}
