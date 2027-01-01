package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
    if (view.master && settings["karmicDice"].objectValue()["enabled"]==JsonPrimitive(true)) {
        val repo=LocalSpace.current.chronicle
        val scales=rememberRequest(view.session.uuid,settings) { repo.scales(view) }
        ShareTile(Modifier.fillMaxWidth()) {
            ShareHeading("Кармические кубики")
            Loaded(scales) { rows ->
                for(row in rows) {
                    val value=(row["balance"] as? JsonPrimitive)?.floatOrNull ?: 0f
                    Text(row.text("name")+" · "+value)
                    LinearProgressIndicator(progress={((value+6f)/12f).coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth())
                }
                if(rows.isEmpty()) ShareHint("История бросков пока пуста.")
            }
            ShareTextButton(scales::retry) { Text("Обновить шкалы") }
        }
    }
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
    val screen = publicScreenLink(view.session.displayCode)
    val map = publicScreenLink(view.session.displayCode,map=true)
    val action = rememberAction()
    val state = rememberRequest(view.session.uuid) { sessions.presentation(view) }
    val materials = rememberRequest(view.session.uuid) { sessions.story(view).materials() }
    ShareHeading("Экран игроков")
    ShareValueRow("Код экрана", view.session.displayCode, filled = true)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ShareSecondaryButton(screen.open) { Text("Открыть экран") }
        ShareSecondaryButton(map.open) { Text("Открыть карту") }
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
        val selected=materials.value?.get("materials").arrayValue().filterIsInstance<JsonObject>()
            .firstOrNull { it["id"]==form["materialId"] }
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
                action.run { state.value = sessions.present(view, form, selected) }
            }, enabled = form != original && (mode != "material" || selected!=null && !materials.loading),
                busy = action.busy) { Text("Применить") }
            ShareSecondaryButton({
                action.run {
                    val updated = sessions.present(view, JsonObject(original + ("visible" to JsonPrimitive(false))))
                    form = updated
                    state.value = updated
                }
            }, enabled = !action.busy) { Text("Затемнить экран") }
            ShareTextButton({ form = original; state.retry(); materials.retry() }, enabled = !action.busy) { Text("Обновить") }
        }
    }
}
