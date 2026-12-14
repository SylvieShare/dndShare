package ru.dndshare.preview.sessions

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun SessionPreferences(view: SessionView, refresh: () -> Unit, teach: () -> Unit) {
    ShareSecondaryButton(teach) { Text("Пройти обучение снова") }
    val sessions = LocalSpace.current.sessions
    val action = rememberAction()
    val settings = view.session.settings
    val groups = listOf(
        "Игроки" to mapOf("players.seeClass" to "Показывать класс", "players.seeRace" to "Показывать расу",
            "players.seeHp" to "Показывать хиты", "players.openSheets" to "Открывать листы друг друга"),
        "Бой" to mapOf("combat.autoRollNpcHp" to "Бросать хиты NPC автоматически"),
        "Взаимодействия" to mapOf("interactions.items" to "Предметы","interactions.potions" to "Зелья",
            "interactions.spells" to "Заклинания"),
        "Принимать автоматически" to mapOf("autoAccept.items" to "Предметы","autoAccept.potions" to "Зелья",
            "autoAccept.spells" to "Заклинания"),
        "Кармические кубики" to mapOf("karmicDice.enabled" to "Включить", "karmicDice.separate" to "Раздельная история"),
    )
    Feedback(action)
    for ((title, keys) in groups) {
        ShareTile(Modifier.fillMaxWidth()) {
            ShareHeading(title)
            for ((key, label) in keys) {
                val value = settings[key.substringBefore('.')].objectValue()[key.substringAfter('.')]
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f))
                    ShareSwitch(value == JsonPrimitive(true), { enabled ->
                        action.run { sessions.setting(view, key, enabled); refresh() }
                    }, enabled = !action.busy)
                }
            }
        }
    }
}

@Composable
internal fun DisplaySettings(view: SessionView) {
    val sessions = LocalSpace.current.sessions
    val nav = LocalNav.current
    val action = rememberAction()
    val state = rememberRequest(view.session.uuid) { sessions.presentation(view) }
    val materials = rememberRequest(view.session.uuid) { sessions.materials(view.session.uuid) }
    ShareHeading("Экран игроков")
    ShareValueRow("Код экрана", view.session.displayCode, filled = true)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ShareSecondaryButton({ nav.go("/screen/" + view.session.displayCode) }) { Text("Открыть экран") }
        ShareSecondaryButton({ nav.go("/map-screen/" + view.session.displayCode) }) { Text("Открыть карту") }
    }
    Feedback(action)
    Loaded(state) { original ->
        var form by remember(original) { mutableStateOf(original) }
        fun set(key: String, value: JsonElement) { form = JsonObject(form + (key to value)) }
        val mode = form.text("mode")
        val modes = listOf("idle","material","combat")
        ScrollTabs(listOf("Пустой экран","Материал","Бой"), modes.indexOf(mode).coerceAtLeast(0)) {
            set("mode",JsonPrimitive(modes[it]))
            if (it != 1) set("materialId", JsonNull)
        }
        if (mode == "material") Loaded(materials) { doc ->
            EntityPicker("Материал", doc["materials"].arrayValue(), form["materialId"]) { set("materialId", it) }
        }
        ShareTile(Modifier.fillMaxWidth()) {
            for ((key, title) in listOf("visible" to "Показывать игрокам", "broadcastMusic" to "Передавать музыку",
                "showHealth" to "Показывать здоровье", "showGraveyard" to "Показывать выбывших")) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f))
                    ShareSwitch(form[key] == JsonPrimitive(true), { set(key,JsonPrimitive(it)) }, enabled = !action.busy)
                }
            }
            if (form["showHealth"] == JsonPrimitive(true)) {
                ScrollTabs(listOf("Словами","Числами"), if (form.text("healthDisplay") == "numbers") 1 else 0) {
                    set("healthDisplay",JsonPrimitive(if (it == 0) "words" else "numbers"))
                }
            }
            Counter("Масштаб, %", form["displayScale"].number(100).coerceIn(75,125), 75..125) {
                set("displayScale",JsonPrimitive(it))
            }
            ChooseRow("Эффект", listOf("none" to "Без эффекта","rain" to "Дождь","fog" to "Туман",
                "embers" to "Искры", "snow" to "Снег", "storm" to "Гроза"), listOf(form.text("effect"))) {
                set("effect",JsonPrimitive(it))
            }
            ChooseRow("Переход", listOf("cut" to "Мгновенный","fade" to "Плавный"),
                listOf(form.text("transition"))) { set("transition",JsonPrimitive(it)) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ShareButton({
                action.run { state.value = sessions.present(view, form) }
            }, enabled = form != original && (mode != "material" || form["materialId"].referenceId() != null),
                busy = action.busy) { Text("Применить") }
            ShareSecondaryButton({
                action.run {
                    val updated = sessions.present(view, JsonObject(original + ("visible" to JsonPrimitive(false))))
                    form = updated
                    state.value = updated
                }
            }, enabled = !action.busy) { Text("Затемнить экран") }
            ShareTextButton({ form = original; state.retry() }, enabled = !action.busy) { Text("Обновить") }
        }
    }
}

/** A public display can only render public projections. Never keep showing a stale page on failure. */
@Composable
internal fun PlayerDisplay(code: String, audio: @Composable (String) -> Unit) {
    val repo = LocalSpace.current.sessions
    val nav = LocalNav.current
    val snapshot = rememberRequest(code) {
        val presentation = repo.publicDisplay(code)
        val combat = if (presentation["visible"] == JsonPrimitive(true) && presentation.text("mode") == "combat")
            repo.display(code) else null
        presentation to combat
    }
    LaunchedEffect(code) { while (true) { delay(3000); if (!snapshot.loading) snapshot.retry() } }
    val data = snapshot.value
    if (snapshot.failure != null || data == null || data.first["visible"] != JsonPrimitive(true)) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            if (snapshot.failure != null) ShareTextButton(snapshot::retry) { Text("Подключиться снова") }
            else if (data == null) ShareSpinner(Modifier.size(24.dp))
        }
        return
    }
    val (state, encounter) = data
    val scale = state["displayScale"].number(100).coerceIn(75,125) / 100f
    Page {
        ShareTextButton(nav::back) { Text("Закрыть экран") }
        Display(state.text("sessionName"), 34f * scale)
        if (state["broadcastMusic"] == JsonPrimitive(true)) audio(code)
        if (state.text("mode") == "material") state["material"]?.let { raw ->
            val media = raw.objectValue()
            val url = media.text("assetUrl")
            if (url.isNotBlank() && media.text("kind") != "video")
                Artwork(url, media.text("name"), Modifier.fillMaxWidth().height(360.dp))
            Display(media.text("name"), 29f * scale)
            if (media.text("content").isNotBlank()) Text(plain(media.text("content")))
            ShareHint(media.text("caption"))
        }
        if (encounter != null) Encounter(encounter)
        state["timers"].arrayValue().filterIsInstance<JsonObject>().forEach { timer ->
            val seconds = ((timer["remainingMs"].number() + 999) / 1000).coerceAtLeast(0)
            ShareValueRow(timer.text("description"), "${seconds / 60}:" + (seconds % 60).toString().padStart(2,'0'), filled = true)
        }
    }
}
