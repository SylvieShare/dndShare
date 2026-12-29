package ru.dndshare.preview

import androidx.compose.ui.text.TextRange
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

internal fun richAttributes(tag: String) = attribute.findAll(tag).associate {
    it.groupValues[1].lowercase() to decodeEntities(it.groupValues[2].ifBlank { it.groupValues[3] })
}

internal fun escapedContent(value: String) = value.replace("&","&amp;").replace("<","&lt;")
    .replace(">","&gt;").replace("\"","&quot;").replace("'","&#039;")

internal val inlinePattern = Regex("""<span\b([^<>]{1,8192})>([^<>]*)</span\s*>""",RegexOption.IGNORE_CASE)
private val structure = Regex("""<span\b[^<>]*data-rich-node[^<>]*>[^<>]*</span\s*>|<a\s+[^<>]{1,8192}>[^<>]*</a\s*>|<[^<>]{1,8192}>""",RegexOption.IGNORE_CASE)

internal fun expandCalculations(html: String, context: CalculationContext): String {
    if (!html.contains("calculation")) return html
    return inlinePattern.replace(html) { match ->
        val attrs = richAttributes(match.groupValues[1])
        if (attrs["data-rich-node"] != "calculation") return@replace match.value
        val data = decodePayload(attrs["data-rich-payload"].orEmpty()) ?: return@replace match.value
        val formula = data.text("formula")
        val title = data.text("label").take(160)
        val label = if (title.isNotBlank()) escapedContent(title) + " · " else ""
        "<br>" + label + "<strong>" + escapedContent(context.equation(formula)) + "</strong><br>"
    }
}

private fun encodeNode(json: String) = buildString {
    val digits = "0123456789ABCDEF"
    for (byte in json.encodeToByteArray()) {
        val n = byte.toInt() and 255
        val c = n.toChar()
        if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-._~") append(c)
        else { append('%'); append(digits[n / 16]); append(digits[n % 16]) }
    }
}

internal data class RichAtom(val kind: String, val payload: JsonObject, val label: String, val raw: String? = null) {
    fun html(): String {
        if (kind == "link" && raw == null) {
            val href = payload.text("href")
            require(appPath(href) != null)
            return """<a href="${escapedContent(href)}">${escapedContent(label)}</a>"""
        }
        if (raw != null) return raw
        require(kind in setOf("dice","item","suggest","calculation","stat"))
        val encoded = encodeNode(payload.toString())
        require(encoded.length <= 4096) { "Сократите содержимое элемента." }
        return """<span data-rich-node="$kind" data-rich-payload="$encoded" contenteditable="false">""" +
            escapedContent(label.ifBlank { kind }) + "</span>"
    }
}

internal enum class Decoration(val tag: String) { Bold("strong"), Italic("em"), Underline("u"), Strike("s"), Code("code") }

internal data class RichPart(
    val text: String, val marks: Set<Decoration> = emptySet(), val atom: RichAtom? = null, val color: String? = null,
    val paragraphGap: String? = null,
) {
    val paragraphBreak get() = paragraphGap != null
}

/** Plain text coordinates match TextFieldValue (UTF-16). Atoms are indivisible. Unknown document
 * structures remain byte-for-byte intact, even when the editor appends a new formatted paragraph. */
