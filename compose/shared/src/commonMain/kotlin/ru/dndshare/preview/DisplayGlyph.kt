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
import kotlin.math.abs

// Read only flat, single-colour illustrations. No DOM, external references, stylesheets or scripts.
internal data class GlyphShape(val data: String, val fill: Boolean, val stroke: Float)
internal data class Glyph(val x: Float,val y: Float,val width: Float,val height: Float,val shapes: List<GlyphShape>)

private val element = Regex("""<([a-z]+)\b([^<>]*)>""")
private val glyphAttribute = Regex("""([A-Za-z-]+)\s*=\s*["']([^"']*)["']""")
private val coordinates = Regex("""[\s,]+""")
private val allowedPath = Regex("""[MmLlHhVvCcSsQqTtAaZz0-9+.,\s-]+""")
private val numberToken = Regex("""[-+]?(?:[0-9]+\.?[0-9]*|\.[0-9]+)""")

internal fun displayGlyph(source: String): Glyph? {
    if (source.length !in 10..32768 || !source.trimStart().startsWith("<svg") ||
        !source.trimEnd().endsWith("</svg>") || "<!" in source || "url(" in source) return null
    return runCatching {
        val tags = element.findAll(source).take(130).toList()
        require(tags.size in 2..129 && tags.first().groupValues[1]=="svg")
        fun MatchResult.attrs() = glyphAttribute.findAll(groupValues[2]).associate { it.groupValues[1] to it.groupValues[2] }
            .also { fields -> require(fields.keys.none { it.startsWith("on",true) || it in setOf("style","href","transform") }) }
        fun String.coords() = trim().split(coordinates).map { it.toFloat().also { n -> require(abs(n)<=100000f) } }
        val root = tags.first().attrs()
        val box = (root["viewBox"] ?: "0 0 24 24").coords()
        require(box.size == 4 && box[2]>=1f && box[3]>=1f)
        val shapes = tags.drop(1).map { match ->
            val attrs = root + match.attrs()
            fun n(key: String) = attrs[key]?.toFloat()?.also { require(abs(it)<=100000f) } ?: 0f
            val data = when (match.groupValues[1]) {
                "path" -> attrs.getValue("d")
                "line" -> "M${n("x1")} ${n("y1")} L${n("x2")} ${n("y2")}"
                "rect" -> "M${n("x")} ${n("y")} h${n("width")} v${n("height")} h${-n("width")} Z"
                "circle","ellipse" -> {
                    val rx = if ("r" in attrs) n("r") else n("rx")
                    val ry = if ("r" in attrs) rx else n("ry")
                    require(rx>0 && ry>0)
                    "M${n("cx")-rx} ${n("cy")} a$rx $ry 0 1 0 ${2*rx} 0 a$rx $ry 0 1 0 ${-2*rx} 0Z"
                }
                "polygon","polyline" -> {
                    val points = attrs.getValue("points").coords()
                    require(points.size>=4 && points.size%2==0)
                    "M"+points.joinToString(" ")+if (match.groupValues[1]=="polygon") " Z" else ""
                }
                else -> error("Unsupported shape")
            }
            require(allowedPath.matches(data) && data.trimStart().first() in "mM")
            require(numberToken.findAll(data).all { abs(it.value.toFloat()) <= 100000f })
            val stroke = if ((attrs["stroke"] ?: "none")=="none") 0f else attrs["stroke-width"]?.toFloat() ?: 1f
            require(stroke in 0f..512f)
            GlyphShape(data,attrs["fill"]!="none",stroke)
        }.filter { it.fill || it.stroke>0 }
        require(shapes.isNotEmpty())
        Glyph(box[0],box[1],box[2],box[3],shapes)
    }.getOrNull()
}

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
