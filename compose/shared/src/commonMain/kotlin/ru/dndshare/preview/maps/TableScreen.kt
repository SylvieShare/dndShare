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
internal fun TableScreen(code:String,screens:PublicScreens,quality:MapQuality,networkRestored:Int) {
    val request=rememberRequest(screens,code,retainOnFailure=false) {
        val result=screens.map(code)
        val shown=result["display"].objectValue()
        val active=result["map"].objectValue()
        if (shown.flag("visible") && active.text("id").isNotBlank() &&
            (shown.text("mapId").isBlank() || shown.text("mapId")==active.text("id")))
            JsonObject(active+("displayCamera" to shown["camera"].objectValue()))
        else JsonObject(emptyMap())
    }
    val updates=remember(screens,code) { screens.updates(code,ScreenChannel.PublicMap) }
    ScreenUpdates(code,ScreenChannel.PublicMap,request,5000L,publicUpdates=updates)
    val toggle=LocalTableFullscreen.current
    val action=rememberAction()
    var movement by remember { mutableIntStateOf(0) }
    var controls by remember { mutableStateOf(false) }
    var modelRefresh by remember(code) { mutableIntStateOf(0) }
    val initialNetwork=remember(request) { networkRestored }
    LaunchedEffect(request,networkRestored) {
        if (networkRestored!=initialNetwork) {
            request.retry()
            modelRefresh++
        }
    }
    LaunchedEffect(movement) {
        if (movement!=0) { controls=true;delay(2500);controls=false }
    }
    Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(toggle) {
        awaitPointerEventScope {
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
            map.isNotEmpty() -> key(map.text("id")) { ProjectedTable(code,map,modelRefresh,screens,quality) }
        }
        if (controls && !map.isNullOrEmpty() && request.failure==null) Column(Modifier.align(Alignment.BottomEnd).padding(20.dp)) {
            Feedback(action)
            ShareSecondaryButton({ request.retry(); modelRefresh++ },enabled=!request.loading) { Text("Обновить карту") }
            if (toggle!=null) ShareSecondaryButton({ action.run {
                if (!toggle()) throw Problem(400,"Включите полный экран через меню браузера.")
            } },enabled=!action.busy) { Text("Полный экран") }
        }
    }
}

@Composable
private fun ProjectedTable(code:String,map:JsonObject,modelRefresh:Int,screens:PublicScreens,quality:MapQuality) {
    val document=map["document"].objectValue()
    if (document.text("kind")=="image") {
        MapImage(map,code,true,Modifier.fillMaxSize())
        return
    }
    val state=map["state"].objectValue()
    val scope=remember(document,state) { tableModelScope(document,state) }
    val catalogue=rememberRequest(screens,code,scope) { screens.mapModels(code) }
    val initial=remember(catalogue) { modelRefresh }
    LaunchedEffect(catalogue,modelRefresh) { if (modelRefresh!=initial) catalogue.retry() }
    // Refresh the displayed models at a separate, slower cadence than table state.
    LaunchedEffect(catalogue,scope) {
        if (scope.models.isNotEmpty() || scope.creatures.isNotEmpty()) while (true) {
            delay(60000)
            if (!catalogue.loading) catalogue.retry()
        }
    }
    val list=catalogue.value
    if (list==null) {
        if (catalogue.failure!=null) ShareSecondaryButton(catalogue::retry) { Text("Переподключиться") }
        return
    }
    val models=remember(list) { list.associateBy { it.id } }
    val projection=remember(document,state,models) { playerMap(document,state,models) }
    if (projection.scene.isEmpty()) return
    val camera=map["displayCamera"].objectValue()
    val view=SceneView.read(camera["view"])
    val table=TableCamera.read(camera,document["width"].number(1),document["height"].number(1))
    val frame=if (view==null) Modifier.fillMaxSize() else Modifier.aspectRatio(view.aspect)
    MapPlan(projection.scene,frame,models,broadcast=view,fog=projection.mask,
        public=true,ground=projection.ground,table=table,modelRefresh=catalogue.revision,
        artwork=screens.mapArtwork,quality=quality)
}
