package ru.dndshare.preview.account

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal fun GuideResult.sourceLabel(sources: List<GameSource>): String {
    if (sourceKey == "unassigned") return "Сессия без системы"
    for (source in sources) {
        if (sourceKey == "source:" + source.id) return if (source.name == "DND5e") "D&D 5e" else source.name
        source.versions.find { sourceKey == "edition:" + it.id }?.let { return source.context(it).caption() }
    }
    return "Источник недоступен"
}

@Composable
internal fun Guides(library: AccountLibrary, sources: List<GameSource>) {
    val request = rememberRequest(library) { library.tutorials() }
    val action = rememberAction()
    var notice by remember { mutableStateOf("") }
    ShareHeading("Обучение")
    Text("Прогресс сохраняется отдельно для каждой системы, редакции, роли и устройства.")
    ShareHint("Здесь можно включить повторный показ при следующем открытии в клиенте с поддержкой обучения.")
    Feedback(action)
    if (notice.isNotBlank()) Text(notice, color = Share.colors.success)
    Loaded(request) { results ->
        if (results.isEmpty()) ShareHint("Сохранённых результатов пока нет.")
        else SectionHeading("Сохранённые результаты", results.size)
        for (row in results) {
            val name = when (row.flowId) {
                "character" -> "Лист персонажа"
                "session-player" -> "Сессия игрока"
                "session-dm" -> "Сессия мастера"
                else -> continue
            }
            val device = if (row.device == "mobile") "Телефон" else "Компьютер"
            val source = row.sourceLabel(sources)
            HorizontalDivider(color = Share.colors.border)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(name, style = MaterialTheme.typography.titleMedium)
                    ShareHint("$source · $device")
                    ShareHint(if (row.status == "completed") "Пройдено" else "Пропущено")
                }
                ShareSecondaryButton({
                    notice = ""
                    action.run {
                        library.reset(row)
                        request.value = results - row
                        notice = "Повторный показ включён · $name · $source · $device"
                    }
                }, enabled = !action.busy) { Text("Показать снова") }
            }
        }
    }
}

internal fun formatBytes(bytes: Long?): String {
    if (bytes == null || bytes < 0) return "Неизвестно"
    val units = listOf("Б", "КБ", "МБ", "ГБ", "ТБ")
    var index = 0
    var divisor = 1L
    while (index < units.lastIndex && bytes / divisor >= 1024) { divisor *= 1024; index++ }
    val whole = bytes / divisor
    val decimals = ((bytes % divisor) * 10 + divisor / 2) / divisor
    val number = when (decimals) {
        0L -> whole.toString()
        10L -> (whole + 1L).toString()
        else -> "$whole,$decimals"
    }
    return "$number " + units[index]
}

private fun kindName(kind: String) = when (kind) {
    "image" -> "Изображение"
    "video" -> "Видео"
    "music" -> "Музыка"
    else -> "Файл"
}

@Composable
private fun UsageChart(data: FileUsage) {
    val colors = Share.colors
    val segments = data.breakdown.orEmpty().filter { it.bytes > 0 }
    fun tint(key: String) = when (key) {
        "image" -> colors.accent
        "video" -> colors.info
        "music" -> colors.success
        else -> colors.muted
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.widthIn(max = 160.dp).weight(1f, fill = false).aspectRatio(1f),
            contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = Stroke(width = size.minDimension * .095f)
                val diameter = size.minDimension - stroke.width
                val at = Offset(stroke.width / 2, stroke.width / 2)
                val bounds = Size(diameter, diameter)
                drawArc(colors.raised, 0f, 360f, false, at, bounds, style = stroke)
                var angle = -90f
                for (part in segments) {
                    val arc = (360.0 * part.bytes / data.usedBytes.coerceAtLeast(1)).toFloat().coerceIn(0f, 360f)
                    drawArc(tint(part.kind), angle, (arc - 2f).coerceAtLeast(.3f), false, at, bounds, style = stroke)
                    angle += arc
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(formatBytes(data.usedBytes), style = MaterialTheme.typography.titleMedium)
                ShareHint("занято")
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            for (part in segments) {
                Text(part.label, color = tint(part.kind), style = MaterialTheme.typography.labelLarge)
                ShareHint(formatBytes(part.bytes))
            }
        }
    }
}

@Composable
internal fun StoragePanel(library: AccountLibrary, compact: Boolean) {
    val request = rememberRequest(library) { library.storage() }
    var limit by rememberSaveable { mutableIntStateOf(30) }
    Loaded(request) { data ->
        val stats: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ShareValueRow("Всего файлов", data.fileCount.toString(), filled = true)
                ShareValueRow("Учтено места", formatBytes(data.usedBytes), filled = true)
                if (data.unknownFileCount > 0) {
                    val n = data.unknownFileCount
                    val noun = if (n % 10 == 1 && n % 100 != 11) "файла" else "файлов"
                    Text("Для $n $noun размер пока не удалось определить.",
                        color = Share.colors.warning, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (compact) {
            UsageChart(data)
            stats()
        } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Box(Modifier.weight(1.3f)) { UsageChart(data) }
            Box(Modifier.weight(1f)) { stats() }
        }
        HorizontalDivider(color = Share.colors.border)
        SectionHeading("Ваши загрузки", data.fileCount)
        ShareHint("Изображения, видео и музыка, сохранённые в вашем аккаунте.")
        val files = data.files.orEmpty()
        if (files.isEmpty()) Text("Загрузок пока нет")
        for (file in files.take(limit)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val label = kindName(file.kind)
                Artwork(file.url.takeIf { file.kind == "image" }, label, Modifier.size(44.dp))
                Column(Modifier.weight(1f)) {
                    Text(file.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    ShareHint(listOf(label, file.createdAt.take(10)).filter { it.isNotBlank() }.joinToString(" · "))
                }
                ShareHint(formatBytes(file.fileSize))
            }
        }
        if (files.size > limit) ShareTextButton({ limit += 30 }) { Text("Показать ещё") }
    }
    val cache = LocalSpace.current.artwork
    val clear = rememberAction()
    var cleared by remember(cache) { mutableStateOf(false) }
    HorizontalDivider(color = Share.colors.border)
    Text("На этом устройстве",style = MaterialTheme.typography.titleMedium)
    ShareHint("Здесь сохраняются небольшие иллюстрации открытых записей и модели карт. Загруженные справочники и черновики останутся после очистки.")
    if (cleared) ShareHint("Кэш изображений и моделей очищен.")
    else ShareTextButton({ clear.run { cache.clear(); cleared = true } }, enabled = !clear.busy) {
        Text("Очистить кэш изображений и моделей")
    }
    Feedback(clear)
}
