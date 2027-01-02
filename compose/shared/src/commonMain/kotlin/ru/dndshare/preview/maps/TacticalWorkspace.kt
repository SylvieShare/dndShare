package ru.dndshare.preview.maps

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

private data class Placing(val name: String, val color: String, val size: Int, val hidden: Boolean, val move: String? = null)

@Composable
internal fun TacticalWorkspace(book: CampaignBook, map: JsonObject, back: () -> Unit) {
    val space = LocalSpace.current
    val center=remember(map.text("id")) { TableCenter() }
    val tactical = remember(map) { TacticalMap(map) }
    val state = tactical.state
    val document = tactical.document
    val image = document.text("kind") == "image"
    var modelRefresh by remember { mutableIntStateOf(0) }
    var zone by remember { mutableStateOf<DrawZone?>(null) }
    var panel by remember { mutableStateOf("") }
    var placing by remember { mutableStateOf<Placing?>(null) }
    fun save(change: () -> SheetPatch) {
        book.save(map, change)
        panel = ""
        placing = null
        zone = null
    }
    fun tap(x: Int,y: Int) {
        if (!book.ready) return
        val region = zone
        val marker = placing
        val cell = GridCell(x,y)
        if (region != null) {
            val a = region.origin
            if (a == null) zone = region.copy(origin=cell)
            else {
                book.saveTogether(map) { tactical.zone(region.name,a,cell,region.level) }
                zone = null
            }
        } else if (marker != null) save {
            val size = if (marker.move == null) marker.size/2f else
                tactical.tokens.firstOrNull { it.text("id")==marker.move }?.decimal("size",1f) ?: throw IllegalArgumentException("Жетон больше не доступен.")
            fun snap(at: Int, n: Int): Float = if (!image) at+.5f else if (size>n) n/2f
                else (kotlin.math.floor(at+1f-size/2f)+size/2f).coerceIn(size/2f,n-size/2f)
            val tx = snap(x,document["width"].number())
            val ty = snap(y,document["height"].number())
            if (marker.move != null) tactical.move(marker.move,tx,ty)
            else tactical.place(marker.name,marker.color,tx,ty,size,marker.hidden)
        }
    }
    Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ShareTextButton(back) { Text("К картам") }
            ShareTitle(map.text("name"),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
            ShareTextButton({ panel="Стол" },enabled=book.ready) { Text("Стол") }
            ShareTextButton({ book.request.retry(); modelRefresh++ }, enabled = !book.action.busy) { Text("Обновить") }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            for (name in listOf("Жетоны", "Видимость", if (image) "Сетка" else "Объекты","Зоны")) {
                ShareChip(panel == name, { panel = name }, enabled = book.ready) { Text(name) }
            }
        }
        val tool = placing
        val region = zone
        if (region != null) Row(verticalAlignment = Alignment.CenterVertically) {
            ShareHint(if (region.origin==null) "Укажите первую клетку" else "Укажите противоположный угол", Modifier.weight(1f))
            ShareTextButton({ zone = null }) { Text("Отмена") }
        } else if (tool != null) Row(verticalAlignment = Alignment.CenterVertically) {
            ShareHint(tool.name + " · выберите клетку", Modifier.weight(1f))
            ShareTextButton({ placing = null }) { Text("Отмена") }
        } else ShareHint(if (state.flag("fog")) "Туман включён" else "Туман выключен")
        if (image) MapImage(map,book.view.session.uuid,false,Modifier.weight(1f).fillMaxWidth(),region?.origin,::tap,center)
        else {
            val models = rememberRequest(space, cache = space.maps::cachedModels) { space.maps.models() }
            val initial=remember(models) { modelRefresh }
            LaunchedEffect(models,modelRefresh) { if (modelRefresh!=initial) models.retry() }
            Loaded(models) { list ->
                val catalogue = remember(list) { list.associateBy { it.id } }
                val display = book.request.value?.data?.get("display").objectValue()
                val isLive = display.flag("visible") && display.text("mapId")==map.text("id")
                val cameras = CameraControls(book.ready,write={ patch -> save { patch } },
                    broadcast = { pose,sceneId ->
                        book.action.run {
                            try {
                                space.sessions.showMap(book.view,display,map.text("id"),true,pose,sceneId)
                            } finally { book.request.retry() }
                        }
                    }, liveId=if (isLive) display["camera"].objectValue().text("sceneId") else null)
                val fog = remember(document,state) {
                    BattleFog.from(document,state)?.grid?.takeUnless { it.cleared }
                }
                MapPlan(tactical.scene,Modifier.weight(1f).fillMaxWidth(),catalogue,cameras=cameras,fog=fog,center=center,modelRefresh=models.revision,place=::tap)
            }
        }
    }
    if (panel=="Стол") TableSettings(book,map,center) { panel="" }
    else if (panel.isNotBlank()) ShareDialog(onDismissRequest = { panel = "" }, title = { ShareHeading(panel) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                when (panel) {
                    "Жетоны" -> {
                        if (image || document.text("kind") == "tiles") {
                            var name by remember { mutableStateOf("") }
                            var color by remember { mutableStateOf("#a38bfc") }
                            var size by remember { mutableIntStateOf(2) }
                            var hidden by remember { mutableStateOf(false) }
                            ShareLabeledField(name, { name = it.take(100) }, "Название жетона")
                            Tint(color) { color = it }
                            Counter("Размер · " + size / 2f, size, 1..16) { size = it }
                            Option("Скрытый", hidden) { hidden = it }
                            ShareButton({
                                zone = null; placing = Placing(name.trim(), color, size, hidden); panel = ""
                            }, enabled = name.isNotBlank() && tactical.tokens.size < 250) { Text("Поставить жетон") }
                        }
                        SectionHeading("На карте",tactical.tokens.size)
                        for (token in tactical.tokens) key(token.text("id")) {
                            val id = token.text("id")
                            var confirming by remember { mutableStateOf(false) }
                            Text(token.text("name").ifBlank { "Жетон" }, color = token.tint())
                            FlowRow {
                                ShareTextButton({
                                    zone = null; placing = Placing(token.text("name"),"",1,false,id); panel = ""
                                }) { Text("Перенести") }
                                ShareTextButton({ save { tactical.hide(id,!token.flag("hidden")) } }) {
                                    Text(if (token.flag("hidden")) "Открыть" else "Скрыть")
                                }
                                ShareTextButton({
                                    if (confirming) save { tactical.remove(id) } else confirming = true
                                }) { Text(if (confirming) "Подтвердить" else "Убрать", color = Share.colors.danger) }
                            }
                        }
                    }
                    "Видимость" -> {
                        Option("Туман карты",state.flag("fog")) { save { tactical.fog(it) } }
                        if (state.flag("fog")) {
                            Visibility("По умолчанию",state.text("defaultVisibility")) { save { tactical.visibility(null,it) } }
                            for (zone in document.rows("zones")) {
                                val id = zone.text("id")
                                Visibility(zone.text("name"),tactical.zones.text(id).ifBlank { "hidden" }) {
                                    save { tactical.visibility(id,it) }
                                }
                            }
                        }
                        for (area in document.rows("areas")) {
                            val id = area.text("id")
                            Text(area.text("name"),color = area.tint())
                            Option("Скрыть область",area.flag("hidden")) { save { tactical.area(id,"hidden",it) } }
                            Option("Туман области",area.flag("fog")) { save { tactical.area(id,"fog",it) } }
                        }
                    }
                    "Зоны" -> {
                        var name by remember { mutableStateOf("") }
                        var level by remember { mutableStateOf("hidden") }
                        ShareLabeledField(name,{ name=it.take(100) },"Название зоны")
                        Visibility("Видимость",level) { level=it }
                        ShareHint("Укажите две угловые клетки. Зоны управляют видимостью при включённом тумане.")
                        ShareButton({
                            zone=DrawZone(name.trim(),level);placing=null;panel=""
                        },enabled=name.isNotBlank() && document.rows("zones").size<200) { Text("Выбрать на карте") }
                        for (row in document.rows("zones")) key(row.text("id")) {
                            var confirm by remember { mutableStateOf(false) }
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Text(row.text("name"),Modifier.weight(1f))
                                ShareTextButton({
                                    if (!confirm) confirm = true else {
                                        book.saveTogether(map) { tactical.removeZone(row.text("id")) }
                                        panel=""
                                    }
                                }) { Text(if (confirm) "Подтвердить" else "Убрать",color=Share.colors.danger) }
                            }
                        }
                    }
                    "Сетка" -> CalibrateImage(tactical,::save)
                    "Объекты" -> {
                        val targets = tactical.scene.rows("objects").filter { it.text("kind") in interactiveProps }
                        if (targets.isEmpty()) ShareHint("Нет объектов с переключением.")
                        for (item in targets) ShareValueRow(
                            props[item.text("kind")].orEmpty() + " · " + item.text("x") + " × " + item.text("y"),
                            if (item.flag("open")) "Вкл." else "Выкл.",
                            onClick = { save { tactical.toggle(item.text("id")) } })
                    }
                }
            }
        }, confirmButton = { ShareTextButton({ panel = "" }) { Text("Закрыть") } })
}

@Composable
private fun Visibility(name: String, selected: String, change: (String) -> Unit) {
    Text(name)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        for ((key, title) in listOf("hidden" to "Скрыто","explored" to "Изучено","visible" to "Открыто")) {
            ShareChip(selected == key, { change(key) }) { Text(title) }
        }
    }
}
