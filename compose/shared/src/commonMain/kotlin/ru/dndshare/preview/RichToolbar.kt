package ru.dndshare.preview

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
private fun Tool(label: String, icon: DrawableResource, enabled: Boolean = true, run: () -> Unit) {
    ShareIconButton(run, Modifier.size(36.dp), enabled = enabled) {
        Icon(painterResource(icon), label, Modifier.size(17.dp))
    }
}

@Composable
internal fun RichToolbar(
    marks: Set<Decoration>, canUndo: Boolean, canRedo: Boolean, history: (Boolean) -> Unit,
    selection: TextRange, format: (Decoration?, TextRange) -> Unit, paint: (String?, TextRange) -> Unit,
    insert: (String, TextRange) -> Unit, blocks: (() -> Unit)?, paragraph: (String, TextRange) -> Unit,
) {
    // A focusable popup can collapse the field selection before the command runs.
    var savedRange by remember { mutableStateOf(TextRange.Zero) }
    var palette by remember { mutableStateOf(false) }
    var paragraphs by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    // A pointer press can blur the text field before clickable receives up.
    // Keep the range only for this gesture. Keyboard commands use the live caret.
    val latest by rememberUpdatedState(selection)
    var pressed by remember { mutableStateOf<TextRange?>(null) }
    fun range() = pressed ?: latest
    val track = Modifier.pointerInput(Unit) {
        try {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                pressed = latest
                do {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                } while (event.changes.any { it.pressed })
                pressed = null
            }
        } finally { pressed = null }
    }
    FlowRow(Modifier.fillMaxWidth().then(track), horizontalArrangement = Arrangement.spacedBy(2.dp),
        itemVerticalAlignment = Alignment.CenterVertically) {
        for ((style, label) in listOf(Decoration.Bold to "Жирный", Decoration.Italic to "Курсив",
            Decoration.Underline to "Подчёркнутый")) {
            val active = style in marks
            Box(Modifier.size(36.dp).clip(MaterialTheme.shapes.small)
                .then(if (active) Modifier.background(Share.colors.selection) else Modifier)
                .semantics { contentDescription = label; selected = active }
                .clickable { format(style, range()) }, contentAlignment = Alignment.Center) {
                Text(label.take(1), fontSize = 15.sp, color = if (active) Share.colors.highlight else Share.colors.text,
                    fontWeight = if (style == Decoration.Bold) FontWeight.Bold else FontWeight.Normal,
                    fontStyle = if (style == Decoration.Italic) FontStyle.Italic else FontStyle.Normal,
                    textDecoration = if (style == Decoration.Underline) TextDecoration.Underline else TextDecoration.None)
            }
        }
        VerticalDivider(Modifier.height(18.dp), color = Share.colors.outline)
        if (blocks != null) Box {
            ShareTextButton({ savedRange = range(); paragraphs = true }, Modifier.height(36.dp)) {
                Text("Абзац", fontSize = 12.sp)
                Icon(painterResource(Res.drawable.lucide_chevron_right), null, Modifier.size(14.dp).rotate(90f))
            }
            if (paragraphs) ShareActionMenu({ paragraphs = false }, width = 224.dp) {
                for ((tag, label) in listOf("p" to "Обычный текст", "h1" to "Заголовок 1",
                    "h2" to "Заголовок 2", "h3" to "Заголовок 3", "blockquote" to "Цитата")) {
                    ShareActionItem(label, onClick = { paragraphs = false; paragraph(tag, savedRange) })
                }
                ShareMenuDivider()
                ShareActionItem("Списки и таблицы", onClick = { paragraphs = false; blocks() })
            }
        }
        Box {
            Tool("Цвет текста", Res.drawable.lucide_palette, !range().collapsed) { savedRange = range(); palette = true }
            if (palette) ShareActionMenu({ palette = false }, width = 228.dp) {
                FlowRow(Modifier.padding(6.dp)) {
                    for (hex in listOf("#bdaaff", "#68b9ff", "#60d6ab", "#ffcd76", "#ff8989")) {
                        Box(Modifier.size(40.dp).clickable { paint(hex, savedRange); palette = false }.padding(9.dp)
                            .background(colorFromHex(hex, Share.colors.text), MaterialTheme.shapes.small))
                    }
                }
                ShareActionItem("Сбросить цвет", onClick = { paint(null, savedRange); palette = false })
            }
        }
        Tool("Вставить ссылку", Res.drawable.lucide_link) { insert("link", range()) }
        Tool("Формула броска", Res.drawable.lucide_dices) { insert("dice", range()) }
        Tool("Расчёт", Res.drawable.lucide_calculator) { insert("calculation", range()) }
        Tool("Предмет", Res.drawable.lucide_box) { insert("item", range()) }
        Tool("Термин", Res.drawable.lucide_book_open_check) { insert("suggest", range()) }
        Box {
            Tool("Другие инструменты", Res.drawable.lucide_ellipsis) { savedRange = range(); more = true }
            if (more) ShareActionMenu({ more = false }) {
                ShareActionItem("Показатель", onClick = { more = false; insert("stat", savedRange) })
                ShareActionItem("Зачёркнутый", onClick = { more = false; format(Decoration.Strike, savedRange) })
                ShareActionItem("Код", onClick = { more = false; format(Decoration.Code, savedRange) })
                ShareActionItem("Очистить оформление", onClick = { more = false; format(null, savedRange) })
            }
        }
        Tool("Отменить ввод", Res.drawable.lucide_undo_2, canUndo) { history(false) }
        Tool("Повторить ввод", Res.drawable.lucide_redo_2, canRedo) { history(true) }
    }
}
