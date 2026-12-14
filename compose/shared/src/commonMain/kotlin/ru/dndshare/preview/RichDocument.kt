package ru.dndshare.preview

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

internal fun richAttributes(tag: String) = attribute.findAll(tag).associate {
    it.groupValues[1].lowercase() to decodeEntities(it.groupValues[2].ifBlank { it.groupValues[3] })
}

internal fun escapedContent(value: String) = value.replace("&","&amp;").replace("<","&lt;")
    .replace(">","&gt;").replace("\"","&quot;").replace("'","&#039;")

private val inlinePattern = Regex("""<span\b([^<>]{1,8192})>([^<>]*)</span\s*>""",RegexOption.IGNORE_CASE)
private val structure = Regex("""<span\b[^<>]{1,8192}>[^<>]*</span\s*>|<[^<>]{1,8192}>""",RegexOption.IGNORE_CASE)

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
    val text: String, val marks: Set<Decoration> = emptySet(), val atom: RichAtom? = null,
)

/** Plain text coordinates match TextFieldValue (UTF-16). Atoms are indivisible. Unknown document
 * structures remain byte-for-byte intact, even when the editor appends a new formatted paragraph. */
internal data class RichDocument(val parts: List<RichPart>, val preserved: String = "") {
    val text = parts.joinToString("") { it.text }

    fun html(): String {
        if (text.isEmpty()) return preserved
        val contents = buildString {
            for (part in parts) {
                val tags = part.marks.sortedBy { it.ordinal }
                tags.forEach { append("<" + it.tag + ">") }
                append(part.atom?.html() ?: escapedContent(part.text).replace("\n","<br>"))
                tags.asReversed().forEach { append("</" + it.tag + ">") }
            }
        }
        return preserved + "<p>$contents</p>"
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

    private fun splice(start: Int,end: Int,insert: List<RichPart>): RichDocument =
        copy(parts=mergeParts(slice(0,start) + insert + slice(end,text.length)))

    fun change(next: String): RichDocument {
        if (text == next) return this
        var start = 0
        var tail = 0
        val limit = minOf(text.length,next.length)
        while (start < limit && text[start] == next[start]) start++
        while (tail < limit - start && text[text.lastIndex-tail] == next[next.lastIndex-tail]) tail++
        if (start > 0 && text.getOrNull(start)?.isLowSurrogate() == true) start--
        if (tail > 0 && text[text.length-tail].isLowSurrogate()) tail--
        val previous = ranges().lastOrNull { (at,part) -> start > at && start <= at + part.text.length }?.second
        val marks = previous?.takeIf { it.atom == null }?.marks.orEmpty()
        return splice(start,text.length-tail,listOf(RichPart(next.substring(start,next.length-tail),marks)))
    }

    fun decorate(start: Int,end: Int,style: Decoration?): RichDocument {
        require(start < end) { "Выделите часть текста." }
        val selected = slice(start,end)
        val unset = selected.all { style in it.marks }
        return splice(start,end,selected.map { part ->
            part.copy(marks=when {
                style == null -> emptySet()
                unset -> part.marks - style
                else -> part.marks + style
            })
        })
    }

    fun atom(start: Int,end: Int,value: RichAtom?): RichDocument {
        val insert = if (value == null) emptyList() else listOf(RichPart(value.label,atom=value))
        return splice(start,end,insert)
    }
}

private fun mergeParts(input: List<RichPart>): List<RichPart> {
    val result = mutableListOf<RichPart>()
    for (part in input) {
        if (part.text.isEmpty()) continue
        val last = result.lastOrNull()
        if (part.atom == null && last != null && last.atom == null && part.marks == last.marks)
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
    val pieces = mutableListOf<RichPart>()
    val open = mutableListOf<String>()
    var cursor = 0
    var paragraph = false
    fun add(text: String, atom: RichAtom? = null) {
        if (text.isEmpty()) return
        if (paragraph && pieces.isNotEmpty()) pieces.add(RichPart("\n"))
        paragraph = false
        pieces.add(RichPart(text,open.mapNotNull { styles[it] }.toSet(),atom))
    }
    for (match in structure.findAll(html)) {
        if (pieces.size > 2000 || open.size > 48) return preserve()
        add(decodeEntities(html.substring(cursor,match.range.first)))
        cursor = match.range.last+1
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
            tag in setOf("br","br/","br /") -> add("\n")
            name != "p" && name !in styles -> return preserve()
            tag.startsWith('/') -> {
                if (open.lastOrNull() != name) return preserve()
                open.removeAt(open.lastIndex)
                if (name == "p") paragraph = true
            }
            else -> open.add(name)
        }
    }
    if (open.isNotEmpty()) return preserve()
    add(decodeEntities(html.substring(cursor)))
    return RichDocument(mergeParts(pieces))
}
