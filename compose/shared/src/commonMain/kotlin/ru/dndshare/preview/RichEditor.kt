package ru.dndshare.preview

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

/** The open panel is a separate transaction. Its draft can survive recreation
 * without changing the enclosing field until the user applies it. */
internal class RichPanelDraft {
    var html by mutableStateOf<String?>(null)
}

private fun exactDocument(html:String):RichDocument {
    val parsed=richDocument(html)
    return if (parsed.html()==html) parsed else RichDocument(emptyList(),html)
}

@Composable
internal fun DescriptionField(
    value: String, label: String, minLines: Int = 3, limit: Int = 20000,
    enabled: Boolean = true, panel:RichPanelDraft?=null, change: (String) -> Unit,
) {
    if (!enabled) {
        Kicker(label)
        RichDescription(value)
        return
    }
    RichEditor(value, label, limit, close = {}, embedded = true, minLines = minLines, panel = panel, apply = change)
}

private data class EditElement(val kind: String,val start: Int,val end: Int,val existing: RichAtom? = null)
private data class Step(val doc: RichDocument,val selection: TextRange)

private fun RichDocument.highlight(color: Color) = VisualTransformation { incoming ->
    if (incoming.text != text) return@VisualTransformation TransformedText(incoming,OffsetMapping.Identity)
    val result = buildAnnotatedString {
        append(incoming)
        for ((at,part) in ranges()) {
            val marks = part.marks
            val underline = Decoration.Underline in marks
            val strike = Decoration.Strike in marks
            val decoration = when {
                strike && underline -> TextDecoration.combine(listOf(TextDecoration.LineThrough,TextDecoration.Underline))
                underline -> TextDecoration.Underline
                strike -> TextDecoration.LineThrough
                else -> null
            }
            addStyle(SpanStyle(
                fontSize = when (block) {
                    "h1" -> 26.sp
                    "h2" -> 23.sp
                    "h3" -> 21.sp
                    else -> androidx.compose.ui.unit.TextUnit.Unspecified
                },
                color = if (part.atom != null) color else colorFromHex(part.color.orEmpty(), Color.Unspecified),
                background = if (part.atom != null) color.copy(alpha = .14f) else Color.Unspecified,
                fontFamily = if (Decoration.Code in marks) FontFamily.Monospace else null,
                fontWeight = if (Decoration.Bold in marks || block.startsWith("h")) FontWeight.Bold else null,
                fontStyle = if (Decoration.Italic in marks) FontStyle.Italic else null,
                textDecoration = decoration,
            ),at,at+part.text.length)
        }
    }
    TransformedText(result,OffsetMapping.Identity)
}

