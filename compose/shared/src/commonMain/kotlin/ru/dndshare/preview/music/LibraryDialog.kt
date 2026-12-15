package ru.dndshare.preview.music

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal sealed class LibraryEdit(val heading: String,val original: String?) {
    class EditAlbum(val album: Album?) : LibraryEdit(if (album == null) "Новый альбом" else "Альбом",album?.name)
    class EditTag(val tag: MusicTag?) : LibraryEdit(if (tag == null) "Новая метка" else "Метка",tag?.name)
    class EditTrack(val track: Track,val album: Album?,val tracks: List<Track>) : LibraryEdit("Трек",track.name)
}

@Composable
internal fun LibraryDialog(
    edit: LibraryEdit, shelf: MusicShelf, player: Playback, close: () -> Unit, refresh: () -> Unit,
) {
    val service = LocalSpace.current.music
    val action = rememberAction()
    var name by remember(edit) { mutableStateOf(edit.original.orEmpty()) }
    var color by remember(edit) { mutableStateOf((edit as? LibraryEdit.EditAlbum)?.album?.color) }
    var confirm by remember(edit) { mutableStateOf(false) }
    val canEdit = edit !is LibraryEdit.EditTrack || !edit.track.isSystem
    fun run(block: suspend () -> Unit) {
        action.run { block(); refresh() }
    }
    fun save(value: String?) = run {
        when (edit) {
            is LibraryEdit.EditTag -> service.updateTag(edit.tag,value)
            is LibraryEdit.EditAlbum -> service.updateAlbum(edit.album,value,color)
            is LibraryEdit.EditTrack -> {
                service.updateTrack(edit.track,value)
                if (value == null && player.state.trackId == edit.track.id) player.stop()
            }
        }
    }
    ActionMenu(asMenu=edit is LibraryEdit.EditTrack && !confirm,onDismissRequest = { if (!action.busy) close() },
        title = { ShareHeading(if (confirm) "Удалить запись?" else edit.heading) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (confirm) {
                    Text("«" + edit.original + "»")
                    if (edit is LibraryEdit.EditTrack) ShareHint("Файл будет удалён из библиотеки и всех альбомов.")
                    else ShareHint("Треки останутся в библиотеке.")
                } else {
                    if (canEdit) ShareLabeledField(name,{ name = it.take(100) },"Название")
                    else Text(name)
                    if (edit is LibraryEdit.EditAlbum) {
                        val options = listOf(null to "Без цвета","#8b5cf6" to "Фиолетовый","#d27145" to "Медный",
                            "#2d927c" to "Зелёный","#497ace" to "Синий","#c45483" to "Розовый")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            for ((key,title) in options) ShareChip(color == key,{ color = key }) { Text(title) }
                        }
                    }
                    if (edit is LibraryEdit.EditTrack) {
                        val track = edit.track
                        val album = edit.album
                        val queued = track.id == player.state.nextTrackId
                        ShareSecondaryButton({
                            player.queue(if (queued) null else track); close()
                        },enabled = !action.busy && player.ready) { Text(if (queued) "Убрать из очереди" else "Слушать следующим") }
                        if (album != null && !album.isSystem) {
                            val i = edit.tracks.indexOfFirst { it.id == track.id }
                            Row {
                                ShareTextButton({ run { service.order(album,edit.tracks,i,i-1) } },
                                    enabled = i > 0 && !action.busy) { Text("Выше") }
                                ShareTextButton({ run { service.order(album,edit.tracks,i,i+1) } },
                                    enabled = i in 0 until edit.tracks.lastIndex && !action.busy) { Text("Ниже") }
                            }
                        }
                        val mine = shelf.albums.filterNot { it.isSystem }
                        if (mine.isNotEmpty()) {
                            SectionHeading("Мои альбомы",mine.size)
                            for (row in mine) {
                                val included = row.id in track.albumIds || row.id == album?.id
                                ShareValueRow(row.name,if (included) "Убрать" else "Добавить",
                                    onClick = { run { service.link(track,row,!included) } })
                            }
                        }
                        if (shelf.tags.isNotEmpty()) {
                            SectionHeading("Метки",shelf.tags.size)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                for (row in shelf.tags) {
                                    val selected = track.tags.any { it.id == row.id }
                                    ShareChip(selected,{ run { service.tag(track,row,!selected) } },enabled = !action.busy) {
                                        Text(row.name)
                                    }
                                }
                            }
                        }
                    }
                    if (canEdit && edit.original != null)
                        ShareTextButton({ confirm = true },enabled = !action.busy) { Text("Удалить",color = Share.colors.danger) }
                }
                Feedback(action)
            }
        },
        confirmButton = {
            if (confirm) ShareButton({ save(null) },destructive = true,busy = action.busy) { Text("Удалить") }
            else if (canEdit) ShareButton({ save(name) },enabled = name.isNotBlank(),busy = action.busy) { Text("Сохранить") }
        },
        dismissButton = { ShareTextButton({ if (confirm) confirm = false else close() },enabled = !action.busy) {
            Text(if (confirm) "Отмена" else "Закрыть")
        } })
}
