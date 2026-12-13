package ru.dndshare.preview.characters

import ru.dndshare.preview.*

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.sylvieshare.ui.*

@Composable
internal fun CharactersPage() {
    val space = LocalSpace.current
    val nav = LocalNav.current
    val list = rememberRequest(space, cache = space.characters::cachedList) { space.characters.list() }
    var query by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if ((list.value?.chars?.size ?: 0) > 8) SearchField(query, "Найти персонажа") { query = it }
        Loaded(list) { result ->
            val groups = result.chars.filter { it.name.contains(query, true) }.groupBy { it.sourceName ?: "Персонажи" }
            if (groups.isEmpty()) ShareHint(if (query.isBlank()) "У вас пока нет персонажей." else "Ничего не найдено")
            LazyVerticalGrid(
                columns = GridCells.Adaptive(310.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                for ((name, characters) in groups) {
                    item(span = { GridItemSpan(maxLineSpan) }) { SectionHeading(name, characters.size) }
                    items(characters, key = { it.uuid }) { character ->
                        ShareTile(Modifier.fillMaxWidth(), onClick = { nav.go("/char/" + character.uuid) }) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                val values = character.data["values"].objectValue()
                                val avatar = values["ava"].objectValue().text("url").ifBlank {
                                    values["identity"].objectValue()["avatar"].objectValue().text("url")
                                }
                                Artwork(character.iconImageUrl ?: avatar, character.name, Modifier.size(74.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(character.name, style = MaterialTheme.typography.titleMedium)
                                    val role = values["classes"].arrayValue().joinToString(" / ") { it.objectValue().label() }
                                    ShareHint(listOf(values["race"].objectValue().label(), role).filter { it.isNotBlank() }.joinToString(" · "))
                                    Text(listOfNotNull(character.level.takeUnless { it == "—" }?.let { "Ур. $it" },
                                        character.sourceVersion?.let { "Редакция $it" }).joinToString("   "),
                                        color = Share.colors.highlight, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            result.sessionsByChar[character.uuid].orEmpty().forEach { ShareHint(it.name) }
                        }
                    }
                }
            }
        }
    }
}
