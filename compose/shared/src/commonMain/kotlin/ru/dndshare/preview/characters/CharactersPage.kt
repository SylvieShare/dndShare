package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlin.time.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.redRoleSummary
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

private fun Character.who(roles: Map<String,String>): String {
    val values = data["values"].objectValue()
    val career=redRoleSummary(values,roles)
    if (career.isNotBlank()) return career
    val classes = values["classes"].arrayValue().joinToString(" / ") { it.objectValue().label() }
    return listOf(values["race"].objectValue().label(),classes).filter(String::isNotBlank).joinToString(" · ")
}

private fun Character.changed(): String {
    val at = runCatching { Instant.parse(changedAt) }.getOrNull() ?: return ""
    val ago = Clock.System.now() - at
    return when {
        ago.inWholeMinutes < 1 -> "Только что"
        ago.inWholeHours < 1 -> "${ago.inWholeMinutes} мин назад"
        ago.inWholeDays < 1 -> "${ago.inWholeHours} ч назад"
        ago.inWholeDays < 7 -> "${ago.inWholeDays} дн назад"
        else -> changedAt.take(10).split('-').reversed().joinToString(".")
    }
}

@Composable
private fun CharacterListSkeleton() {
    LazyVerticalGrid(columns=GridCells.Adaptive(440.dp),
        modifier=Modifier.fillMaxWidth().padding(top=if(LocalWindow.current==ShareWindow.Phone)16.dp else 20.dp).semantics { contentDescription="Загружаем персонажей" },
        horizontalArrangement=Arrangement.spacedBy(16.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
        items(3) {
            ShareTile(padding=PaddingValues(12.dp)) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                    ShareSkeleton(Modifier.size(84.dp,100.dp))
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        ShareSkeleton(Modifier.fillMaxWidth(.7f).height(18.dp))
                        ShareSkeleton(Modifier.height(12.dp))
                        ShareSkeleton(Modifier.fillMaxWidth(.5f).height(12.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun CharacterListNotice(title:String,detail:String,button:String,click:()->Unit) {
    Box(Modifier.fillMaxWidth().padding(top=24.dp),contentAlignment=Alignment.TopCenter) {
        ShareTile(Modifier.widthIn(max=460.dp).fillMaxWidth(),padding=PaddingValues(20.dp)) {
            Text(title,fontWeight=FontWeight.Bold,fontSize=18.sp)
            ShareHint(detail)
            ShareButton(click,Modifier.align(Alignment.End)) { Text(button) }
        }
    }
}

@Composable
internal fun CharactersPage() {
    val space = LocalSpace.current
    val nav = LocalNav.current
    val list = rememberRequest(space, cache = space.characters::cachedList) { space.characters.list() }
    val action = rememberAction()
    var query by rememberSaveable { mutableStateOf("") }
    var removing by remember { mutableStateOf<Character?>(null) }
    val mobile = LocalWindow.current == ShareWindow.Phone
    val padding = if (mobile) 12.dp else 20.dp
    Column(Modifier.fillMaxSize().padding(horizontal = padding)) {
        if ((list.value?.chars?.size ?: 0) > 8 || query.isNotBlank()) SearchField(query,"Найти персонажа") { query = it }
        Feedback(action)
        if (list.value==null && list.loading) CharacterListSkeleton()
        else if (list.value==null && list.failure!=null) {
            CharacterListNotice("Не удалось загрузить персонажей",list.failure.orEmpty(),"Повторить",list::retry)
        } else Loaded(list) { result ->
            val withRoles = result.chars.any { "roles" in it.data["values"].objectValue() }
            val roles = if (!withRoles) emptyMap() else rememberRequest(Unit) {
                redCore().roles.associate { it.text("key") to it.text("name") }
            }.value.orEmpty()
            val groups = result.chars.filter { it.name.contains(query.trim(), true) }.groupBy { it.sourceId }
                .values.sortedWith(compareBy({ it.first().sourceId == null },{ it.first().sourceName.orEmpty().lowercase() }))
            if (groups.isEmpty()) {
                if (result.chars.isEmpty()) CharacterListNotice("У вас пока нет персонажей",
                    "Создайте первый лист. Его можно будет открыть с любого устройства.","Создать персонажа") {
                    nav.go("/chars/new")
                } else CharacterListNotice("Ничего не найдено","Попробуйте другое имя.","Сбросить поиск") { query="" }
                return@Loaded
            }
            LazyVerticalGrid(columns = GridCells.Adaptive(440.dp),contentPadding = PaddingValues(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                groups.forEachIndexed { index,characters ->
                    val name = characters.first().sourceName?.takeIf(String::isNotBlank) ?: "Без системы"
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Row(Modifier.padding(top = if (index == 0) (if (mobile) 16.dp else 20.dp) else 12.dp,bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            Text(name,color = Share.colors.secondary,fontSize = 15.sp,lineHeight = 19.sp,fontWeight = FontWeight.Bold)
                            Text(characters.size.toString(),Modifier.background(Share.colors.selection,MaterialTheme.shapes.small)
                                .padding(horizontal = 6.dp,vertical = 1.dp),color = Share.colors.highlight,
                                fontSize = 11.sp,lineHeight = 14.sp)
                        }
                    }
                    items(characters,key = { it.uuid }) { row ->
                        val sessions = result.sessionsByChar[row.uuid].orEmpty().ifEmpty { row.sessions }
                        CharacterCard(row,roles,sessions,!action.busy,
                            clone = { action.run { space.characters.clone(row.uuid); list.retry() } },
                            remove = { removing = row })
                    }
                }
            }
        }
        removing?.let { row ->
            ShareDialog(onDismissRequest = { removing = null },title = { ShareHeading("Удалить персонажа?") },
                text = { Text("Лист «" + row.name + "» будет удалён из аккаунта.") },
                confirmButton = { ShareButton({
                    removing = null
                    action.run { space.characters.delete(row); list.retry() }
                },destructive = true) { Text("Удалить") } },
                dismissButton = { ShareTextButton({ removing = null }) { Text("Отмена") } })
        }
    }
}

@Composable
internal fun CharacterFace(url: String?,name: String,modifier: Modifier) {
    if (!url.isNullOrBlank()) Artwork(url, name, modifier, fit = true, character = true)
    else Box(modifier,contentAlignment = Alignment.Center) {
        Text(name.take(1).uppercase(),fontWeight = FontWeight.Bold,fontSize = 19.sp,color = Share.colors.highlight)
    }
}

@Composable
private fun CharacterCard(
    row: Character, roles: Map<String,String>, sessions: List<CharacterSession>, enabled: Boolean,
    clone: () -> Unit, remove: () -> Unit,
) {
    val nav = LocalNav.current
    val values = row.data["values"].objectValue()
    val portrait = values["ava"].objectValue().text("url").ifBlank {
        values["identity"].objectValue()["avatar"].objectValue().text("url")
    }
    var menu by remember { mutableStateOf(false) }
    val date = remember(row.changedAt) { row.changed() }
    ShareTile(Modifier.fillMaxWidth().padding(bottom = 16.dp),onClick = { nav.go("/char/" + row.uuid) },
        padding = PaddingValues(0.dp)) {
        Box(Modifier.fillMaxWidth().heightIn(min = 124.dp)) {
            Row(Modifier.padding(12.dp),horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                CharacterFace(row.iconImageUrl ?: portrait,row.name,Modifier.size(84.dp).align(Alignment.CenterVertically))
                Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(row.name,Modifier.padding(end = 34.dp),fontWeight = FontWeight.SemiBold,fontSize = 15.sp,
                        lineHeight = 19.sp,maxLines = 2,overflow = TextOverflow.Ellipsis)
                    val who = row.who(roles)
                    if (who.isNotBlank()) Text(who,color = Share.colors.secondary,fontSize = 12.sp,lineHeight = 16.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (row.level != "—") Text("Ур. " + row.level,
                            Modifier.background(Share.colors.selection,MaterialTheme.shapes.extraSmall)
                                .padding(horizontal = 6.dp,vertical = 1.dp),color = Share.colors.highlight,
                            style = MaterialTheme.typography.labelSmall)
                        row.sourceVersion?.let { Text("Редакция $it",color = Share.colors.highlight,
                            style = MaterialTheme.typography.labelSmall) }
                        if (date.isNotEmpty()) Text(date,color = Share.colors.muted,style = MaterialTheme.typography.labelSmall)
                    }
                    if (sessions.isNotEmpty()) HorizontalDivider(Modifier.padding(top = 5.dp),color = Share.colors.border)
                    sessions.forEach { session ->
                        val details = listOfNotNull(session.arcName,session.chapterName).joinToString(" · ")
                        Row(Modifier.fillMaxWidth().clickable { nav.go("/sessions/" + session.uuid) }.padding(vertical = 3.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(session.name,style = MaterialTheme.typography.labelMedium,maxLines = 1,overflow = TextOverflow.Ellipsis)
                            if (details.isNotBlank()) Text(details,style = MaterialTheme.typography.labelSmall,color = Share.colors.muted)
                        }
                    }
                }
            }
            Box(Modifier.align(Alignment.TopEnd)) {
                ShareIconButton({ menu = true },enabled = enabled) {
                    Icon(painterResource(Res.drawable.lucide_ellipsis),"Действия с персонажем",Modifier.size(18.dp),tint = Share.colors.muted)
                }
                if (menu) ShareActionMenu({ menu = false }, anchor = ShareMenuAnchor.End, width = 168.dp) {
                    ShareActionItem("Клонировать", enabled = enabled, onClick = shareMenuExitAction { menu = false; clone() })
                    ShareMenuDivider()
                    ShareActionItem("Удалить", enabled = enabled, danger = true, onClick = shareMenuExitAction { menu = false; remove() })
                }
            }
        }
    }
}
