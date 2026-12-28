package ru.dndshare.client.model

import kotlin.math.abs

// Read only flat, single-colour illustrations. No DOM, external references, stylesheets or scripts.
data class GlyphShape(val data: String, val fill: Boolean, val stroke: Float)
data class Glyph(val x: Float,val y: Float,val width: Float,val height: Float,val shapes: List<GlyphShape>)

private val element = Regex("""<([a-z]+)\b([^<>]*)>""")
private val glyphAttribute = Regex("""([A-Za-z-]+)\s*=\s*["']([^"']*)["']""")
private val coordinates = Regex("""[\s,]+""")
private val allowedPath = Regex("""[MmLlHhVvCcSsQqTtAaZz0-9+.,\s-]+""")
private val numberToken = Regex("""[-+]?(?:[0-9]+\.?[0-9]*|\.[0-9]+)""")

fun displayGlyph(source: String): Glyph? {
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

/** Persist only fresh SVG markup generated from the same bounded geometry we render.
 * No XML attributes, links or free text from the source are copied to the server. */
class DictionaryGlyph private constructor(val source:String) {
    companion object {
        const val MaxBytes=512*1024
        fun from(source:String):DictionaryGlyph? {
            if (source.length>MaxBytes) return null
            val clean=source.removePrefix("\uFEFF").trim().let {
                if (it.startsWith("<?xml ")) it.substringAfter("?>","").trimStart() else it
            }
            val icon=displayGlyph(clean) ?: return null
            val result=buildString {
                append("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="${icon.x} ${icon.y} ${icon.width} ${icon.height}">""")
                for (shape in icon.shapes) {
                    append("""<path d="${shape.data}" fill="${if (shape.fill) "currentColor" else "none"}"""")
                    if (shape.stroke>0f) append(""" stroke="currentColor" stroke-width="${shape.stroke}" stroke-linecap="round" stroke-linejoin="round"""")
                    append("/>")
                }
                append("</svg>")
            }
            return if (displayGlyph(result)!=null) DictionaryGlyph(result) else null
        }
    }
}
