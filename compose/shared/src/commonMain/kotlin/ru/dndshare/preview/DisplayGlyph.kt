package ru.dndshare.preview

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.*
import ru.dndshare.client.model.displayGlyph

@Composable
internal fun DisplayGlyph(source: String, label: String, tint: Color, modifier: Modifier, fallback: @Composable () -> Unit) {
    val glyph = remember(source) { displayGlyph(source) }
    val lines = remember(glyph) {
        glyph?.let { runCatching { it.shapes.map { shape ->
            PathParser().parsePathString(shape.data).toPath() to shape
        }.also { paths -> require(paths.none { it.first.isEmpty }) } }.getOrNull() }
    }
    if (glyph == null || lines == null) { fallback(); return }
    Canvas(modifier.clipToBounds().semantics { contentDescription=label }) {
        val factor = minOf(size.width/glyph.width,size.height/glyph.height)
        withTransform({
            translate((size.width-glyph.width*factor)/2,(size.height-glyph.height*factor)/2)
            scale(factor,factor,Offset.Zero)
            translate(-glyph.x,-glyph.y)
        }) {
            for ((path,shape) in lines) {
                if (shape.fill) drawPath(path,tint)
                if (shape.stroke>0f) drawPath(path,tint,style=Stroke(shape.stroke,cap=StrokeCap.Round,join=StrokeJoin.Round))
            }
        }
    }
}
