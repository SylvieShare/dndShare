package ru.dndshare.preview.characters

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal fun coverPhotos(rows:List<JsonObject>):List<CoverPhoto> = rows.mapNotNull { row ->
    val uid=row.text("uid").takeIf { it.isNotBlank() } ?: return@mapNotNull null
    val full=galleryLinks(row,false)
    if (full.isEmpty()) null else CoverPhoto(uid,full,galleryLinks(row,true))
}.distinctBy { it.uid }

@Composable
internal fun WatchDisplayedPhotos(owner:String,values:JsonObject) {
    val display=LocalGalleryDisplay.current ?: return
    val current by display.status.collectAsState()
    if (current.owner!=owner) return
    val rows=values["person_photos"]
    LaunchedEffect(display,owner,rows) {
        display.update(owner,coverPhotos(rows.arrayValue().filterIsInstance<JsonObject>()))
    }
}

internal class GalleryControls(
    val owner:String,val photos:List<CoverPhoto>,val display:GalleryDisplay,
    val access:CoverAccess,val state:CoverStatus,
) {
    val active get()=state.owner==owner
    val automatic get()=active && state.automatic
    fun stop()=display.stop(owner)
    fun selected(uid:String)=active && state.uid==uid && uid.isNotBlank()
}

@Composable
internal fun galleryControls(owner:String,rows:List<JsonObject>):GalleryControls? {
    val display=LocalGalleryDisplay.current ?: return null
    val access by display.access.collectAsState()
    val state by display.status.collectAsState()
    if (!access.foldable && state.owner!=owner) return null
    return GalleryControls(owner,remember(rows) { coverPhotos(rows) },display,access,state)
}

@Composable
internal fun GalleryControls.Header() {
    var menu by remember(owner) { mutableStateOf(false) }
    Box {
        ShareIconButton({ menu=true }) {
            if (active && state.loading) ShareSpinner(Modifier.size(18.dp))
            else Icon(painterResource(Res.drawable.lucide_eye),"Внешний экран",Modifier.size(20.dp),
                tint=if (active && state.visible) Share.colors.highlight else Share.colors.secondary)
        }
        if (menu) ShareActionMenu({ menu=false },width=288.dp) {
            Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                Text("Внешний экран",style=MaterialTheme.typography.titleMedium)
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("Автопоказ",Modifier.weight(1f))
                    ShareSwitch(automatic,{ enabled ->
                        if (enabled) display.show(owner,photos) else display.pause(owner)
                    },enabled=automatic || access.available && photos.isNotEmpty())
                }
                ShareHint(when {
                    !access.available -> access.reason
                    photos.isEmpty() -> "Добавьте фотографии в галерею."
                    active && state.loading -> "Подготовка фотографии…"
                    else -> "Смена раз в минуту. Фото подбираются под ориентацию экрана."
                })
            }
            if (active) {
                ShareMenuDivider()
                ShareActionItem("Остановить показ",icon={
                    Icon(painterResource(Res.drawable.lucide_eye_off),null)
                }) { menu=false;stop() }
            }
        }
    }
}

@Composable
internal fun GalleryControls.PhotoActions(uid:String,close:()->Unit) {
    val selected=selected(uid)
    if (photos.any { it.uid==uid } && (!selected || !state.visible || automatic)) {
        val label=when {
            selected && !state.visible -> "Возобновить показ"
            selected && automatic -> "Показывать только это фото"
            else -> "На внешний экран"
        }
        ShareActionItem(label,
            enabled=access.available,icon={ Icon(painterResource(Res.drawable.lucide_eye),null) }) {
            close()
            display.show(owner,photos,uid)
        }
    }
    if (!access.available) Box(Modifier.padding(10.dp)) { ShareHint(access.reason) }
    if (selected) ShareActionItem("Остановить показ",icon={
        Icon(painterResource(Res.drawable.lucide_eye_off),null)
    }) { close();stop() }
}

@Composable
internal fun BoxScope.DisplayBadge() {
    Text("На экране",Modifier.align(Alignment.BottomCenter).padding(3.dp).clip(MaterialTheme.shapes.small)
        .background(Share.colors.popup).padding(horizontal=5.dp,vertical=2.dp),
        color=Share.colors.highlight,fontSize=10.sp,maxLines=1)
}
