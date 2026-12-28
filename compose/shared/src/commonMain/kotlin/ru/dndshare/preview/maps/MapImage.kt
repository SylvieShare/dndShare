package ru.dndshare.preview.maps

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.decodeToImageBitmap
import ru.dndshare.client.character.*
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*
import kotlin.math.*

/** Image coverage and opacity are rendered in one frame. A public screen never displays the
 * source as a separate Image composable, including during loading and map changes. */
internal fun FogGrid.mask(public: Boolean): ImageBitmap {
    val result = ImageBitmap(width,height)
    val canvas = Canvas(result)
    val brush = Paint().apply { isAntiAlias = false; blendMode = BlendMode.Src }
    fun opacity(level: Sight) = when (level) {
        Sight.Hidden -> if (public) 1f else .71f
        Sight.Explored -> .48f
        Sight.Visible -> 0f
    }
    runs { x,end,y,sight ->
        if (sight!=Sight.Visible) {
            brush.color = Color.Black.copy(alpha=opacity(sight))
            canvas.drawRect(x.toFloat(),y.toFloat(),end.toFloat(),y+1f,brush)
        }
    }
    return result
}

private class FlatView(size: Size,zoom: Float,shift: Offset,val w: Int,val h: Int) {
    val cell = min(size.width/w,size.height/h)*zoom
    val origin = size.center + shift - Offset(w*cell/2,h*cell/2)
    fun locate(point: Offset): GridCell? {
        val pos = (point-origin)/cell
        return if (pos.x>=0 && pos.y>=0 && pos.x<w && pos.y<h) GridCell(pos.x.toInt(),pos.y.toInt()) else null
    }
}

@Composable
internal fun MapImage(
    map: JsonObject, session: String, public: Boolean, modifier: Modifier,
    selected: GridCell? = null, place: ((Int,Int) -> Unit)? = null, center:TableCenter?=null,
) {
    val media = LocalMedia.current
    val doc = map["document"].objectValue()
    val state = map["state"].objectValue()
    val image = remember(map,session,public) { BattleImage.from(map,session,public) }
    val fog = remember(doc,state) { BattleFog.from(doc,state) }
    if (image == null || fog == null || public && !fog.hasContent) {
        Box(modifier.background(Color.Black),contentAlignment = Alignment.Center) {
            if (!public) ShareHint("Данные изображения или видимости недоступны.")
        }
        return
    }
    val request = rememberRequest(media,image.url) { media.image(image.url).decodeToImageBitmap() }
    Loaded(request) { bitmap ->
        val mask = remember(fog,public) { fog.grid.mask(public) }
        val candidates = remember(state,fog,public) { state.rows("tokens").filter {
            !public || !it.flag("hidden") && !it.flag("physical") && fog.sight(it.decimal("x"),it.decimal("y")) == Sight.Visible
        } }
        var scale by remember(image.url) { mutableFloatStateOf(1f) }
        var offset by remember(image.url) { mutableStateOf(Offset.Zero) }
        val camera=if(public) TableCamera.read(map["displayCamera"].objectValue(),fog.width,fog.height) else null
        val tap by rememberUpdatedState(place)
        val colors = Share.colors
        Box(modifier.clipToBounds().background(if (public) Color.Black else colors.header)) {
            Canvas(Modifier.fillMaxSize().padding(bottom=if(public) 0.dp else 48.dp).clipToBounds()
                .pointerInput(image.url,fog.width,fog.height) {
                    if (public) return@pointerInput
                    detectTapGestures { point ->
                        FlatView(Size(size.width.toFloat(),size.height.toFloat()),scale,offset,fog.width,fog.height)
                            .locate(point)?.let { tap?.invoke(it.x,it.y) }
                    }
                }
                .pointerInput(image.url) {
                    if (public) return@pointerInput
                    detectTransformGestures { centroid,pan,zoom,_ ->
                        val before = scale
                        scale = (scale*zoom).coerceIn(.35f,20f)
                        val center = Offset(size.width/2f,size.height/2f)
                        offset += pan+(centroid-center-offset)*(1f-scale/before)
                    }
                }) {
                if (size.isEmpty()) return@Canvas
                val view = FlatView(size,scale,offset,fog.width,fog.height)
                val frame=camera?.frame(fog.width,fog.height,size.width,size.height,density)
                val cell = frame?.cell ?: view.cell
                center?.set(fog.width/2f-offset.x/cell,fog.height/2f-offset.y/cell)
                val origin=if (frame==null) view.origin else size.center-Offset(frame.x*cell,frame.y*cell)
                val width = fog.width*cell
                val height = fog.height*cell
                withTransform({
                    if (frame!=null) rotate(frame.rotation.toFloat(),size.center)
                    translate(origin.x,origin.y)
                }) {
                    clipRect(0f,0f,width,height) {
                        // Keep the anti-aliased outside edge of the source under fully opaque fog pixels.
                        val inset = if (public && state.flag("fog")) 1.5f else 0f
                        clipRect(inset,inset,width-inset,height-inset) {
                            translate(image.offsetX*cell,image.offsetY*cell) {
                                scale(image.pixelsWide*cell/(image.cellPixels*bitmap.width),
                                    image.pixelsHigh*cell/(image.cellPixels*bitmap.height),Offset.Zero) {
                                    drawImage(bitmap,srcOffset=IntOffset.Zero,srcSize=IntSize(bitmap.width,bitmap.height),filterQuality=FilterQuality.Medium)
                                }
                            }
                        }
                        if (doc["grid"].objectValue()["visible"] == JsonPrimitive(true)) {
                            val line = Color.Black.copy(alpha=.48f)
                            for (x in 0..fog.width) drawLine(line,Offset(x*cell,0f),Offset(x*cell,height),1f)
                            for (y in 0..fog.height) drawLine(line,Offset(0f,y*cell),Offset(width,y*cell),1f)
                        }
                        scale(cell/8f,cell/8f,Offset.Zero) { drawImage(mask,srcOffset=IntOffset.Zero,srcSize=IntSize(mask.width,mask.height),filterQuality=FilterQuality.None) }
                        if (selected != null && !public) {
                            drawRect(colors.highlight,Offset(selected.x*cell,selected.y*cell),Size(cell,cell),style=Stroke(2.dp.toPx()))
                        }
                        for (token in candidates) {
                            val center = Offset(token.decimal("x")*cell,token.decimal("y")*cell)
                            val radius = token.decimal("size",1f).coerceIn(.5f,8f)*cell*.44f
                            val tint = if (token.flag("dead")) Color.Gray else token.tint()
                            drawCircle(tint.copy(alpha=if (token.flag("hidden") || token.flag("physical")) .4f else 1f),radius,center)
                            drawCircle(Color.White,radius,center,style=Stroke(1.5f))
                            if (token.flag("dead")) drawLine(Color.Black,center-Offset(radius*.7f,radius*.7f),
                                center+Offset(radius*.7f,radius*.7f),2f)
                        }
                    }
                }
            }
            if (!public) Row(Modifier.align(Alignment.BottomCenter)) {
                ShareTextButton({ scale = maxOf(.35f,scale/1.4f) }) { Text("−") }
                ShareTextButton({ scale = 1f; offset = Offset.Zero }) { Text("Вписать") }
                ShareTextButton({ scale = minOf(20f,scale*1.4f) }) { Text("+") }
            }
        }
    }
}