@Composable
internal fun RichEditor(
    value:String,label:String,limit:Int,close:()->Unit,inline:Boolean=false,embedded:Boolean=false,
    minLines:Int=4,panel:RichPanelDraft?=null,quoteDepth:Int=0,apply:(String)->Unit,
) {
    var initialSource by remember { mutableStateOf(value) }
    val initial = remember(initialSource) { richDocument(initialSource) }
    val restored=remember { if (embedded) null else panel?.html?.let(::exactDocument) }
    var expanded by remember { mutableStateOf(embedded && panel?.html!=null) }
    var typing by remember { mutableStateOf<Set<Decoration>?>(null) }
    var emitted by remember { mutableStateOf(value) }
    var document by remember { mutableStateOf(restored ?: initial) }
    var field by remember { mutableStateOf(TextFieldValue(document.text,TextRange(document.text.length))) }
    var undo by remember { mutableStateOf(
        if (restored!=null && restored!=initial) listOf(Step(initial,TextRange(initial.text.length))) else emptyList()
    ) }
    var redo by remember { mutableStateOf(listOf<Step>()) }
    var element by remember { mutableStateOf<EditElement?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var tab by remember { mutableIntStateOf(if (!inline && document.preserved.isNotEmpty() && richBlocks(document.preserved).isNotEmpty()) 2 else 0) }
    var confirm by remember { mutableStateOf(false) }
    val changed = document != initial && (document.text.isNotEmpty() || initial.text.isNotEmpty() || document.preserved != initial.preserved)
    val current = remember(document, initialSource) { if (changed) document.html() else initialSource }
    val selection = field.selection
    val currentMarks = typing ?: remember(document,selection) { document.marksAt(selection) }
    fun leave() { if (changed) confirm = true else close() }
    fun emit(next: RichDocument) {
        if (!embedded) {
            if (panel!=null) panel.html=if (next==initial) null else next.html()
            return
        }
        val html = if (next == initial) initialSource else next.html()
        require(html.length <= limit || html == initialSource) { "С учётом разметки превышен лимит $limit символов." }
        emitted = html
        apply(html)
    }
    LaunchedEffect(value) {
        if (embedded && value != emitted) {
            emitted = value
            initialSource = value
            tab = 0
            document = richDocument(value)
            expanded = false
            element = null
            field = TextFieldValue(document.text, TextRange(document.text.length))
            undo = emptyList()
            redo = emptyList()
            typing = null
        }
    }
    fun set(next: RichDocument, input: TextFieldValue) {
        if (document != next) {
            emit(next)
            undo = (undo+Step(document,selection)).takeLast(40)
            redo = emptyList()
        }
        if (field.text == input.text && field.selection != input.selection) typing = null
        field = input
        document = next
        failure = null
    }
    fun update(op: () -> Unit) {
        try { op() } catch (e: IllegalArgumentException) { failure = e.message ?: "Проверьте выделение." }
    }
    fun history(forward: Boolean) {
        val target = (if (forward) redo else undo).lastOrNull() ?: return
        val before = Step(document,selection)
        if (forward) { redo = redo.dropLast(1); undo = undo + before }
        else { undo = undo.dropLast(1); redo = redo + before }
        emit(target.doc)
        typing = null
        document = target.doc
        field = TextFieldValue(document.text,target.selection)
        failure = null
    }
    val body: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (embedded) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Kicker(label, 11) }
                ShareIconButton({ expanded = true }, Modifier.size(36.dp)) {
                    Icon(painterResource(Res.drawable.lucide_maximize_2), "Развернуть редактор", Modifier.size(17.dp))
                }
            } else ScrollTabs(if (inline) listOf("Текст", "Просмотр") else listOf("Текст", "Просмотр", "Блоки"), tab) { tab = it }
            if (tab==1) CompositionLocalProvider(LocalSheetFormula provides null) { RichDescription(current) }
            else if (tab==2 && !inline) {
                RichStructure(current,limit,quoteDepth) { html ->
                    update {
                        val next=exactDocument(html)
                        set(next,TextFieldValue(next.text,TextRange(next.text.length)))
                    }
                }
                Row {
                    ShareTextButton({ history(false) },enabled=undo.isNotEmpty()) { Text("Отменить") }
                    ShareTextButton({ history(true) },enabled=redo.isNotEmpty()) { Text("Повторить") }
                }
                failure?.let { Text(it,color=Share.colors.danger) }
            } else {
                if (document.preserved.isNotEmpty()) {
                    ShareHint(if(inline) "Исходное оформление сохранится. Текст будет добавлен в конце."
                        else "Меняйте списки, таблицы и разделы во вкладке «Блоки». Здесь можно дописать абзац.")
                    CompositionLocalProvider(LocalSheetFormula provides null) { RichDescription(document.preserved) }
                }
                RichToolbar(
                    marks = currentMarks,
                    canUndo = undo.isNotEmpty(), canRedo = redo.isNotEmpty(),
                    history = ::history, selection = selection,
                    format = { style, range ->
                        if (range.collapsed) {
                            val marks = currentMarks
                            typing = when {
                                style == null -> emptySet()
                                style in marks -> marks - style
                                else -> marks + style
                            }
                        } else update { set(document.decorate(range.min, range.max, style), field.copy(selection = range)) }
                    },
                    paint = { color, range ->
                        update { set(document.paint(range.min, range.max, color), field.copy(selection = range)) }
                    },
                    insert = { kind, range -> element = EditElement(kind, range.min, range.max) },
                    blocks = if (inline || quoteDepth>0) null else ({ tab = 2 }),
                    paragraph = { tag, range ->
                        update {
                            val start = document.text.lastIndexOf('\n', range.min - 1) + 1
                            val end = document.text.indexOf('\n', range.max).takeIf { it >= 0 } ?: document.text.length
                            if (start == 0 && end == document.text.length) {
                                set(document.copy(block = tag), field)
                            } else {
                                val html = document.formatParagraph(start, end, tag)
                                set(RichDocument(emptyList(), html), TextFieldValue(""))
                                tab = 2
                            }
                        }
                    },
                )
                val accent = Share.colors.highlight
                val highlight = remember(document,accent) { document.highlight(accent) }
                val inputFocus=remember { FocusRequester() }
                val keyboard=LocalSoftwareKeyboardController.current
                val scope=rememberCoroutineScope()
                val interaction=remember(document) { InsertionInteraction(document) }
                SideEffect { interaction.caret=selection.takeIf { it.collapsed }?.start }
                ShareSelectionField(field,{ next ->
                    interaction.caret=next.selection.takeIf { it.collapsed && field.text==next.text }?.start
                    update {
                        require(next.text.length<=limit) { "Сократите текст до $limit символов." }
                        set(document.change(next.text, typing, field.selection, next.selection),next)
                    }
                },Modifier.fillMaxWidth().focusRequester(inputFocus).insertionTaps(interaction),minLines = minLines,maxLines = if (embedded) maxOf(minLines, 10) else 18,visualTransformation = highlight,
                    placeholder = { Text("Введите текст") })
                RichInsertionBar(interaction,selection,
                    select={ range ->
                        inputFocus.requestFocus()
                        set(document,field.copy(selection=range,composition=null))
                        // Selection should reveal the reference without opening a new IME session over its actions.
                        scope.launch { withFrameNanos { }; keyboard?.hide() }
                    },
                    edit={ entry ->
                        element=EditElement(entry.atom.kind,entry.range.min,entry.range.max,entry.atom)
                    },
                    remove={ entry ->
                        update {
                            val next=document.atom(entry.range.min,entry.range.max,null)
                            set(next,TextFieldValue(next.text,TextRange(entry.range.min)))
                        }
                    })
                failure?.let { Text(it,color=Share.colors.danger) }
            }
            if (current.length > limit) Text("С учётом разметки превышен лимит $limit символов.", color = Share.colors.danger)
            if (embedded && tab == 2) ShareTextButton({ tab = 0 }) { Text("К тексту") }
        }
    }
    if (embedded) {
        body()
        if (expanded) RichEditor(current,label,limit,{ panel?.html=null; expanded=false },panel=panel) { html ->
            val next=exactDocument(html)
            set(next, TextFieldValue(next.text, TextRange(next.text.length)))
            panel?.html=null
            tab = if (next.preserved.isNotEmpty() && !inline) 2 else 0
            expanded = false
        }
    } else FormDialog(onDismissRequest = ::leave, title = { ShareHeading(label) },
        scrollable = true, text = body,
        confirmButton = { ShareButton({ apply(current) },enabled=changed && current.length<=limit) { Text("Применить") } },
        dismissButton = { ShareTextButton(::leave) { Text("Отмена") } })
    element?.let { edit ->
        RichElementDialog(edit.kind,edit.existing,document.text.substring(edit.start,edit.end),{ element = null }) { atom ->
            update {
                val next = document.atom(edit.start,edit.end,atom)
                set(next,TextFieldValue(next.text,TextRange(edit.start+atom.label.length)))
            }
            element = null
        }
    }
    if (confirm) ShareDialog(onDismissRequest = { confirm=false },title = { ShareHeading("Отменить правки текста?") },
        confirmButton = { ShareButton(close,destructive=true) { Text("Отменить правки") } },
        dismissButton = { ShareTextButton({ confirm=false }) { Text("Продолжить") } })
}
