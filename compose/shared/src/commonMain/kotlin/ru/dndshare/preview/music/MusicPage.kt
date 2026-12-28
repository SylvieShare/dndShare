package ru.dndshare.preview.music

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal fun clock(seconds: Double): String {
    val n = seconds.toInt().coerceAtLeast(0)
    return "${n/60}:" + (n%60).toString().padStart(2,'0')
}

@Composable
internal fun MusicPage(view: SessionView? = null,active: Boolean = true,open: () -> Unit = {}) {
    if (view != null && !view.master) return
    val playback = rememberPlayback(view)
    if (!active) { MiniPlayer(playback,open);return }
    val music = LocalSpace.current.music
    val picker = LocalUploads.current
    val action = rememberAction()
    val library = rememberRequest(music) { music.library() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var albumId by rememberSaveable { mutableStateOf<Long?>(null) }
    var tagId by rememberSaveable { mutableStateOf<Long?>(null) }
    val wide = LocalWindow.current == ShareWindow.Desktop
    var selecting by remember(albumId,tagId,tab) { mutableStateOf(false) }
    var selected by remember(albumId,tagId,tab) { mutableStateOf(emptySet<Long>()) }
    var range by remember(selecting,albumId,tagId,tab,query) { mutableStateOf(false) }
    var anchor by remember(selecting,albumId,tagId,tab,query) { mutableStateOf<Long?>(null) }
    var batch by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<LibraryEdit?>(null) }
    Row(Modifier.fillMaxSize()) {
        if (wide) library.value?.let { shelf ->
            SidebarAlbums(shelf,albumId,{ albumId = it; tagId = null; tab = 0; query = "" },
                { editing = LibraryEdit.EditAlbum(null) })
        }
        val motion = Modifier.sharePageTransition(Triple(tab, albumId, tagId), tab)
        Column(Modifier.weight(1f).fillMaxHeight(),verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ScrollTabs(listOf("Мои треки","Альбомы","Метки"),tab) {
                tab = it; albumId = null; tagId = null; query = ""
            }
            Loaded(library) { shelf ->
                val album = shelf.albums.firstOrNull { it.id == albumId }
                val tag = shelf.tags.firstOrNull { it.id == tagId }
                val ordered = rememberRequest(album?.id,library.value,library.revision) {
                    if (album != null) music.tracks(album.id) else shelf.tracks
                }
                val tracks = ordered.value.orEmpty().filter { t ->
                    if (tag != null) t.tags.any { it.id == tag.id } else album != null || !t.isSystem
                }
                LaunchedEffect(ordered.value,album) {
                    if (album != null && ordered.value != null) playback.albumOrder(album.id,ordered.value.orEmpty())
                }
                val shown = tracks.filter { it.name.contains(query.trim(),true) ||
                    it.tags.any { tag -> tag.name.contains(query.trim(),true) } }
                val controls = tab == 0 || album != null || tag != null
                val isReady = playback.ready && !action.busy && !library.loading
                fun refresh() { library.retry() }
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (playback.state.trackId != null) Player(playback,shelf)
                    playback.error?.let { Text(it,color = Share.colors.danger) }
                    playback.transmission?.let { ShareHint(it) }
                    if (playback.retryAvailable || playback.setupFailed) {
                        ShareTextButton(playback::retry) { Text("Повторить") }
                    }
                    if (album != null || tag != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ShareIconButton({ albumId = null; tagId = null; query = "" }) {
                                Icon(painterResource(Res.drawable.lucide_arrow_left),"Назад")
                            }
                            ShareTitle(album?.name ?: tag?.name.orEmpty(),Modifier.weight(1f),style = MaterialTheme.typography.titleMedium)
                            if (album?.isSystem == false) ShareTextButton({ editing = LibraryEdit.EditAlbum(album) }) { Text("Изменить") }
                            if (tag != null) ShareTextButton({ editing = LibraryEdit.EditTag(tag) }) { Text("Изменить") }
                        }
                        if (album?.isSystem == true) {
                            val credit = listOfNotNull(album.author,album.licenseName).joinToString(" · ")
                            if (credit.isNotEmpty()) ShareHint(credit)
                        }
                    }
                    Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { SearchField(query,"Поиск по библиотеке") { query = it } }
                        if (controls && tracks.isNotEmpty()) ShareIconButton({
                            selecting = !selecting
                            selected = emptySet()
                        }) { Icon(painterResource(Res.drawable.lucide_circle_check),"Выбрать треки",
                            tint = if (selecting) Share.colors.highlight else Share.colors.muted) }
                        if (album == null && tag == null) ShareIconButton({
                            when (tab) {
                                1 -> editing = LibraryEdit.EditAlbum(null)
                                2 -> editing = LibraryEdit.EditTag(null)
                                else -> if (picker != null) action.run {
                                    when (val status = picker.upload(UploadKind.Audio).status) {
                                        204 -> Unit
                                        in 200..299 -> refresh()
                                        413 -> throw Problem(status,"Максимальный размер файла — 50 МБ.")
                                        400 -> throw Problem(status,"Выберите аудиофайл.")
                                        else -> throw Problem(status,"Не удалось загрузить аудиофайл.")
                                    }
                                }
                            }
                        }, enabled = isReady && (tab != 0 || picker != null)) {
                            Icon(painterResource(Res.drawable.lucide_plus),listOf("Загрузить аудио","Создать альбом","Создать метку")[tab])
                        }
                    }
                    if (selecting) Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment = Alignment.CenterVertically) {
                        ShareTextButton({ selected = shown.map { it.id }.toSet();anchor=null;range=false }) {
                            Text("Все")
                        }
                        ShareTextButton({ range=!range;anchor=null }) {
                            Text(if (!range) "Диапазон" else if (anchor==null) "От…" else "До…")
                        }
                        ShareTextButton({ batch = true },enabled = isReady && selected.isNotEmpty()) {
                            Text("Действия · " + selected.size)
                        }
                        ShareTextButton({ selecting = false; selected = emptySet() }) { Text("Отмена") }
                    }
                    if (batch) BatchDialog(shelf,tracks.filter { it.id in selected },{ batch = false }) {
                        batch = false; selecting = false; selected = emptySet(); refresh()
                    }
                    Feedback(action)
                }
                if (controls) Loaded(ordered) {
                    val rows = shown
                    val listState = rememberLazyListState()
                    val drag = remember(listState,album?.id,rows) { AlbumDrag(listState) }
                    val canMove = album!=null && !album.isSystem && query.isBlank() && rows.size>1 &&
                        !selecting && isReady && !ordered.loading
                    if (canMove) ShareHint(if (drag.moving) "Позиция · " + (drag.to+1) else "Удерживайте трек, чтобы переместить его.",
                        Modifier.padding(horizontal=12.dp))
                    LazyColumn(Modifier.weight(1f).then(motion).albumDrag(drag,canMove) { from,to ->
                        if (album!=null && from in rows.indices && to in rows.indices) action.run {
                            music.order(album,rows,from,to)
                            ordered.retry()
                        }
                    },state=listState,contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (rows.isEmpty()) item { ShareHint("Нет подходящих треков.") }
                        itemsIndexed(rows,key = { _,row -> row.id }) { index,row ->
                            val current = playback.state.trackId == row.id
                            val moving = drag.moving
                            val highlighted = when { moving -> index==drag.to;selecting -> row.id in selected;else -> current }
                            ShareTile(Modifier.fillMaxWidth(),selected=highlighted,onClick = {
                                if (selecting && range) {
                                    selected=selected + trackRange(rows,anchor,row.id)
                                    if (anchor==null) anchor=row.id else { range=false;anchor=null }
                                } else if (selecting) selected = if (row.id in selected) selected - row.id else selected + row.id
                                else if (isReady) {
                                    if (current && playback.phase == AudioPhase.Loading) playback.stop()
                                    else if (current) playback.toggle()
                                    else playback.play(row,tracks,album)
                                }
                            },padding = PaddingValues(horizontal = 12.dp,vertical = 5.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(row.name,maxLines = 2,overflow = TextOverflow.Ellipsis)
                                        val info = buildList {
                                            if (current && playback.phase == AudioPhase.Loading) add("Загрузка…")
                                            if (drag.from==index) add("Перемещение")
                                            if (playback.state.nextTrackId == row.id) add("Далее")
                                            if (row.isSystem) add("Общий")
                                            addAll(row.tags.map { it.name })
                                        }.joinToString(" · ")
                                        if (info.isNotBlank()) ShareHint(info)
                                    }
                                    row.durationSec?.let { ShareHint(clock(it.toDouble())) }
                                    ShareIconButton({ editing = LibraryEdit.EditTrack(row,album,tracks) }) {
                                        Icon(painterResource(Res.drawable.lucide_ellipsis),"Действия с треком")
                                    }
                                }
                            }
                        }
                    }
                } else if (tab == 1) {
                    val rows = shelf.albums.filter { it.name.contains(query.trim(),true) }
                    LazyColumn(Modifier.weight(1f).then(motion),contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (rows.isEmpty()) item { ShareHint("Здесь пока нет альбомов.") }
                        items(rows,key = { it.id }) { row ->
                            ShareTile(Modifier.fillMaxWidth(),onClick = { albumId = row.id; query = ""; if (wide) tab = 0 }) {
                                Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    val tint = row.color?.removePrefix("#")?.toIntOrNull(16)
                                    Box(Modifier.size(42.dp).background(if (tint == null) Share.colors.accent
                                        else Color(tint or 0xff000000.toInt()),MaterialTheme.shapes.small),contentAlignment = Alignment.Center) {
                                        Text(row.name.take(1),color = Color.White)
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(row.name)
                                        ShareHint((if (row.isSystem) "Общий альбом" else "Мой альбом") + " · " + row.trackCount)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    val rows = shelf.tags.filter { it.name.contains(query.trim(),true) }
                    LazyColumn(Modifier.weight(1f).then(motion),contentPadding = PaddingValues(12.dp)) {
                        if (rows.isEmpty()) item { ShareHint("Добавьте метку кнопкой «+».") }
                        items(rows,key = { it.id }) { row ->
                            ShareValueRow(row.name,shelf.tracks.count { row in it.tags }.toString(),filled = true,
                                onClick = { tagId = row.id; query = "" })
                        }
                    }
                }
                editing?.let { edit ->
                    LibraryDialog(edit,shelf,playback, { editing = null }, {
                        editing = null
                        refresh()
                    })
                }
            }
        }
    }
}

