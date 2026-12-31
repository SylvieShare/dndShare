package ru.dndshare.preview.sessions

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import ru.dndshare.data.BoardCamera
import ru.dndshare.data.PriorCamera

internal fun storyBounds(nodes: Map<Long,Offset>, halfSizes: Map<Long,Offset>) = Rect(
    nodes.values.minOf { it.x }, nodes.values.minOf { it.y },
    nodes.entries.maxOf { (id,p) -> p.x + halfSizes.getValue(id).x * 2f },
    nodes.entries.maxOf { (id,p) -> p.y + halfSizes.getValue(id).y * 2f },
)

/** Fit within the visible graph, leaving space for the arc picker and zoom controls. */
internal fun fittedStoryCamera(bounds: Rect, viewport: Size, chapters: Boolean): BoardCamera {
    val top = if (chapters) 70f else 14f
    val bottom = 68f
    val scale = minOf(
        (viewport.width - 28f) / bounds.width.coerceAtLeast(1f),
        (viewport.height - top - bottom) / bounds.height.coerceAtLeast(1f),
    ).coerceIn(.15f,1f)
    val center = bounds.center + Offset(0f,(bottom - top) / (2f * scale))
    return BoardCamera(scale,center.point(),fitted=true)
}

/** Vue draws behind the surrounding panels. Compose puts the graph inside those panels.
 * The saved translation is in CSS pixels. Convert once, after layout, into local dp. */
internal fun PriorCamera.localPan(origin:Offset,viewport:Size,bounds:Rect):Offset {
    val offset=pan.offset()-origin
    fun axis(value:Float,start:Float,end:Float,extent:Float):Float {
        val low=12f-start*scale
        val high=extent-12f-end*scale
        // Preserve the viewport of a larger graph. Keep smaller content clear of the toolbars.
        return if (low<=high) value.coerceIn(low,high) else value.coerceIn(high,low)
    }
    return Offset(axis(offset.x,bounds.left,bounds.right,viewport.width),
        axis(offset.y,bounds.top,bounds.bottom,viewport.height))
}

@Composable
internal fun Modifier.restoreStoryCamera(
    layout:StoryLayout,ready:Boolean,density:Float,nodes:Map<Long,Offset>,sizes:Map<Long,Offset>,
):Modifier {
    val inherited=layout.inherited ?: return this
    if (!ready || layout.camera!=null || nodes.isEmpty()) return this
    return onGloballyPositioned { coordinates ->
        if (layout.camera!=null || !coordinates.isAttached) return@onGloballyPositioned
        val viewport=Size(coordinates.size.width/density,coordinates.size.height/density)
        if (viewport.minDimension<=0f) return@onGloballyPositioned
        val bounds=storyBounds(nodes,sizes)
        val offset=inherited.localPan(coordinates.positionInRoot()/density,viewport,bounds)
        layout.camera=BoardCamera(inherited.scale,((viewport.center-offset)/inherited.scale).point())
        layout.inherited=null
    }
}
