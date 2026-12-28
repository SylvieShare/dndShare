package ru.dndshare.preview.maps

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.maps.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal expect fun DepthFrame.previewBytes():ByteArray

@Composable
internal fun MapPreviewDialog(row:MapSummary,close:()->Unit,saved:()->Unit) {
    val space=LocalSpace.current
    val current=rememberRequest(space,row.id,row.revision) { space.maps.preview(row) }
    val task=rememberAction()
    var prepared by remember(current.value) { mutableStateOf<RenderedScene?>(null) }
    val ready=prepared
    val existing=current.value?.stored?.isNotEmpty()==true
    ShareDialog(onDismissRequest={if(!task.busy)close()},title={ShareHeading("Превью · "+row.name)},text={
        Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Loaded(current) { data ->
                if(data.stored.isNotBlank()) {
                    ShareHint("У этой версии карты уже есть превью.")
                } else key(data.signature) {
                    SnapshotScene(data) { prepared=it }
                }
            }
            Feedback(task)
        }
    },confirmButton={
        ShareButton({
            if(existing) saved() else if(ready!=null) task.run {
                val data=requireNotNull(current.value)
                val bytes=withContext(Dispatchers.Default) { ready.frame.previewBytes() }
                space.photos.mapPreview(row.id,data.signature,bytes)
                saved()
            }
        },enabled=(ready!=null || existing) && !task.busy) { Text(if(existing) "Обновить список" else "Сохранить") }
    },dismissButton={ShareTextButton(close,enabled=!task.busy) { Text("Отмена") }})
}

@Composable
internal fun SnapshotScene(data:PreviewScene,ready:(RenderedScene)->Unit) {
    val doc=data.document
    val decals=remember(doc) { doc.rows("decals").take(512).mapNotNull(Decal::read) }
    val images=decals.map { it.imageUrl }.distinct()
    val art=decalAssets(images,false)
    var loaded by remember { mutableStateOf(false) }
    val meshes=sceneModels(doc,data.models,true) { loaded=true }
    if (!loaded || !art.missing && !art.textures.keys.containsAll(images)) {
        ShareSkeleton(Modifier.fillMaxWidth().aspectRatio(1.6f))
    } else {
        val textures=art.textures.toMap()
        val snapshot=rememberRequest(data,meshes,textures) {
            withContext(Dispatchers.Default) {
                val scene=makeScene(doc,data.models,meshes,true,null)
                val width=doc["width"].number()
                val height=doc["height"].number()
                if (width !in 2..160 || height !in 2..160 || scene.pieces.isEmpty() ||
                    scene.pieces.count { it.key=="tiles" }!=doc.rows("tiles").size)
                    throw Problem(409,"Нужна сохранённая карта с размещёнными моделями.")
                val highest=scene.pieces.maxOf { it.top }.coerceAtLeast(1f)
                val camera=MapCamera(width,height,800f,500f,1f,0f,0f,45f,38f,fitMargin=36f,sceneHeight=highest)
                val result=renderScene(scene,camera,false,false,shadowMap(scene,width,height),
                    layers=decalLayers(scene,decals,textures))
                result to scene.approximate
            }
        }
        Loaded(snapshot) { (image,approximate) ->
            Image(image.image,"Предпросмотр карты",Modifier.fillMaxWidth().aspectRatio(1.6f))
            if(approximate || art.missing) ShareHint("Некоторые модели или текстуры упрощены. Проверьте снимок перед сохранением.")
            SideEffect { ready(image) }
        }
    }
}
