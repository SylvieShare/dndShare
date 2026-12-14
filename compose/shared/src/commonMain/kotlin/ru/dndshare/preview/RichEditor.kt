package ru.dndshare.preview

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun DescriptionField(
    value: String, label: String, minLines: Int = 3, limit: Int = 20000,
    enabled: Boolean = true, change: (String) -> Unit,
) {
    var editing by remember { mutableStateOf(false) }
    val rich = remember(value) { markup.containsMatchIn(value) }
    if (rich) {
        Column(Modifier.fillMaxWidth().background(Share.colors.raised,MaterialTheme.shapes.small)
            .clickable(enabled) { editing = true }.padding(12.dp)) {
            Kicker(label)
            Text(plain(value).ifBlank { "Изменить описание" },maxLines = 5,overflow = TextOverflow.Ellipsis)
            if (enabled) ShareTextButton({ editing = true }) { Text("Изменить текст") }
        }
    } else {
        ShareField(decodeEntities(value),{ next ->
            val html = escapedContent(next)
            if (html.length <= limit) change(html)
        },
            Modifier.fillMaxWidth(),enabled = enabled,minLines = minLines,maxLines = 10,label = { Text(label) },
            trailingIcon = {
                ShareIconButton({ editing=true },enabled = enabled) {
                    Icon(painterResource(Res.drawable.lucide_pencil),"Форматирование",Modifier.size(18.dp))
                }
            })
    }
    if (editing) RichEditor(value,label,limit,{ editing=false }) {
        change(it)
        editing=false
    }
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
                color = if (part.atom != null) color else Color.Unspecified,
                background = if (part.atom != null) color.copy(alpha = .14f) else Color.Unspecified,
                fontFamily = if (Decoration.Code in marks) FontFamily.Monospace else null,
                fontWeight = if (Decoration.Bold in marks) FontWeight.Bold else null,
                fontStyle = if (Decoration.Italic in marks) FontStyle.Italic else null,
                textDecoration = decoration,
            ),at,at+part.text.length)
        }
    }
    TransformedText(result,OffsetMapping.Identity)
}

@Composable
internal fun RichEditor(value: String,label: String,limit: Int,close: () -> Unit,inline:Boolean=false,apply: (String) -> Unit) {
    val initial = remember { richDocument(value) }
    var document by remember { mutableStateOf(initial) }
    var field by remember { mutableStateOf(TextFieldValue(initial.text,TextRange(initial.text.length))) }
    var undo by remember { mutableStateOf(listOf<Step>()) }
    var redo by remember { mutableStateOf(listOf<Step>()) }
    var element by remember { mutableStateOf<EditElement?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var tab by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf(false) }
    val changed = document != initial
    val current = remember(document) { if (changed) document.html() else value }
    val selection = field.selection
    fun leave() { if (changed) confirm = true else close() }
    fun set(next: RichDocument, input: TextFieldValue) {
        if (document != next) {
            undo = (undo+Step(document,selection)).takeLast(40)
            redo = emptyList()
        }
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
        document = target.doc
        field = TextFieldValue(document.text,target.selection)
        failure = null
    }
    ShareDialog(onDismissRequest = ::leave, title = { ShareHeading(label) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding(),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ScrollTabs(if (inline) listOf("Текст","Просмотр") else listOf("Текст","Просмотр","Блоки"),tab) { tab=it }
                if (tab==1) RichDescription(current)
                else if (tab==2 && !inline) {
                    RichStructure(current,limit) { html ->
                        update {
                            val parsed=richDocument(html)
                            val next=if (parsed.html()==html) parsed else RichDocument(emptyList(),html)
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
                        RichDescription(document.preserved)
                    }
                    val formats = listOf("Ж" to Decoration.Bold,"К" to Decoration.Italic,"Ч" to Decoration.Underline,
                        "З" to Decoration.Strike,"Код" to Decoration.Code,"Очистить" to null)
                    val names = listOf("Жирный","Курсив","Подчёркнутый","Зачёркнутый","Код","Очистить оформление")
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        formats.forEachIndexed { index, (title,style) ->
                            ShareTextButton({ update { set(document.decorate(selection.min,selection.max,style),field) } },
                                Modifier.semantics { contentDescription = names[index] },enabled = !selection.collapsed) {
                                Text(title,fontWeight = if (index==0) FontWeight.Bold else null,
                                    fontStyle = if (index==1) FontStyle.Italic else null,
                                    textDecoration = when(index) {
                                        2 -> TextDecoration.Underline
                                        3 -> TextDecoration.LineThrough
                                        else -> null
                                    })
                            }
                        }
                    }
                    val accent = Share.colors.highlight
                    val highlight = remember(document,accent) { document.highlight(accent) }
                    ShareSelectionField(field,{ next ->
                        update {
                            require(next.text.length<=limit) { "Сократите текст до $limit символов." }
                            set(document.change(next.text),next)
                        }
                    },Modifier.fillMaxWidth(),minLines = 4,maxLines = 10,visualTransformation = highlight,
                        placeholder = { Text("Введите текст") })
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        ShareTextButton({ history(false) },enabled=undo.isNotEmpty()) { Text("Отменить") }
                        ShareTextButton({ history(true) },enabled=redo.isNotEmpty()) { Text("Повторить") }
                    }
                    ShareHint("Выделите фразу для оформления или вставьте элемент в позицию курсора.")
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                        for ((kind,name) in elementNames) ShareChip(false,{
                            element = EditElement(kind,selection.min,selection.max)
                        }) { Text(name) }
                    }
                    for ((pos,part) in document.ranges()) {
                        val atom = part.atom ?: continue
                        Row {
                            ShareTextButton({
                                element = EditElement(atom.kind,pos,pos+part.text.length,atom)
                            },Modifier.weight(1f),enabled=atom.kind in elementNames) {
                                Text(atom.label,maxLines=2,overflow=TextOverflow.Ellipsis)
                            }
                            ShareTextButton({
                                val next = document.atom(pos,pos+part.text.length,null)
                                set(next,TextFieldValue(next.text,TextRange(pos)))
                            }) { Text("Убрать",color=Share.colors.danger) }
                        }
                    }
                    failure?.let { Text(it,color=Share.colors.danger) }
                }
                if (value != current && current.length > limit)
                    Text("С учётом разметки превышен лимит $limit символов.",color=Share.colors.danger)
            }
        },
        confirmButton = { ShareButton({ apply(current) },enabled=changed && current.length<=limit) { Text("Применить") } },
        dismissButton = { ShareTextButton(::leave) { Text("Назад") } })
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
