package ru.dndshare.preview.maps

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.*
import ru.dndshare.client.maps.*

internal fun Modifier.decalHover(frame: RenderedScene?, onHover:(Int?) -> Unit) =
    pointerInput(frame) {
        if (frame == null) return@pointerInput
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.singleOrNull()
                if (change == null || change.pressed || event.type == PointerEventType.Exit) {
                    onHover(null)
                } else if (event.type == PointerEventType.Move || event.type == PointerEventType.Enter) {
                    val point = change.position
                    onHover(frame.frame.decalAt(
                        kotlin.math.floor(point.x*frame.frame.width/size.width).toInt(),
                        kotlin.math.floor(point.y*frame.frame.height/size.height).toInt()
                    ))
                }
            }
        }
    }

/** A screen-space layer over the cached colour buffer. Moving the pointer
 * between details of a decal never reprojects the scene or rebuilds shadows. */
internal fun DepthFrame.decalBorder(index:Int,selected:Boolean):ImageBitmap? {
    var image: ImageBitmap? = null
    var surface: Canvas? = null
    val brush = Paint().apply {
        isAntiAlias = false
        color = Color(0xff63d695).copy(alpha=if (selected) 1f else .55f)
    }
    decalOutline(index,selected) { x,end,y ->
        if (surface==null) {
            val result = ImageBitmap(width,height)
            surface = Canvas(result)
            image = result
        }
        surface.drawRect(x.toFloat(),y.toFloat(),end.toFloat(),y+1f,brush)
    }
    return image
}