@Composable
private fun Player(playback: Playback,shelf: MusicShelf) {
    val state = playback.state
    val track = shelf.tracks.firstOrNull { it.id == state.trackId } ?: return
    var expanded by remember { mutableStateOf(false) }
    var seeking by remember(track.id) { mutableStateOf<Float?>(null) }
    val max = playback.duration.toFloat().coerceAtLeast(1f)
    val time = seeking ?: state.positionSec.toFloat().coerceIn(0f,max)
    ShareTile(Modifier.fillMaxWidth(),padding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),gap = 0.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(track.name,Modifier.weight(1f),maxLines = 1,overflow = TextOverflow.Ellipsis)
            ShareIconButton({ expanded = !expanded }) { Icon(painterResource(Res.drawable.lucide_settings),"Настроить звук") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            ShareHint(clock(time.toDouble()))
            Slider(time,{ seeking = it },Modifier.weight(1f).padding(horizontal = 8.dp),
                enabled = playback.duration > 0 && playback.phase != AudioPhase.Loading,valueRange = 0f..max,
                onValueChangeFinished = { seeking?.let { playback.seek(it.toDouble()) }; seeking = null })
            ShareHint(clock(playback.duration))
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),verticalAlignment = Alignment.CenterVertically) {
            ShareTextButton({ playback.skip(-1) }) { Text("Назад") }
            ShareButton({ if (playback.phase == AudioPhase.Loading) playback.stop() else playback.toggle() }) {
                Text(when (playback.phase) { AudioPhase.Loading -> "Загрузка"; AudioPhase.Playing -> "Пауза"; else -> "Играть" })
            }
            ShareTextButton({ playback.skip(1) }) { Text("Далее") }
            ShareTextButton(playback::stop) { Text("Стоп") }
        }
    }
    if (expanded) ActionMenu(onDismissRequest = { expanded = false },title = { ShareHeading("Настройки звука") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            ShareHint("Громкость · " + (state.volume*100).toInt() + "%")
            Slider(state.volume,{ playback.level(it,false) },onValueChangeFinished = { playback.level(playback.state.volume) })
            var fading by remember { mutableFloatStateOf(state.crossfadeDurSec) }
            ShareHint("Переход между треками · $fading с")
            Slider(fading,{ fading = it },valueRange = 0f..15f, steps = 29, onValueChangeFinished = { playback.fade(fading) })
            ShareValueRow("Повтор",if (state.loopMode == "track") "Трек" else "Очередь",onClick = playback::repeating)
            if (playback.broadcasting) ShareHint("Звук передаётся на экран игроков.")
            else if (playback.view != null) ShareValueRow("Звук мастера",if (playback.muted) "Выкл." else "Вкл.", onClick = playback::mute)
            val next = shelf.tracks.firstOrNull { it.id == state.nextTrackId }
            if (next != null) ShareValueRow("Далее",next.name,onClick = { playback.queue(null) })
        } },confirmButton = { ShareTextButton({ expanded = false }) { Text("Готово") } })
}
