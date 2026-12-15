package ru.dndshare.preview.maps

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipRect
import kotlin.math.min
import kotlin.time.measureTimedValue
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.*
import ru.sylvieshare.ui.*

@Composable
internal fun MapPlan(
    document: JsonObject, modifier: Modifier, models: Map<String, TileModel>,
    area: String? = null, cameras: CameraControls? = null, broadcast: SceneView? = null,
    fog: FogGrid? = null, public: Boolean = false, ground:List<GroundRun> = emptyList(),
    editingTool:DecalTool?=null,editor:EditorActions?=null,place: ((Int, Int) -> Unit)? = null,
) {
    if (document.text("kind") != "tiles") {
        ShareHint("Здесь доступен просмотр клеточных карт. Для карты на изображении откройте сайт.")
        return
    }
    val tap by rememberUpdatedState(place)
    val width = document["width"].number(1).coerceIn(1, 160)
    val height = document["height"].number(1).coerceIn(1, 160)
    val standalone=editor!=null
    val density=LocalDensity.current.density
    val initialYaw=if (standalone) 45f else 30f
    val initialPitch=if (standalone) 35.26439f else 42f
    var threeD by rememberSaveable { mutableStateOf(standalone || broadcast!=null) }
    var orbit by remember { mutableStateOf(false) }
    var angle by rememberSaveable { mutableFloatStateOf(initialYaw) }
    var pitch by rememberSaveable { mutableFloatStateOf(initialPitch) }
    var scale by rememberSaveable { mutableFloatStateOf(1f) }
    var translation by remember { mutableStateOf(Offset.Zero) }
    var pose by remember { mutableStateOf(broadcast) }
    val tool=editingTool ?: remember(width,height) { DecalTool() }
    val canDecorate=cameras!=null && !public
    LaunchedEffect(tool.placing) { if (tool.placing) threeD=true }
    val decals=remember(document,threeD) {
        if (threeD) document.rows("decals").take(512).mapNotNull(Decal::read) else emptyList()
    }
    val assets=decalAssets(decals.map { it.imageUrl }.distinct(),public)
    val keyboard=remember { FocusRequester() }
    val version=tool.cancelDrag
    LaunchedEffect(tool.placing,version) {
        if (tool.placing) { withFrameNanos {};keyboard.requestFocus() }
    }
    var marker by remember { mutableStateOf<String?>(null) }
    var setting by remember { mutableStateOf<String?>(null) }
    var transition by remember { mutableStateOf<CameraTransition?>(null) }
    var cameraDialog by remember { mutableStateOf(false) }
    var performance by remember { mutableStateOf(false) }
    val operation=editor?.state?.command
    LaunchedEffect(operation) {
        if (operation==null) return@LaunchedEffect
        if (operation!="performance") {
            transition=null
            marker=null
        }
        when (operation) {
            "decals" -> if(cameras?.ready==true) { threeD=true;tool.palette=true }
            "cameras" -> cameraDialog=true
            "performance" -> performance=true
        }
        editor.state.command=null
    }
    fun fit(view: SceneView? = null) {
        transition=null
        pose = view
        scale=1f
        translation=Offset.Zero
        angle=initialYaw
        pitch=initialPitch
        orbit=false
        if (view!=null) threeD=true
    }
    var focus by remember { mutableStateOf<GridCell?>(null) }
    val geometry=remember(document) { JsonObject(document-"cameras"-"decals") }
    val meshes = sceneModels(geometry, models, threeD)
    val scene = remember(geometry, models, meshes, threeD, area) {
        makeScene(geometry, models, meshes, threeD, area)
    }
    val grid = document["grid"].objectValue()["visible"] != JsonPrimitive(false)
    val missing = scene.pieces.count { it.key == "tiles" } != document.rows("tiles").size
    // Match the web fit calculation: only the tile structure raises the camera.
    // Adding a free object must not shift the board under the pointer.
    val sceneHeight=remember(scene) { scene.pieces.maxOfOrNull { if(it.key=="tiles") it.top else 1f } ?: 1f }
    val buildCamera = { w: Float, h: Float ->
        MapCamera(width, height, w, h, scale, translation.x, translation.y, if (threeD) angle else 0f,
            if (threeD) pitch else 90f,if (threeD) pose else null,
            fitMargin=if (standalone) 40f*density else 0f,sceneHeight=sceneHeight)
    }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val rawCamera = buildCamera(viewport.width.toFloat(),viewport.height.toFloat())
    fun visit(view:SceneView) {
        val previous=if (threeD) rawCamera.capture() else null
        marker=null
        fit(view)
        if (previous!=null && previous!=view) {
            pose=previous
            transition=CameraTransition(previous,view)
        }
    }
    LaunchedEffect(broadcast) {
        if (broadcast!=null) visit(broadcast) else if (public && pose!=null) { fit();threeD=false }
    }
    LaunchedEffect(transition) {
        val path=transition ?: return@LaunchedEffect
        val factor=currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
        if (factor>0f) {
            val first=withFrameNanos { it }
            do {
                val elapsed=withFrameNanos { it }-first
                val progress=(elapsed/(360_000_000f*factor)).coerceIn(0f,1f)
                if (transition!==path) return@LaunchedEffect
                pose=path.at(progress)
            } while (progress<1f)
        } else pose=path.at(1f)
        transition=null
    }
    var settled by remember { mutableStateOf<MapCamera?>(null) }
    LaunchedEffect(rawCamera,threeD) {
        if (threeD) { delay(140); settled = rawCamera }
    }
    val shadows = remember(scene,width,height,threeD) { if (threeD) shadowMap(scene,width,height) else null }
    val overlay = remember(fog,threeD,public) { if (threeD || fog==null) null else fog.mask(public) }
    val textures=assets.textures.toMap()
    val placed=remember(decals,tool.drag) {
        val drag=tool.drag
        if (drag==null) decals else decals.map { if(it.id==drag.id) drag else it }
    }
    val layers=remember(scene,placed,textures) { decalLayers(scene,placed,textures) }
    val measured = remember(scene,rawCamera,settled,threeD,grid,shadows,fog,public,layers,canDecorate) {
        if (threeD && viewport.width > 0 && viewport.height > 0)
            measureTimedValue { renderScene(scene,rawCamera,rawCamera != settled || tool.drag!=null,
                grid,shadows,fog,public,layers,canDecorate) }
        else null
    }
    val rendered=measured?.value
    if (performance) MapWorkload(scene,meshes,rendered,measured?.duration?.inWholeMilliseconds ?: 0L) { performance=false }
    val hoverFrame=rendered?.takeIf { canDecorate && !tool.placing && marker==null &&
        transition==null && layers.isNotEmpty() && tool.drag==null }
    var hover by remember(hoverFrame) { mutableStateOf<Int?>(null) }
    val selection=if (canDecorate) tool.drag ?: tool.editing else null
    val highlight=if (selection==null) hover else decals.indexOfFirst { it.id==selection.id }.takeIf { it>=0 }
    val outline=remember(rendered,highlight,selection!=null) {
        if (highlight==null) null else rendered?.frame?.decalBorder(highlight,selection!=null)
    }
    val camera by rememberUpdatedState(rawCamera)
    val panKeys=remember { PanKeys() }
    val moving=remember { ModelDrag() }
    val dragging=moving.preview!=null
    val shelfDrag=editor?.state?.drag
    SideEffect {
        shelfDrag?.camera=rawCamera
        editor?.state?.sceneDialog=tool.palette || tool.editing!=null || cameraDialog || marker!=null ||
            setting!=null || performance || dragging || tool.drag!=null
    }
    DisposableEffect(shelfDrag) {
        onDispose { shelfDrag?.cancel();shelfDrag?.bounds=null;shelfDrag?.camera=null }
    }
    if (standalone) PanMotion(panKeys) { transition=null;translation+=it }
    val mouse=remember { CameraMouse() }
    val gesture by rememberUpdatedState<(Offset,Offset,Float,Float)->Unit>({ centroid,pan,zoom,rotation ->
        transition=null
        val before=scale
        scale=(scale*zoom).coerceIn(.35f,20f)
        val turning=threeD && (orbit || mouse.orbit) && !mouse.pan && zoom==1f
        val yaw=rotation+if (turning) pan.x*.38f else 0f
        val tilt=if (turning) pan.y*.28f else 0f
        if (threeD && (yaw!=0f || tilt!=0f)) {
            val fixed=pose
            if (fixed!=null) pose=fixed.orbitBy(yaw,tilt) ?: fixed
            else {
                angle=(angle+yaw)%360
                pitch=(pitch+tilt).coerceIn(18f,85f)
            }
        }
        if (!turning) {
            val center=Offset(viewport.width/2f,viewport.height/2f)
            translation+=pan+(centroid-center-translation)*(1f-scale/before)
        }
    })
    val pixels by rememberUpdatedState(rendered)
    val snapshot by rememberUpdatedState(scene)
    val controls by rememberUpdatedState(cameras)
    LaunchedEffect(tool.drag!=null) { if (tool.drag!=null) keyboard.requestFocus() }
    val activeDocument by rememberUpdatedState(document)
    val activeDecals by rememberUpdatedState(decals)
    val colors = Share.colors
    val surface=if (standalone) modifier.clipToBounds().background(Color(0xff171b22))
        else modifier.clip(MaterialTheme.shapes.medium).background(Brush.radialGradient(listOf(colors.raised, colors.header)))
    fun toggleView() {
        tool.cancel()
        marker=null
        if (pose!=null) fit()
        threeD=!threeD
        orbit=false
    }
    fun zoomBy(factor:Float) {
        transition=null
        scale=(scale*factor).coerceIn(.35f,20f)
    }
    fun toggleOrbit() { transition=null;orbit=!orbit }
    val dialogOpen=editor?.state?.let { it.leave!=null || it.toolDialog || it.renaming }==true ||
        tool.palette || tool.editing!=null || cameraDialog || marker!=null || setting!=null || performance
    LaunchedEffect(editor?.state,operation,editor?.cancel!=null,shelfDrag?.model,dragging,dialogOpen) {
        if (editor!=null && operation==null && !dialogOpen) {
            // Modal dismissal otherwise leaves Ctrl+Z focused on the Back button.
            withFrameNanos {};keyboard.requestFocus()
        }
    }
    Box(surface) {
        Canvas(Modifier.fillMaxSize().padding(bottom=if (standalone) 0.dp else 48.dp).onSizeChanged { viewport = it }.clipToBounds()
            .onGloballyPositioned { shelfDrag?.bounds=it }
            .focusRequester(keyboard)
            .cameraKeys(panKeys,editor,moving,tool) {
                when {
                    marker!=null -> { marker=null;true }
                    orbit -> { orbit=false;true }
                    else -> false
                }
            }.focusable()
            .decalHover(hoverFrame) { hover=it }
            .moveModels(moving,standalone && editor.cancel==null && cameras?.ready==true && !tool.placing &&
                tool.drag==null && transition==null && marker==null && !orbit && !panKeys.moving,
                document,models,rawCamera,scene,rendered,editor)
            .cameraMouse(mouse,editor?.state,tool,moving) { point,factor ->
                gesture(point,Offset.Zero,factor,0f)
            }
            .pointerInput(width,height,version,decals,canDecorate) {
                if (canDecorate && decals.isNotEmpty()) awaitEachGesture {
                    val down=awaitFirstDown(requireUnconsumed=false)
                    if (tool.placing || controls?.ready!=true || transition!=null || marker!=null) return@awaitEachGesture
                    val frame=pixels ?: return@awaitEachGesture
                    val shot=camera
                    val x=(down.position.x*frame.frame.width/shot.viewWidth).toInt()
                    val y=(down.position.y*frame.frame.height/shot.viewHeight).toInt()
                    val row=activeDecals.getOrNull(frame.frame.decalAt(x,y) ?: return@awaitEachGesture) ?: return@awaitEachGesture
                    val original=frame.surface(down.position,shot,snapshot) ?: return@awaitEachGesture
                    val pressed=awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                    pressed.consume()
                    tool.drag=row
                    var accepted:Decal?=null
                    try {
                        while (true) {
                            val event=awaitPointerEvent(PointerEventPass.Initial)
                            val pointer=event.changes.singleOrNull() ?: break
                            if (pointer.id!=pressed.id || pointer.isConsumed || camera!=shot) break
                            pointer.consume()
                            val hit=frame.surface(pointer.position,shot,snapshot)
                            val next=hit?.let { row.dragTo(original,it) }
                            tool.drag=next ?: row
                            if (!pointer.pressed) {
                                if (next!=null && (pointer.position-down.position).getDistance()>2.dp.toPx()) accepted=next
                                break
                            }
                        }
                    } finally { tool.drag=null }
                    accepted?.let { moved ->
                        val api=controls
                        if (api!=null && api.ready && row in activeDecals) {
                            val patch=runCatching { activeDocument.saveDecal(moved,true) }.getOrNull()
                            if (patch!=null) api.write(patch)
                        }
                    }
                }
            }
            .pointerInput(width, height) {
                detectTapGestures { point ->
                    if (standalone) keyboard.requestFocus()
                    if (transition!=null || marker!=null) return@detectTapGestures
                    val projection = camera
                    val frame = pixels
                    val current=controls
                    if (tool.placing && frame==null) return@detectTapGestures
                    if (current!=null && canDecorate && tool.hit(frame,point,projection,snapshot,activeDecals,current.ready) { decal,replace ->
                        current.write(activeDocument.saveDecal(decal,replace))
                    }) return@detectTapGestures
                    if (tap==null || tool.placing) return@detectTapGestures
                    val cell = if (frame == null) null else frame.pick(point,
                        frame.frame.width/projection.viewWidth,frame.frame.height/projection.viewHeight,snapshot)
                    focus = cell ?: projection.cell(point.x,point.y)
                    focus?.let { tap?.invoke(it.x, it.y) }
                }
            }.pointerInput(width, height) {
                detectTransformGestures { centroid,pan,zoom,rotation -> if (tool.drag==null) gesture(centroid,pan,zoom,rotation) }
            }) {
            if (size.width > 0 && size.height > 0) {
                val frame = pose?.takeIf { threeD }
                fun paintMap() {
                    drawScene(scene,buildCamera(size.width,size.height),rendered,grid,shelfDrag?.cell ?: focus,overlay,ground,standalone)
                    moving.preview?.let { drawMove(it,rawCamera) }
                    if (outline!=null) drawImage(outline,dstSize=viewport,filterQuality=FilterQuality.Low)
                }
                if (frame == null) paintMap()
                else {
                    val w = min(size.width,size.height*frame.aspect)
                    val x = (size.width-w)/2
                    val y = (size.height-w/frame.aspect)/2
                    clipRect(x,y,size.width-x,size.height-y) {
                        paintMap()
                    }
                }
            }
        }
        if (missing || ground.isNotEmpty() || scene.approximate || rendered?.frame?.simplifiedTransparency==true) {
            ShareHint(when {
                missing -> "Часть моделей отсутствует в каталоге"
                ground.isNotEmpty() -> "Открытая часть плитки показана схематично"
                scene.approximate -> "Часть моделей показана упрощённо"
                else -> "Упрощено наложение прозрачных поверхностей"
            },
                Modifier.align(Alignment.TopCenter).padding(top=((editor?.state?.toolbarHeight ?: 0)/density).dp)
                    .background(colors.header, MaterialTheme.shapes.small).padding(6.dp))
        }
        if (cameras!=null && !public) {
            if (marker==null && (!standalone || tool.placing)) Row(Modifier.align(Alignment.TopEnd).padding(top=34.dp,end=6.dp),
                horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically) {
                if (tool.placing) {
                    ShareTextButton({ tool.rotation=(tool.rotation+15)%360 },
                        Modifier.background(colors.popup,MaterialTheme.shapes.small)) { Text(tool.rotation.toString()+"°") }
                    ShareTextButton({ tool.cancel() },Modifier.background(colors.popup,MaterialTheme.shapes.small)) {
                        Text("Отмена")
                    }
                } else {
                    ShareChip(tool.palette,{ threeD=true;tool.palette=true },enabled=cameras.ready && transition==null) {
                        Text("Декали")
                    }
                    ShareChip(cameraDialog,{ cameraDialog=true },enabled=transition==null) { Text("Камеры") }
                }
            }
            if (tool.placing || assets.missing) {
                ShareHint(tool.error ?: if (tool.placing) "Укажите место на модели" else "Часть декалей недоступна",
                    Modifier.align(Alignment.BottomCenter).padding(bottom=if (standalone) 146.dp else 55.dp).background(colors.popup,
                        MaterialTheme.shapes.small).padding(7.dp))
            }
            if (tool.palette) DecalPicker(tool,decals,cameras.ready)
            tool.editing?.let { DecalSettings(tool,it,document,cameras.ready,cameras.write) }
            if (cameraDialog) CameraPanel(document,rawCamera.capture(),cameras,
                { cameraDialog=false },::visit,{ id -> fit();threeD=true;marker=id },{ id -> setting=id;threeD=true })
            val active=marker
            if (active!=null && rawCamera.side>0f) CameraHandles(document,active,rawCamera,cameras,
                { setting=active },{ marker=null },gesture)
            val chosen=setting
            if (chosen!=null) {
                val row=document.rows("cameras").firstOrNull { it.text("id")==chosen }
                val original=SceneView.read(row?.get("view"))
                if (original!=null && row!=null) CameraSettings(original,row.text("name"),scene,rawCamera,grid,
                    { setting=null }) { name,view ->
                        if (cameras.ready) {
                            cameras.write(document.saveCamera(name,view,chosen))
                            setting=null
                        }
                    }
                else LaunchedEffect(chosen) { setting=null }
            }
        }
        moving.preview?.let { preview ->
            ShareHint(preview.hint,Modifier.align(Alignment.TopCenter).padding(10.dp)
                .background(colors.popup,MaterialTheme.shapes.small).padding(10.dp))
        }
        shelfDrag?.model?.let { model ->
            val where=shelfDrag.cell
            ShareHint(if (where==null) "Перенесите на карту" else model.name+" · "+(where.x+1)+" × "+(where.y+1),
                Modifier.align(Alignment.TopCenter).padding(top=54.dp)
                    .background(colors.popup,MaterialTheme.shapes.small).padding(10.dp))
        }
        if (editor!=null) {
            if (marker==null && tool.drag==null && !dragging) EditorViewControls(editor,threeD,orbit,::toggleView,::toggleOrbit,
                ::zoomBy,{ fit() },viewport.height/density<670 || tool.placing || editor.cancel!=null)
        } else Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(colors.header)
            .horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            ShareChip(threeD,::toggleView) { Text(if (threeD) "План" else "3D") }
            if (threeD && (pose == null || !public)) ShareChip(orbit,::toggleOrbit) { Text(if (orbit) "Вращение" else "Сдвиг") }
            ShareTextButton({ zoomBy(1f/1.4f) }) { Text("−") }
            ShareTextButton({ fit() }) { Text("Вписать") }
            ShareTextButton({ zoomBy(1.4f) }) { Text("+") }
            if (broadcast!=null) ShareTextButton({ visit(broadcast) }) { Text("К мастеру") }
        }
    }
}
