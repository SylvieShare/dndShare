package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

private val gameActions = listOf("backdoor" to "Бэкдор","cloak" to "Плащ","control" to "Контроль",
    "eyedee" to "Расшифровка","pathfinder" to "Первопроходец","slide" to "Соскользнуть",
    "zap" to "Разряд")

@Composable
internal fun RedNetwork(actor: RedPlay,editor: SheetEditor,allowed: Boolean,roll: (JsonObject)->Unit) {
    val deck = actor.deck
    val current = deck.current
    fun name(row: JsonObject) = actor.catalogue[row.text("key")]?.name ?: row.text("key")
    ShareTile(Modifier.fillMaxWidth()) {
        ShareHeading(current?.let(::name) ?: "Кибердека не выбрана")
        if (editor.enabled && !deck.connected && deck.decks.isNotEmpty()) {
            val options = deck.decks.map { it.text("uid") to name(it) } +
                if (deck.programs.isEmpty() && current!=null) listOf("" to "Снять кибердеку") else emptyList()
            ChooseRow("Кибердека",options,listOfNotNull(current?.text("uid"))) { key ->
                editor.edit { deck.select(key.ifBlank { null }) }
            }
        }
        ShareValueRow("Интерфейс","Ранг " + deck.rank)
        if (deck.connected) ShareValueRow("Действия",deck.remaining.toString()+" / "+deck.actions,filled=true)
        else ShareHint("Вне NET-сцены")
        if (editor.owner && current!=null) {
            ShareButton({ editor.edit { deck.toggle() } },enabled=editor.enabled && (deck.rank>0 || deck.connected)) {
                Text(if (deck.connected) "Отключиться" else "Подключиться")
            }
            if (deck.connected) {
                ShareSecondaryButton({ editor.edit { deck.turn() } },enabled=editor.enabled) { Text("Новый ход") }
                FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    for ((mode,title) in gameActions) ShareTextButton({ roll(buildJsonObject {
                        put("kind","interface");put("mode",mode);put("title",title)
                    }) },enabled=allowed && deck.remaining>0 &&
                        (mode!="slide" || deck.net["slideUsed"]!=JsonPrimitive(true))) { Text(title) }
                }
            }
        }
    }
    ShareHeading("Программы · " + deck.slots + " / " + deck.capacity)
    if (editor.enabled && !deck.connected && current!=null && deck.available.isNotEmpty()) {
        ChooseRow("Загрузить",deck.available.map { it.text("uid") to name(it) },emptyList()) { id ->
            editor.edit { deck.load(id) }
        }
    }
    for (row in deck.programs) {
        val uid = row.text("uid")
        val item = actor.catalogue[row.text("key")]
        val active = row["active"]==JsonPrimitive(true)
        val destroyed = row["destroyed"]==JsonPrimitive(true)
        val kind = item?.facts?.text("programClass").orEmpty()
        val maximum = item?.facts?.get("rez").number()
        val value = row["rez"].number()
        ShareTile(Modifier.fillMaxWidth(),selected=active) {
            ShareValueRow(name(row),if (destroyed) "Уничтожена" else if(active) "Активна" else "Загружена")
            item?.data?.text("description")?.takeIf { it.isNotBlank() }?.let { RichDescription(it) }
            if (editor.enabled && !destroyed && maximum>0)
                Counter("REZ",value,0..maximum) { editor.edit { deck.rez(uid,it) } }
            else ShareValueRow("REZ",value.toString())
            if (editor.owner) {
                if (!deck.connected) ShareTextButton({ editor.edit { deck.unload(uid) } },
                    enabled=editor.enabled) { Text("Выгрузить") }
                else if (kind.endsWith("attacker")) ShareButton({ roll(buildJsonObject {
                    val ice=kind=="antiprogramattacker"
                    put("kind","interface");put("mode","program");put("entryUid",uid)
                    put("targetType",if (ice) "blackIce" else "netrunner")
                    if (ice) deck.net["nodeUid"]?.let { put("targetNodeUid",it) }
                    put("title",name(row))
                }) },enabled=allowed && deck.remaining>0 && !destroyed && row["usedThisTurn"]!=JsonPrimitive(true)) {
                    Text("Бросок программы")
                } else ShareSecondaryButton({ editor.edit { deck.activate(uid) } },enabled=editor.enabled &&
                    deck.remaining>0 && !destroyed && (active || row["usedThisTurn"]!=JsonPrimitive(true))) {
                    Text(if (active) "Отключить" else "Активировать")
                }
            }
        }
    }
    if (editor.owner && deck.rank>0) ShareSecondaryButton({
        roll(buildJsonObject { put("kind","interface");put("mode","scanner");put("title","Сканер") })
    },enabled=allowed) { Text("Сканер") }
    KnownRooms(actor,editor,allowed,roll)
}