internal data class RichDocument(
    val parts: List<RichPart>, val preserved: String = "", val block: String = "p",
) {
    val text = parts.joinToString("") { it.text }

    fun html(): String {
        if (text.isEmpty()) return preserved
        val contents = buildString {
            for (part in parts) {
                if (part.paragraphBreak) {
                    append("</$block>").append(part.paragraphGap).append("<$block>")
                    continue
                }
                val tags = part.marks.sortedBy { it.ordinal }
                part.color?.let { append("<span style=\"color: " + it + "\">") }
                tags.forEach { append("<" + it.tag + ">") }
                append(part.atom?.html() ?: escapedContent(part.text).replace("\n","<br>"))
                tags.asReversed().forEach { append("</" + it.tag + ">") }
                if (part.color != null) append("</span>")
            }
        }
        return preserved + "<$block>$contents</$block>"
    }

    fun ranges(): List<Pair<Int, RichPart>> {
        var offset = 0
        return parts.map { part -> (offset to part).also { offset += part.text.length } }
    }

    private fun slice(start: Int, end: Int): List<RichPart> {
        require(start in 0..end && end <= text.length)
        val result = mutableListOf<RichPart>()
        for ((at,part) in ranges()) {
            val a = maxOf(0,start-at)
            val b = minOf(part.text.length,end-at)
            if (a >= b) continue
            require(part.atom == null || a == 0 && b == part.text.length) { "Элемент можно изменить или убрать целиком." }
            result.add(part.copy(text=part.text.substring(a,b)))
        }
        return result
    }

    fun formatParagraph(start: Int, end: Int, tag: String): String {
        require(tag in setOf("p", "h1", "h2", "h3", "blockquote"))
        return buildString {
            append(preserved)
            if (start > 0) append(RichDocument(slice(0, start - 1)).html())
            append(RichDocument(slice(start, end), block = tag).html())
            if (end < text.length) append(RichDocument(slice(end + 1, text.length)).html())
        }
    }

    private fun splice(start: Int,end: Int,insert: List<RichPart>): RichDocument =
        copy(parts=mergeParts(slice(0,start) + insert + slice(end,text.length)))

    fun change(
        next: String, typing: Set<Decoration>? = null,
        selection: TextRange? = null, caret: TextRange? = null,
    ): RichDocument {
        if (text == next) return this
        // Equal labels can point to different items. Use the actual selection for a
        // contiguous edit, but verify both sides before trusting an IME cursor.
        val range = editRange(text, next, selection, caret)
        val start = range.min
        val end = range.max
        val insertedEnd = next.length - (text.length - end)
        if (start == insertedEnd) return splice(start,end,emptyList())
        val replaceSelection = selection != null && !selection.collapsed &&
            selection.min == start && selection.max == end
        val style = ranges().firstOrNull { (at,part) ->
            if (replaceSelection) start >= at && start < at + part.text.length
            else start > at && start <= at + part.text.length
        }?.second?.takeIf { it.atom == null }
        val added = RichPart(next.substring(start,insertedEnd),typing ?: style?.marks.orEmpty(),color=style?.color)
        return splice(start,end,listOf(added))
    }

    fun marksAt(selection:TextRange):Set<Decoration> {
        val ranges=ranges()
        if (selection.collapsed) return ranges.lastOrNull { (at,part) ->
            selection.start>at && selection.start<=at+part.text.length
        }?.second?.marks.orEmpty()
        return ranges.asSequence().filter { (at,part) ->
            !part.paragraphBreak && at<selection.max && at+part.text.length>selection.min
        }.map { it.second.marks }.reduceOrNull { a,b -> a intersect b }.orEmpty()
    }

    fun decorate(start: Int,end: Int,style: Decoration?): RichDocument {
        require(start < end) { "Выделите часть текста." }
        val selected = slice(start,end)
        val unset = selected.all { it.paragraphBreak || style in it.marks }
        return splice(start,end,selected.map { part ->
            if (part.paragraphBreak) part else part.copy(marks=when {
                style == null -> emptySet()
                unset -> part.marks - style
                else -> part.marks + style
            })
        })
    }

    fun paint(start: Int, end: Int, color: String?): RichDocument {
        require(start < end) { "Выделите часть текста." }
        require(color == null || Regex("#[a-fA-F0-9]{6}").matches(color))
        return splice(start, end, slice(start, end).map { if (it.paragraphBreak) it else it.copy(color = color) })
    }

    fun atom(start: Int,end: Int,value: RichAtom?): RichDocument {
        if (value==null) return splice(start,end,emptyList())
        val existing=slice(start,end).singleOrNull()?.takeIf { it.atom!=null }
        // An unchanged link retains the original HTML, including its attributes.
        if (existing?.atom?.copy(raw=null)==value.copy(raw=null)) return this
        val part=existing?.copy(text=value.label,atom=value) ?: RichPart(value.label,atom=value)
        return splice(start,end,listOf(part))
    }
}

private fun editRange(old: String, next: String, selection: TextRange?, caret: TextRange?): TextRange {
    if (selection != null && caret != null && caret.collapsed && selection.max <= old.length && caret.end <= next.length) {
        val delta = next.length - old.length
        val start = if (selection.collapsed) minOf(selection.start,caret.end) else selection.min
        val end = caret.end - delta
        val matchesSelection = if (selection.collapsed) {
            if (delta < 0) caret.end == start && selection.start in start..end
            else start == selection.start && end == start
        } else end == selection.max
        if (matchesSelection && start <= caret.end && end in start..old.length &&
            old.regionMatches(0,next,0,start) && old.regionMatches(end,next,caret.end,old.length-end) &&
            old.getOrNull(start)?.isLowSurrogate() != true && old.getOrNull(end)?.isLowSurrogate() != true) {
            return TextRange(start,end)
        }
    }
    // Autocorrection and composing keyboards can replace text outside the selection.
    var start = 0
    var tail = 0
    val limit = minOf(old.length,next.length)
    while (start < limit && old[start] == next[start]) start++
    while (tail < limit - start && old[old.lastIndex-tail] == next[next.lastIndex-tail]) tail++
    if (start > 0 && old.getOrNull(start)?.isLowSurrogate() == true) start--
    if (tail > 0 && old[old.length-tail].isLowSurrogate()) tail--
    return TextRange(start,old.length-tail)
}

