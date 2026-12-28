package ru.dndshare.preview.maps

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal val LocalTableFullscreen=staticCompositionLocalOf<(suspend ()->Boolean)?> { null }

@Composable
internal fun TableScreen(code:String) {
    val repo=LocalSpace.current.maps
    val request=rememberRequest(repo,code,retainOnFailure=false) {
        val result=repo.display(code)
        val shown=result["display"].objectValue()
        val active=result["map"].objectValue()
        if (shown.flag("visible") && active.text("id").isNotBlank() &&
            (shown.text("mapId").isBlank() || shown.text("mapId")==active.text("id")))
            JsonObject(active+("displayCamera" to shown["camera"].objectValue()))
        else JsonObject(emptyMap())
    }
    ScreenUpdates(code,ScreenChannel.PublicMap,request,5000L)
    val toggle=LocalTableFullscreen.current
    val action=rememberAction()
    var movement by remember { mutableIntStateOf(0) }
    var controls by remember { mutableStateOf(false) }
    LaunchedEffect(movement) {
        if (movement!=0) { controls=true;delay(2500);controls=false }
    }
    Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(toggle) {
        if (toggle!=null) awaitPointerEventScope {
            var last=androidx.compose.ui.geometry.Offset.Unspecified
            while (true) {
                val event=awaitPointerEvent(PointerEventPass.Initial)
                val point=event.changes.firstOrNull()?.position ?: continue
                if (event.type==PointerEventType.Press || (event.type==PointerEventType.Move && point!=last)) {
                    last=point
                    movement++
                }
            }
        }
    },contentAlignment=Alignment.Center) {
        val map=request.value
        when {
            request.failure!=null -> Column(horizontalAlignment=Alignment.CenterHorizontally) {
                ShareHint(request.failure.orEmpty())
                ShareSecondaryButton(request::retry) { Text("Подключиться снова") }
            }
            map==null -> ShareSpinner(Modifier.size(24.dp))
            map.isNotEmpty() -> key(map.text("id")) { ProjectedTable(code,map) }
        }
        if (toggle!=null && controls && !map.isNullOrEmpty() && request.failure==null) Column(Modifier.align(Alignment.BottomEnd).padding(20.dp)) {
            Feedback(action)
            ShareSecondaryButton({ action.run {
                if (!toggle()) throw Problem(400,"Включите полный экран через меню браузера.")
            } },enabled=!action.busy) { Text("Полный экран") }
        }
    }
}

@Composable
private fun ProjectedTable(code:String,map:JsonObject) {
    val document=map["document"].objectValue()
    if (document.text("kind")=="image") {
        MapImage(map,code,true,Modifier.fillMaxSize())
        return
    }
    val repo=LocalSpace.current.maps
    val state=map["state"].objectValue()
    val scope=remember(document,state) { tableModelScope(document,state) }
    val catalogue=rememberRequest(repo,code,scope) { repo.publicModels(code) }
    val list=catalogue.value
    if (catalogue.failure!=null) {
        ShareSecondaryButton(catalogue::retry) { Text("Переподключиться") }
        return
    }
    if (list==null) return
    val models=remember(list) { list.associateBy { it.id } }
    val projection=remember(document,state,models) { playerMap(document,state,models) }
    if (projection.scene.isEmpty()) return
    val camera=map["displayCamera"].objectValue()
    val view=SceneView.read(camera["view"])
    val table=TableCamera.read(camera,document["width"].number(1),document["height"].number(1))
    val frame=if (view==null) Modifier.fillMaxSize() else Modifier.aspectRatio(view.aspect)
    MapPlan(projection.scene,frame,models,broadcast=view,fog=projection.mask,
        public=true,ground=projection.ground,table=table)
}
