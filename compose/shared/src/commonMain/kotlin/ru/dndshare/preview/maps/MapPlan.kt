package ru.dndshare.preview.maps

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipRect
import kotlin.math.min
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.*
import ru.sylvieshare.ui.*

@Composable
internal fun MapPlan(
    document: JsonObject, modifier: Modifier, models: Map<String, TileModel>,
    area: String? = null, cameras: CameraControls? = null, broadcast: SceneView? = null,
    fog: FogGrid? = null, public: Boolean = false, place: ((Int, Int) -> Unit)? = null,
) {
    if (document.text("kind") != "tiles") {
        ShareHint("Здесь доступен просмотр клеточных карт. Для карты на изображении откройте сайт.")
        return
    }
    val tap by rememberUpdatedState(place)
    val width = document["width"].number(1).coerceIn(1, 160)
    val height = document["height"].number(1).coerceIn(1, 160)
    var threeD by rememberSaveable(broadcast) { mutableStateOf(broadcast != null) }
    var orbit by remember { mutableStateOf(false) }
    var angle by rememberSaveable { mutableFloatStateOf(30f) }
    var pitch by rememberSaveable { mutableFloatStateOf(42f) }
    var scale by rememberSaveable { mutableFloatStateOf(1f) }
    var translation by remember { mutableStateOf(Offset.Zero) }
    var pose by remember(broadcast) { mutableStateOf(broadcast) }
    var cameraDialog by remember { mutableStateOf(false) }
    fun fit(view: SceneView? = null) {
        pose = view
        scale=1f
        translation=Offset.Zero
        angle=30f
        pitch=42f
        orbit=false
        if (view!=null) threeD=true
    }
    LaunchedEffect(broadcast) {
        if (broadcast!=null) fit(broadcast)
    }
    var focus by remember { mutableStateOf<GridCell?>(null) }
    val meshes = sceneModels(document, models, threeD)
    val scene = remember(document, models, meshes, threeD, area) {
        makeScene(document, models, meshes, threeD, area)
    }
    val grid = document["grid"].objectValue()["visible"] != JsonPrimitive(false)
    val missing = scene.pieces.count { it.key == "tiles" } != document.rows("tiles").size
    val buildCamera = { w: Float, h: Float ->
        MapCamera(width, height, w, h, scale, translation.x, translation.y, if (threeD) angle else 0f,
            if (threeD) pitch else 90f,if (threeD) pose else null)
    }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val rawCamera = buildCamera(viewport.width.toFloat(),viewport.height.toFloat())
    var settled by remember { mutableStateOf<MapCamera?>(null) }
    LaunchedEffect(rawCamera,threeD) {
        if (threeD) { delay(140); settled = rawCamera }
    }
    val shadows = remember(scene,width,height,threeD) { if (threeD) shadowMap(scene,width,height) else null }
    val overlay = remember(fog,threeD,public) { if (threeD || fog==null) null else fog.mask(public) }
    val rendered = remember(scene,rawCamera,settled,threeD,grid,shadows,fog,public) {
        if (threeD && viewport.width > 0 && viewport.height > 0)
            renderScene(scene,rawCamera,rawCamera != settled,grid,shadows,fog,public)
        else null
    }
    val camera by rememberUpdatedState(rawCamera)
    val pixels by rememberUpdatedState(rendered)
    val snapshot by rememberUpdatedState(scene)
    val colors = Share.colors
    Box(modifier.clip(MaterialTheme.shapes.medium).background(Brush.radialGradient(listOf(colors.raised, colors.header)))) {
        Canvas(Modifier.fillMaxSize().padding(bottom = 48.dp).onSizeChanged { viewport = it }.clipToBounds()
            .pointerInput(width, height) {
                detectTapGestures { point ->
                    if (tap == null) return@detectTapGestures
                    val projection = camera
                    val frame = pixels
                    val cell = if (frame == null) null else frame.pick(point,
                        frame.frame.width/projection.viewWidth,frame.frame.height/projection.viewHeight,snapshot)
                    focus = cell ?: projection.cell(point.x,point.y)
                    focus?.let { tap?.invoke(it.x, it.y) }
                }
            }.pointerInput(width, height) {
                detectTransformGestures { centroid, pan, zoom, rotation ->
                    val before = scale
                    scale = (scale * zoom).coerceIn(.35f, 20f)
                    if (threeD) angle = (angle + rotation) % 360
                    if (threeD && orbit && zoom == 1f) {
                        angle = (angle + pan.x * .38f) % 360
                        pitch = (pitch + pan.y * .28f).coerceIn(18f, 85f)
                    } else {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        translation += pan + (centroid - center - translation) * (1f - scale / before)
                    }
                }
            }) {
            if (size.width > 0 && size.height > 0) {
                val frame = pose?.takeIf { threeD }
                if (frame == null) drawScene(scene,buildCamera(size.width,size.height),rendered,grid,focus,overlay)
                else {
                    val w = min(size.width,size.height*frame.aspect)
                    val x = (size.width-w)/2
                    val y = (size.height-w/frame.aspect)/2
                    clipRect(x,y,size.width-x,size.height-y) {
                        drawScene(scene,buildCamera(size.width,size.height),rendered,grid,focus,overlay)
                    }
                }
            }
        }
        if (missing || scene.approximate) {
            ShareHint(if (missing) "Часть моделей отсутствует в каталоге" else "Часть моделей показана упрощённо",
                Modifier.align(Alignment.TopCenter).background(colors.header, MaterialTheme.shapes.small).padding(6.dp))
        }
        if (cameras!=null) ShareChip(cameraDialog,{ cameraDialog=true },
            Modifier.align(Alignment.TopEnd).padding(top=34.dp,end=6.dp)) { Text("Камеры") }
        if (cameraDialog && cameras!=null) CameraPanel(document,rawCamera.capture(),cameras,
            { cameraDialog=false },::fit)
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(colors.header)
            .horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            ShareChip(threeD, { if (pose!=null) fit(); threeD = !threeD; orbit = false }) { Text(if (threeD) "План" else "3D") }
            if (threeD && pose == null) ShareChip(orbit, { orbit = !orbit }) { Text(if (orbit) "Вращение" else "Сдвиг") }
            ShareTextButton({ scale = (scale / 1.4f).coerceAtLeast(.35f) }) { Text("−") }
            ShareTextButton({ fit() }) { Text("Вписать") }
            ShareTextButton({ scale = (scale * 1.4f).coerceAtMost(20f) }) { Text("+") }
            if (broadcast!=null) ShareTextButton({ fit(broadcast) }) { Text("К мастеру") }
        }
    }
}
