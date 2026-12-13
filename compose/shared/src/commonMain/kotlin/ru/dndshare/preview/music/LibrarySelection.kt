package ru.dndshare.preview.music

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun SidebarAlbums(shelf: MusicShelf,selected: Long?,choose: (Long?) -> Unit, create: () -> Unit) {
    LazyColumn(Modifier.width(296.dp).fillMaxHeight().background(Share.colors.header),
        contentPadding = PaddingValues(14.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { ShareHeading("Библиотека") }
        item { ShareValueRow("Мои треки",shelf.tracks.count { !it.isSystem }.toString(),filled = true,
            onClick = { choose(null) }) }
        item { ShareSecondaryButton(create,Modifier.fillMaxWidth()) { Text("Создать альбом") } }
        for (system in listOf(false,true)) {
            val albums = shelf.albums.filter { it.isSystem == system }
            item { SectionHeading(if (system) "Общие альбомы" else "Мои альбомы",albums.size) }
            items(albums,key = { it.id }) { row ->
                ShareTile(Modifier.fillMaxWidth(),selected = selected == row.id,onClick = { choose(row.id) }) {
                    Text(row.name)
                    ShareHint(listOfNotNull(row.author,row.licenseName,"Треков · " + row.trackCount).joinToString(" · "))
                }
            }
        }
    }
}

@Composable
internal fun BatchDialog(shelf: MusicShelf, tracks: List<Track>,close: () -> Unit,refresh: () -> Unit) {
    val service = LocalSpace.current.music
    val action = rememberAction()
    var done by remember { mutableIntStateOf(0) }
    var requested by remember { mutableIntStateOf(0) }
    fun apply(rows: List<Track>, operation: suspend (Track) -> Unit) {
        requested = rows.size
        done = 0
        action.run {
            for (row in rows) {
                operation(row)
                done++
            }
            refresh()
        }
    }
    fun dismiss() {
        if (action.busy) return
        if (requested > 0) refresh() else close()
    }
    val ready = !action.busy && requested == 0
    ShareDialog(onDismissRequest = ::dismiss,title = { ShareHeading("Выбрано треков · " + tracks.size) },text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (requested > 0) {
                ShareHint("Изменено · $done из $requested")
                Feedback(action)
            }
            if (shelf.albums.none { !it.isSystem } && shelf.tags.isEmpty()) ShareHint("Сначала создайте альбом или метку.")
            for (album in shelf.albums.filterNot { it.isSystem }) {
                Text(album.name)
                val (included,remaining) = tracks.partition { album.id in it.albumIds }
                Row {
                    ShareTextButton({ apply(remaining) { service.link(it,album,true) } },
                        enabled = ready && remaining.isNotEmpty()) { Text("Добавить · " + remaining.size) }
                    ShareTextButton({ apply(included) { service.link(it,album,false) } },
                        enabled = ready && included.isNotEmpty()) { Text("Убрать · " + included.size) }
                }
            }
            if (shelf.tags.isNotEmpty()) SectionHeading("Метки",shelf.tags.size)
            for (tag in shelf.tags) {
                Text(tag.name)
                val (included,remaining) = tracks.partition { row -> row.tags.any { it.id == tag.id } }
                Row {
                    ShareTextButton({ apply(remaining) { service.tag(it,tag,true) } },
                        enabled = ready && remaining.isNotEmpty()) { Text("Отметить · " + remaining.size) }
                    ShareTextButton({ apply(included) { service.tag(it,tag,false) } },
                        enabled = ready && included.isNotEmpty()) { Text("Снять · " + included.size) }
                }
            }
        }
    },confirmButton = { ShareTextButton(::dismiss,enabled = !action.busy) { Text("Закрыть") } })
}
