package ru.dndshare.preview.account

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

private fun kindName(kind: String) = when (kind) {
    "image" -> "Изображение"
    "video" -> "Видео"
    "music" -> "Музыка"
    else -> "Файл"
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
    val memory = LocalArtworkMemory.current
    val clear = rememberAction()
    var cleared by remember(cache) { mutableStateOf(false) }
    HorizontalDivider(color = Share.colors.border)
    Text("На этом устройстве",style = MaterialTheme.typography.titleMedium)
    ShareHint("В памяти хранятся открытые иконки и портреты. На устройстве также сохраняются иллюстрации справочника и модели карт. Загруженные справочники и черновики останутся после очистки.")
    if (cleared) ShareHint("Кэш изображений и моделей очищен.")
    else ShareTextButton({ clear.run { memory.clear(); cache.clear(); cleared = true } }, enabled = !clear.busy) {
        Text("Очистить кэш изображений и моделей")
    }
    Feedback(clear)
}
