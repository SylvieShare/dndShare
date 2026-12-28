package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Suppress("DEPRECATION")
@Composable
internal fun InviteTools(code: String) {
    if (invitationCode(code)!=code) return
    val nav = LocalNav.current
    val clipboard = LocalClipboardManager.current
    var copied by remember(code) { mutableStateOf("") }
    ShareTile(Modifier.fillMaxWidth()) {
        Kicker("Приглашение")
        ShareTitle(code,fontSize=20.sp,fontWeight=FontWeight.Bold)
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            ShareTextButton({ clipboard.setText(AnnotatedString(code)); copied="Код скопирован" }) { Text("Копировать код") }
            ShareTextButton({
                clipboard.setText(AnnotatedString("https://dndshare.ru/join/$code"))
                copied="Ссылка скопирована"
            }) { Text("Копировать ссылку") }
        }
        if (copied.isNotEmpty()) ShareHint(copied)
        ShareSecondaryButton({ nav.go("/join/$code") }) { Text("Добавить своего персонажа") }
    }
}

@Composable
internal fun JoinPage(path: String, opened: (Character) -> Unit, wizard: @Composable (Invitation) -> Unit) {
    val space = LocalSpace.current
    val nav = LocalNav.current
    val code = requireNotNull(invitationCode(path))
    val request = rememberRequest(space,code) { space.invitations.open(code) }
    val invite = request.value
    if (invite == null) {
        Page {
            Loaded(request) {}
            if (request.failure != null) ShareTextButton({ nav.go("/sessions") }) { Text("К моим сессиям") }
        }
        return
    }
    if (linkArgument(path,"create")=="1") {
        wizard(invite)
        return
    }
    val selected = linkArgument(path,"character")
    val roster = rememberRequest(space,invite) { space.characters.list() }
    val action = rememberAction()
    var transfer by remember(invite) { mutableStateOf<Transfer?>(null) }
    fun enter(hero: Character, approved: Transfer? = null) {
        if (action.busy) return
        transfer = null
        action.run {
            val pending = space.invitations.join(invite,hero,approved)
            if (pending == null) {
                opened(hero)
                nav.replace("/char/"+hero.uuid)
            } else transfer = pending
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal=16.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        Feedback(action)
        Loaded(roster) { list ->
            val heroes = remember(list,selected) { list.chars.sortedByDescending { it.uuid==selected } }
            val roles = if (heroes.none { "roles" in it.data["values"].objectValue() }) emptyMap()
                else rememberRequest(space) { redCore().roles.associate { it.text("key") to it.text("name") } }.value.orEmpty()
            LazyVerticalGrid(GridCells.Adaptive(310.dp),Modifier.widthIn(max=1150.dp).fillMaxSize(),contentPadding=PaddingValues(vertical=16.dp),
                horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                item(span={ GridItemSpan(maxLineSpan) }) {
                    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        InvitationHeader(invite,heroes.isEmpty())
                        if (selected!=null && heroes.any { it.uuid==selected })
                            ShareHint("Лист сохранён. Нажмите на выделенного персонажа, чтобы проверить вступление.")
                    }
                }
                items(heroes,key={ it.uuid }) { hero ->
                    val current = list.sessionsByChar[hero.uuid].orEmpty().ifEmpty { hero.sessions }.firstOrNull()
                    InviteCharacter(hero,roles,invite,current,hero.uuid==selected,!action.busy) {
                        if (current!=null && current.uuid!=invite.uuid) transfer=Transfer(hero,current,invite.uuid)
                        else enter(hero)
                    }
                }
                item {
                    ShareSecondaryButton({ nav.go("/join/$code?create=1") },Modifier.fillMaxWidth().heightIn(min=56.dp),
                        enabled=!action.busy) { Text("+  Создать персонажа") }
                }
            }
        }
    }
    transfer?.let { pending ->
        ShareConfirmation("Перенести персонажа?",
            "«"+pending.hero.name+"» покинет сессию «"+pending.from.name+"» и присоединится к «"+invite.name+"».",
            "Перенести","Отмена",{ transfer=null },busy=action.busy,destructive=true) {
            enter(pending.hero,pending)
        }
    }
}

@Composable
private fun InvitationHeader(invite: Invitation,empty: Boolean) {
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Kicker("Приглашение в приключение",10)
        Display(invite.name,32f)
        val info = listOfNotNull(invite.systemName?.replace("DND5e","D&D 5e"),invite.rulesVersion).joinToString(" · ")
        if (info.isNotBlank()) Text(info,color=Share.colors.highlight,fontWeight=FontWeight.SemiBold)
        val chapter = listOfNotNull(invite.arcName ?: invite.arcOrder?.let { "Арка $it" },
            invite.chapterNumber?.let { "Глава $it" },invite.chapterName).filter(String::isNotBlank).joinToString(" · ")
        if (chapter.isNotBlank()) ShareHint(chapter)
        invite.description?.takeIf(String::isNotBlank)?.let { Text(plain(it),color=Share.colors.secondary) }
        HorizontalDivider(color=Share.colors.raised)
        ShareHeading(if (empty) "Создайте первого персонажа" else "Кто присоединится к игре?")
    }
}

@Composable
private fun InviteCharacter(hero: Character,roles: Map<String,String>,invite: Invitation,current: CharacterSession?,
                            selected: Boolean,enabled: Boolean,enter: () -> Unit) {
    ShareTile(Modifier.fillMaxWidth(),selected=selected,enabled=enabled,onClick=enter) {
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
            Artwork(hero.portraitUrl(),hero.name,Modifier.size(64.dp),fit=true,character=true)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                ShareTitle(hero.name,fontSize=17.sp,fontWeight=FontWeight.Bold)
                hero.who(roles).takeIf(String::isNotBlank)?.let { ShareHint(it) }
                val meta = listOfNotNull(hero.level.takeIf { it!="—" }?.let { "Ур. $it" },
                    hero.subtitle.replace("DND5e","D&D 5e").takeIf(String::isNotBlank)).joinToString(" · ")
                if (meta.isNotEmpty()) ShareHint(meta)
            }
        }
        if (hero.sourceVersionId!=null && invite.sourceVersionId!=null && hero.sourceVersionId!=invite.sourceVersionId)
            ShareHint("Правила листа сохранятся. Согласуйте различия с мастером.")
        val caption = when {
            current == null -> "Присоединиться"
            current.uuid == invite.uuid -> "Открыть лист"
            else -> "Перенести из «"+current.name+"»"
        }
        Text(caption,color=Share.colors.highlight,fontWeight=FontWeight.SemiBold,fontSize=14.sp)
    }
}
