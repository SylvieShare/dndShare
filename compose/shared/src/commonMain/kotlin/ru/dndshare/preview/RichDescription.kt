package ru.dndshare.preview

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.text.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.sylvieshare.ui.*

internal val markup = Regex("""<[^<>]{1,8192}>""")
internal val attribute = Regex("""([a-zA-Z-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')""")
private val entity = Regex("""&(#\d+|#x[\da-fA-F]+|nbsp|amp|lt|gt|quot|apos);""")
internal val unsafeRichContent = Regex("""<(script|style|iframe|embed|math|object|svg|template)\b[^>]*>[\s\S]*?</\1\s*>""", RegexOption.IGNORE_CASE)

internal fun decodePayload(raw: String): JsonObject? {
    if (raw.length !in 1..4096) return null
    return runCatching {
        val decoded = if (raw.startsWith("{")) raw else {
            val bytes = ByteArray(raw.length)
            var cursor = 0
            var length = 0
            while (cursor < raw.length) {
                val ch = raw[cursor++]
                if (ch == '%') {
                    bytes[length++] = raw.substring(cursor, cursor + 2).toInt(16).toByte()
                    cursor += 2
                } else {
                    require(ch.code <= 127)
                    bytes[length++] = ch.code.toByte()
                }
            }
            bytes.decodeToString(0, length, throwOnInvalidSequence = true)
        }
        // Inline payloads contain small scalar properties. Bound nesting before parsing arbitrary input.
        require(decoded.count { it == '{' || it == '[' } < 64)
        WireJson.parseToJsonElement(decoded).jsonObject
    }.getOrNull()
}

internal fun decodeEntities(value: String) = entity.replace(value) { match ->
    when (val code = match.groupValues[1]) {
        "nbsp" -> "\u00a0"
        "amp" -> "&"
        "quot" -> "\""
        "apos" -> "'"
        "lt" -> "<"
        "gt" -> ">"
        else -> {
            val number = if (code.startsWith("#x")) code.drop(2).toIntOrNull(16) else code.drop(1).toIntOrNull()
            when {
                number == null || number !in 32..0x10ffff || number in 0xd800..0xdfff -> match.value
                number < 0x10000 -> number.toChar().toString()
                else -> (0xd800 + ((number - 0x10000) shr 10)).toChar().toString() +
                    (0xdc00 + ((number - 0x10000) and 1023)).toChar()
            }
        }
    }
}

private val colorRule = Regex("""(?:^|;)\s*color\s*:\s*(#[0-9a-f]{6})\s*(?:;|$)""", RegexOption.IGNORE_CASE)
internal fun richTextColor(tag: String): String? =
    colorRule.find(richAttributes(tag)["style"].orEmpty())?.groupValues?.get(1)

internal fun inlineTarget(kind: String, data: JsonObject): String? {
    val id = data.text("id").toLongOrNull()?.takeIf { it > 0 }
    val type = data.text("typeId").toLongOrNull()?.takeIf { it > 0 }
    return when (kind) {
        "item" -> id?.let { "/handbook/item/$it" }
        "suggest" -> if (id != null && type != null) "/handbook/dictionary/$type/$id" else null
        "dice" -> data.text("formula").takeIf { it.length in 1..80 }?.let { "roll:$it" }
        else -> null
    }
}

