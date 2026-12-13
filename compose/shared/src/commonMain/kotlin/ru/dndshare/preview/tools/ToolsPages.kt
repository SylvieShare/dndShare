package ru.dndshare.preview.tools

import ru.dndshare.preview.*

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.sylvieshare.ui.*

@Composable
internal fun MusicPage() {
    val services = LocalSpace.current.services
    val media = LocalMedia.current
    val request = rememberRequest(services) { services.tracks() }
    val action = rememberAction()
    var active by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    DisposableEffect(media) { onDispose { media.stop() } }
    Page {
        SearchField(query, "Найти трек") { query = it }
        Feedback(action)
        Loaded(request) { data ->
            val tracks = data["tracks"].arrayValue().map { it.jsonObject }.filter { it.label().contains(query, true) }
            if (tracks.isEmpty()) ShareHint("Нет подходящих треков")
            for (track in tracks) {
                val id = track.text("id")
                ShareValueRow(track.label(), if (id == active) "Стоп" else "Слушать", filled = true, onClick = {
                    action.run {
                        if (id == active) { media.stop(); active = "" }
                        else { media.play(services.track(id)); active = id }
                    }
                })
            }
        }
    }
}

@Composable
internal fun AdminPage() {
    val space = LocalSpace.current
    if (space.user?.roles?.contains("ADMIN") != true) return
    var tab by remember { mutableIntStateOf(0) }
    val service = space.services
    val request = rememberRequest(tab) {
        when (tab) {
            0 -> service.stats()
            1 -> service.users()
            2 -> service.reports()
            else -> service.logs()
        }
    }
    Column {
        ScrollTabs(listOf("Статистика", "Пользователи", "Заявки", "Журнал"), tab) { tab = it }
        Page {
            Loaded(request) { doc ->
                if (tab == 0) {
                    for ((key, label) in mapOf("users" to "Пользователи", "characters" to "Персонажи",
                        "templates" to "Шаблоны", "baseItems" to "Общие записи", "userItems" to "Личные записи",
                        "baseSuggests" to "Словари", "logs" to "Журнал")) ShareValueRow(label, doc.text(key), filled = true)
                } else {
                    val rows = doc[listOf("", "users", "reports", "logs")[tab]].arrayValue()
                    if (rows.isEmpty()) ShareHint("Записей нет.")
                    rows.forEach { raw ->
                        val row = raw.objectValue()
                        ShareTile(Modifier.fillMaxWidth()) {
                            Text(row.text("login").ifBlank { row.label() }.ifBlank { row.text("path") }.ifBlank { "№" + row.text("id") })
                            ShareHint(row.text("description").ifBlank { row.text("desc") }.ifBlank { row.text("createdAt") })
                        }
                    }
                }
            }
        }
    }
}
