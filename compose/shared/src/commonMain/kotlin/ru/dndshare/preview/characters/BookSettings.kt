package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun BookSettings(page: SpellPage,tab: JsonObject,close: () -> Unit) {
    var attack by remember { mutableIntStateOf(tab["attack_bonus"].number()) }
    var save by remember { mutableIntStateOf(tab["save_bonus"].number()) }
    ShareDialog(onDismissRequest = close,title = { ShareHeading("Бонусы · " + tab.label()) },
        text = { Column {
            Counter("Атака",attack,-99..99) { attack = it }
            Counter("Сложность",save,-99..99) { save = it }
        } },
        confirmButton = { ShareButton({
            page.editor.edit { page.sheet.castingBonuses(tab.text("key"),attack,save) }
            close()
        },enabled = page.editor.enabled) { Text("Сохранить") } },
        dismissButton = { ShareTextButton(close) { Text("Отмена") } })
}

@Composable
internal fun BookSearch(page: SpellPage,tab: JsonObject,replace: String? = null,close: () -> Unit) {
    val space = LocalSpace.current
    val sheet = page.sheet
    val key = tab.text("key")
    var query by remember { mutableStateOf("") }
    var circle by remember { mutableIntStateOf(-1) }
    var selected by remember { mutableStateOf<CatalogueItem?>(null) }
    val request = rememberRequest(sheet.sourceVersionId) {
        val ctx = GameContext(sheet.sourceId,sheet.sourceName,requireNotNull(sheet.sourceVersionId),sheet.sourceVersion)
        val offline = space.catalogue.offline(ctx.sourceId)
        val stock = offline?.filter(ctx.sourceVersionId,5L,"") ?: space.catalogue.families(ctx,setOf(5L))
        val sources = sheet.data["settings"].objectValue()["contentSources"].objectValue()
        val known = tab["spells"].arrayValue().mapNotNull { it.referenceId() }.toSet()
        stock.filter { it.typeId == 5L && !it.hidden && it.id !in known && contentSourceEligible(it,sources) &&
            spellBookEligibility(sheet,tab,it,page.derived.items,replace.orEmpty()).isEmpty()
        }.sortedWith(compareBy({ it.data["lvl"].number() },{ it.name }))
    }
    ShareDialog(onDismissRequest = close,
        title = { ShareHeading(if (replace == null) "Добавить заклинание" else "Заменить заклинание") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SearchField(query,"Название") { query = it }
            Loaded(request) { all ->
                val circles = all.map { it.data["lvl"].number() }.distinct()
                if (circles.size > 1) LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    items(listOf(-1)+circles) { level ->
                        ShareChip(level == circle,{ circle = level }) {
                            Text(when (level) { -1 -> "Все"; 0 -> "Заговоры"; else -> level.toString() })
                        }
                    }
                }
                val rows = all.filter { (circle < 0 || it.data["lvl"].number() == circle) &&
                    (it.name+" "+it.nameEn.orEmpty()).contains(query.trim(),true) }
                if (rows.isEmpty()) ShareHint("Нет подходящих заклинаний. Проверьте ограничения класса и источники.")
                LazyColumn(Modifier.heightIn(max = 370.dp)) {
                    items(rows,key = { it.id }) { row ->
                        ShareValueRow(row.name,if (selected == row) "Выбрано" else row.data["lvl"].number().toString(),
                            filled = selected == row,onClick = { selected = row })
                    }
                }
            }
        } },
        confirmButton = { ShareButton({
            page.editor.edit { listOf(sheet.bookEntry(key,requireNotNull(selected),page.derived.items,replace)) }
            close()
        },enabled = selected != null && page.editor.enabled) { Text(if (replace == null) "Добавить" else "Заменить") } },
        dismissButton = { ShareTextButton(close) { Text("Отмена") } })
}