/** No HTML engine or external resource loading. Formatting is represented by bounded text spans. */
internal fun annotatedDescription(
    raw: String, links: TextLinkStyles, context: CalculationContext = CalculationContext(),
    inline: MutableMap<String, InlineTextContent>? = null, roll:((RichRoll)->Unit)?=null,
    follow: (String) -> Unit,
): AnnotatedString = buildAnnotatedString {
    val source = expandCalculations(raw.replace(unsafeRichContent, ""),context)
    var cursor = 0
    val stack = mutableListOf<Pair<String, Int>>()
    var lastBreak = 0
    fun line() {
        if (length > lastBreak) append('\n')
        lastBreak = length
    }
    for (match in markup.findAll(source)) {
        if (match.range.first < cursor) continue
        append(decodeEntities(source.substring(cursor, match.range.first)))
        cursor = match.range.last + 1
        val tag = match.value.drop(1).dropLast(1).trim()
        val end = tag.startsWith('/')
        val name = tag.removePrefix("/").takeWhile { it.isLetterOrDigit() }.lowercase()
        if (end) {
            val index = stack.indexOfLast { it.first == name }
            if (index >= 0) {
                pop(stack[index].second)
                while (stack.size > index) stack.removeAt(stack.lastIndex)
            }
            if (name in setOf("p", "li", "tr", "div", "h1", "h2", "h3", "h4", "h5", "h6", "blockquote")) line()
            if (name == "td" || name == "th") append("   ")
            continue
        }
        if (inline != null && name == "span" && tag.contains("data-rich-node")) {
            val attrs = richAttributes(tag)
            val payload = decodePayload(attrs["data-rich-payload"].orEmpty())
            val kind = attrs["data-rich-node"].orEmpty()
            val endTag = source.indexOf("</span>", cursor, ignoreCase = true)
            if (payload != null && endTag >= cursor && source.indexOf('<', cursor) == endTag) {
                val label = decodeEntities(source.substring(cursor, endTag))
                val key = "rich-" + match.range.first
                val dice=if (kind=="dice") richRoll(payload,label) else null
                val click:()->Unit={
                    if (dice!=null) {
                        if (roll!=null) roll(dice) else follow("roll:"+dice.formula)
                    }
                }
                val node=richInlineContent(kind,payload,dice,click)
                if (node!=null || kind=="dice") {
                    if (node!=null) {
                        inline[key]=node
                        appendInlineContent(key,label.ifBlank { kind })
                        if (kind=="stat") append(label)
                    } else if (dice!=null) {
                        val tag=pushLink(LinkAnnotation.Clickable("roll:"+dice.formula,links) { click() })
                        append(dice.formula)
                        pop(tag)
                    } else append(label.ifBlank { payload.text("formula") })
                    if (kind == "dice") payload.text("average").toDoubleOrNull()?.takeIf { it.isFinite() }?.let {
                        append(" или " + payload.text("average"))
                    }
                    cursor = endTag + 7
                    continue
                }
            }
        }
        if (name == "br") { append('\n'); lastBreak = length; continue }
        if (name == "li") { line(); append("•  ") }
        if (stack.size >= 48 || tag.endsWith('/')) continue
        val style = when (name) {
            "strong", "b", "th" -> SpanStyle(fontWeight = FontWeight.Bold)
            "h1", "h2", "h3", "h4", "h5", "h6" -> SpanStyle(fontWeight=FontWeight.Bold,
                fontSize=when (name) { "h1" -> 26.sp;"h2" -> 23.sp; "h3" -> 21.sp;else -> 19.sp })
            "i", "em" -> SpanStyle(fontStyle = FontStyle.Italic)
            "s", "strike", "del" -> SpanStyle(textDecoration = TextDecoration.LineThrough)
            "u" -> SpanStyle(textDecoration = TextDecoration.Underline)
            "code" -> SpanStyle(fontFamily = FontFamily.Monospace)
            "span", "a" -> SpanStyle(color = colorFromHex(richTextColor(tag).orEmpty(), Color.Unspecified))
            else -> null
        } ?: continue
        val target = if (name == "a" || name == "span") {
            val attrs = richAttributes(tag)
            if (name == "a") attrs["href"]?.let(::appPath)
            else decodePayload(attrs["data-rich-payload"].orEmpty())?.let {
                inlineTarget(attrs["data-rich-node"].orEmpty(), it)
            }
        } else null
        val token = if (target == null) pushStyle(style)
            else pushLink(LinkAnnotation.Clickable(target, links) { follow(target) })
        stack.add(name to token)
    }
    append(decodeEntities(source.substring(cursor)))
}

internal val LocalReadingStyle = compositionLocalOf<TextStyle?> { null }

@Composable
internal fun RichDescription(
    raw:String,context:CalculationContext=CalculationContext(),source:CatalogueItem?=null,actionTitle:String="",
) {
    if (source!=null || actionTitle.isNotBlank()) {
        val origin=remember(source,actionTitle) { RichRollOrigin(source,actionTitle) }
        CompositionLocalProvider(LocalRichRollOrigin provides origin) { RichDescription(raw,context) }
        return
    }
    val groups = remember(raw) {
        if (raw.contains("<table",true) || raw.contains("<ul",true) || raw.contains("<ol",true) ||
            raw.contains("<blockquote",true))
            richSections(raw,richBlocks(raw).filter { it.block.table || it.block.list || it.block.tag=="blockquote" })
        else emptyList()
    }
    if (groups.none { it.editable!=null }) RichParagraph(raw,context) else {
        Column {
            for (group in groups) {
                val block=group.editable?.block
                if (block==null) RichParagraph(raw.substring(group.range),context)
                else if (block.tag=="blockquote") RichQuote(block.rows.single().single(),context)
                else RichGroupView(block,context)
            }
        }
    }
}

/** Only balanced quotes accepted by richBlocks reach this path. The nesting
 * limit is checked before rendering, and each call removes the outer tag. */
@Composable
private fun RichQuote(body:String,context:CalculationContext) {
    val accent=Share.colors.highlight
    val style=(LocalReadingStyle.current ?: MaterialTheme.typography.bodyLarge).copy(color=Share.colors.secondary)
    Column(Modifier.padding(vertical=8.dp).drawBehind {
        val x=1.dp.toPx()
        drawLine(accent,Offset(x,0f),Offset(x,size.height),strokeWidth=2.dp.toPx())
    }.padding(start=12.dp)) {
        CompositionLocalProvider(LocalReadingStyle provides style) { RichDescription(body,context) }
    }
}

// Forms can keep reference navigation inside a reader without replacing the active editor.
internal typealias ReferenceRow = @Composable (id:Long, fallback:String, enabled:Boolean) -> Unit
internal val LocalReferenceRow = compositionLocalOf<ReferenceRow?> { null }
internal val LocalReferenceLink=compositionLocalOf<((String)->Unit)?> { null }

@Composable
internal fun RichParagraph(raw:String,context:CalculationContext) {
    val nav = LocalNav.current
    val accent = Share.colors.highlight
    val roll=rememberDescriptionRoll()
    val referenceLink=LocalReferenceLink.current
    val (text, nodes) = remember(raw, nav, accent, context, referenceLink,roll) {
        val inline = mutableMapOf<String, InlineTextContent>()
        val formatted = annotatedDescription(raw, TextLinkStyles(SpanStyle(color = accent, textDecoration = TextDecoration.Underline)), context,inline,roll) { target ->
            // Only a fully parsed dice node may roll. Malformed markup is not a route.
            if (target.startsWith('/')) {
                if (referenceLink!=null) referenceLink(target) else nav.go(target)
            }
        }
        formatted to inline
    }
    Text(text, inlineContent = nodes, style = LocalReadingStyle.current ?: MaterialTheme.typography.bodyLarge)
}
