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
internal fun DisplaySettings(view: SessionView, display: SessionDisplay, connectedScreens: Int?) {
    val sessions = LocalSpace.current.sessions
    val screen = publicScreenLink(view.session.displayCode)
    val map = publicScreenLink(view.session.displayCode,map=true)
    val action = display.action
    val materials = rememberRequest(sessions,view.session.uuid) { sessions.story(view).materials() }
    var draft by remember(view.session.uuid) { mutableStateOf(PresentationDraft()) }
    ShareHeading("Экран игроков")
    ShareValueRow("Код экрана", view.session.displayCode, filled = true, trailing = {
        Spacer(Modifier.width(10.dp))
        Text(
            "Экранов показа · ${connectedScreens ?: "—"}",
            color = Share.colors.muted,
            style = MaterialTheme.typography.labelSmall,
        )
    })
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        PublicScreenActions(screen, "Экран показа", "Копировать ссылку на экран показа")
        PublicScreenActions(map, "Карта", "Копировать ссылку на экран карты")
    }
    Feedback(action)
    Loaded(display.state) { original ->
        val active = original["material"].objectValue().text("name")
        val status = when {
            !original.isShowing() -> "Экран затемнён"
            active.isNotBlank() -> "На экране"
            original.text("mode") == "combat" -> "Бой"
            else -> "Пустой экран"
        }
        ShareValueRow(status,active,filled=true)
        DisplayCommands(display,original)
        val form=draft.form(original)
        fun set(key: String, value: JsonElement) { draft=draft.set(original,key,value) }
        val conflict=draft.conflicts(original)
        val mode = form.text("mode")
        val modes = listOf("idle","material","combat")
        ScrollTabs(listOf("Пустой экран","Материал","Бой"), modes.indexOf(mode).coerceAtLeast(0)) {
            val next=modes[it]
            draft=draft.chooseOutput(original,next,if (next=="material") form["materialId"] ?: JsonNull else JsonNull)
        }
        val selected=(original["material"] as? JsonObject)?.takeIf { it["id"]==form["materialId"] }
            ?: materials.value?.get("materials").arrayValue().filterIsInstance<JsonObject>()
                .firstOrNull { it["id"]==form["materialId"] }
        if (mode == "material") Loaded(materials) { doc ->
            EntityPicker("Материал", doc["materials"].arrayValue(), form["materialId"]) { draft=draft.chooseOutput(original,"material",it) }
        }
        ShareTile(Modifier.fillMaxWidth()) {
            for ((key, title) in listOf("broadcastMusic" to "Передавать музыку",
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
        if (conflict) ShareHint("Оформление изменилось в другом окне. Проверьте черновик перед применением.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ShareButton({
                display.apply(form,selected) { draft=PresentationDraft() }
            }, enabled = display.ready && draft.changed(original) && !conflict &&
                (mode != "material" || selected!=null && !materials.loading),
                busy = action.busy) { Text("Применить") }
            if (conflict) ShareTextButton({ draft=draft.rebase(original) },enabled=display.ready) {
                Text("Оставить мой черновик")
            }
            if (draft.changed(original)) ShareTextButton({ draft=PresentationDraft() },enabled=!action.busy) {
                Text("Сбросить черновик")
            }
            ShareTextButton({ display.refresh();materials.retry() },enabled=!action.busy) { Text("Обновить") }
        }
    }
}