private fun mergeParts(input: List<RichPart>): List<RichPart> {
    val result = mutableListOf<RichPart>()
    for (part in input) {
        if (part.text.isEmpty()) continue
        val last = result.lastOrNull()
        if (part.atom == null && !part.paragraphBreak && last != null && last.atom == null &&
            !last.paragraphBreak && part.marks == last.marks && part.color == last.color)
            result[result.lastIndex] = last.copy(text = last.text + part.text)
        else result.add(part)
    }
    return result
}

private val styles = mapOf("b" to Decoration.Bold,"strong" to Decoration.Bold,"em" to Decoration.Italic,
    "i" to Decoration.Italic,"s" to Decoration.Strike,"strike" to Decoration.Strike,
    "u" to Decoration.Underline,"code" to Decoration.Code)

internal fun richDocument(html: String): RichDocument {
    fun preserve() = RichDocument(emptyList(),html)
    if (html.length > 100000) return preserve()
    val heading = Regex("""^<(h[1-6]|blockquote)>([\s\S]*)</\1>$""").matchEntire(html)
    if (heading != null) {
        val inner = heading.groupValues[2]
        if (Regex("""</?(?:h[1-6]|blockquote|p)\b""", RegexOption.IGNORE_CASE).containsMatchIn(inner)) return preserve()
        val parsed = richDocument(inner)
        if (parsed.preserved.isNotEmpty()) return preserve()
        return parsed.copy(block = heading.groupValues[1])
    }
    val pieces = mutableListOf<RichPart>()
    val open = mutableListOf<String>()
    val colors = mutableListOf<String>()
    var cursor = 0
    var paragraph = false
    fun add(text: String, atom: RichAtom? = null) {
        if (text.isEmpty()) return
        if (paragraph && pieces.isNotEmpty()) pieces.add(RichPart("\n"))
        paragraph = false
        pieces.add(RichPart(text,open.mapNotNull { styles[it] }.toSet(),atom, colors.lastOrNull()))
    }
    for (match in structure.findAll(html)) {
        if (pieces.size > 2000 || open.size > 48) return preserve()
        val gap=html.substring(cursor,match.range.first)
        val separator=paragraph && match.value.equals("<p>",true) && gap.isBlank()
        if (!separator) add(decodeEntities(gap))
        cursor = match.range.last+1
        if (match.value.startsWith("<a ", true)) {
            val href = richAttributes(match.value.substringBefore('>'))["href"] ?: return preserve()
            val label = decodeEntities(match.value.substringAfter('>').substringBefore('<'))
            if (label.isBlank() || appPath(href) == null) return preserve()
            add(label, RichAtom("link", buildJsonObject { put("href", href) }, label, match.value))
            continue
        }
        val inline = inlinePattern.matchEntire(match.value)
        if (inline != null) {
            val attrs = richAttributes(inline.groupValues[1])
            val kind = attrs["data-rich-node"] ?: return preserve()
            val payload = decodePayload(attrs["data-rich-payload"].orEmpty()) ?: return preserve()
            val label = decodeEntities(inline.groupValues[2]).ifBlank { kind }
            add(label,RichAtom(kind,payload,label,inline.value))
            continue
        }
        val tag = match.value.drop(1).dropLast(1).trim().lowercase()
        val name = tag.removePrefix("/")
        when {
            tag == "p" -> {
                if (open.isNotEmpty()) return preserve()
                // An explicit new paragraph is different from a soft line break.
                // Keep even adjacent empty paragraphs as editable boundaries.
                if (separator) pieces.add(RichPart("\n",paragraphGap=gap))
                paragraph = false
                open.add(name)
            }
            tag in setOf("br","br/","br /") -> add("\n")
            tag.startsWith("span ") -> {
                val color = richTextColor(match.value) ?: return preserve()
                open.add("span")
                colors.add(color)
            }
            name != "p" && name != "span" && name !in styles -> return preserve()
            tag == "span" -> return preserve()
            tag.startsWith('/') -> {
                if (open.lastOrNull() != name) return preserve()
                open.removeAt(open.lastIndex)
                if (name == "span") colors.removeAt(colors.lastIndex)
                if (name == "p") paragraph = true
            }
            else -> open.add(name)
        }
    }
    if (open.isNotEmpty()) return preserve()
    add(decodeEntities(html.substring(cursor)))
    return RichDocument(mergeParts(pieces))
}
