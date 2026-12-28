package ru.dndshare.preview.sessions

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal data class SessionTab(val title: String, val icon: DrawableResource)

@Composable
internal fun TableHeader(view: SessionView, active: String, select: (String) -> Unit, refresh: () -> Unit, guide: GuideSession, reserves: () -> Unit, exit:()->Unit) {
    val phone = with(androidx.compose.ui.platform.LocalDensity.current) {
        androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp() <= 760.dp
    }
    val wide = LocalWindow.current == ShareWindow.Desktop
    val target = guide.page?.target
    val rails = rememberSaveableStateHolder()
    val tabs = buildList {
        if (view.master) {
            add(SessionTab("Сюжет", Res.drawable.lucide_book_open))
            add(SessionTab("Бой", Res.drawable.lucide_swords))
            add(SessionTab("Карты", Res.drawable.lucide_map))
            add(SessionTab("Мир", Res.drawable.lucide_globe))
            add(SessionTab("Локации", Res.drawable.lucide_map))
            add(SessionTab("NPC", Res.drawable.lucide_users))
            add(SessionTab("Задания", Res.drawable.lucide_scroll_text))
            add(SessionTab("Материалы", Res.drawable.lucide_image))
            add(SessionTab("Музыка", Res.drawable.lucide_list))
            add(SessionTab("Дневник",Res.drawable.lucide_pencil))
        }
        if (!wide || !view.master) add(SessionTab("Партия", Res.drawable.lucide_users))
        if (!view.master && view.myCharUuid != null) add(SessionTab("Общение", Res.drawable.lucide_backpack))
        add(SessionTab("Хроника", Res.drawable.lucide_scroll_text))
    }
    val controls: @Composable () -> Unit = {
        val actions = buildList {
            if (view.master) {
                add(SessionTab("Экран", Res.drawable.lucide_eye))
                add(SessionTab("Таймеры", Res.drawable.lucide_clock_3))
            }
            add(SessionTab("Кубики", Res.drawable.lucide_dices))
            if (view.master) {
                add(SessionTab("Инвентарь", Res.drawable.lucide_backpack))
                add(SessionTab("Настройки", Res.drawable.lucide_settings))
            }
        }
        actions.forEach { action ->
            val anchor = when (action.title) {
                "Экран" -> "session-screen"
                "Таймеры" -> "session-timers"
                "Настройки" -> "session-settings"
                "Кубики" -> "session-dice"
                else -> null
            }
            ShareIconButton({ select(action.title) },if (anchor != null) Modifier.guideControl(anchor,target) else Modifier) {
                Icon(painterResource(action.icon),action.title,Modifier.size(21.dp),
                    tint = if (active == action.title) Share.colors.highlight else Share.colors.secondary)
            }
        }
        if (view.master) ShareIconButton(reserves,Modifier.guideControl("session-reserve",target)) {
            Icon(painterResource(Res.drawable.lucide_box), "Запасы существ", Modifier.size(20.dp))
        }
        ShareIconButton(refresh) { Icon(painterResource(Res.drawable.lucide_refresh_cw),"Обновить",Modifier.size(19.dp)) }
        LocalOpenReview.current?.let { open ->
            val count = LocalReviewCount.current ?: 0
            ShareIconButton(open) {
                BadgedBox(badge = { Badge { Text(if (count > 99) "99+" else count.toString()) } }) {
                    Icon(painterResource(Res.drawable.lucide_message_circle), "Заявки по ошибкам · $count", Modifier.size(20.dp))
                }
            }
        }
    }
    val rail: @Composable () -> Unit = {
        rails.SaveableStateProvider(if (target == null) "navigation" else "guide") {
            ShareIconTabs(tabs.map { it.title },tabs.indexOfFirst { it.title == active },{ select(tabs[it].title) },
                Modifier.shareGuideAnchor("session-tabs").padding(4.dp),selectedLabelOnly = phone) { i ->
                val item = tabs[i]
                val anchor = when (item.title) {
                    "Сюжет" -> "session-story"
                    "Бой" -> "session-combat"
                    "Карты" -> "session-map"
                    "Мир" -> "session-world"
                    "Материалы" -> "session-materials"
                    "Дневник" -> "session-journal"
                    "Общение" -> "session-exchange"
                    "Хроника" -> "session-events"
                    else -> null
                }
                val icon = if (anchor == null) Modifier else Modifier.guideControl(anchor,target)
                Icon(painterResource(item.icon),null,icon.size(20.dp))
            }
        }
    }
    Column(Modifier.fillMaxWidth().background(Share.colors.header)) {
        Row(Modifier.fillMaxWidth().shareGuideAnchor("session-heading").heightIn(min = if (wide) 72.dp else 64.dp)
            .padding(horizontal = 10.dp),verticalAlignment = Alignment.CenterVertically) {
            ShareTextButton(exit) {
                Icon(painterResource(Res.drawable.lucide_arrow_left), null, Modifier.size(16.dp))
                Text("Сессии",style = MaterialTheme.typography.labelSmall)
            }
            ShareIconButton({ select("Партия") },Modifier.shareGuideAnchor("session-party")) {
                Icon(painterResource(Res.drawable.lucide_circle_check), "Партия и статус сессии",
                    tint = if (view.session.status == "active") Share.colors.success else Share.colors.muted)
            }
            Column(if (wide) Modifier.width(164.dp) else Modifier.weight(1f)) {
                ShareTitle(view.session.name, style = MaterialTheme.typography.titleMedium)
                val arcName = view.currentChapter?.text("arcName").orEmpty()
                ShareHint(arcName.ifBlank { view.session.systemName.orEmpty() })
            }
            if (wide) Box(Modifier.weight(1f)) { rail() }
            ShareIconButton(guide::start,Modifier.shareGuideAnchor("session-guide")) {
                Icon(painterResource(Res.drawable.lucide_info),"Пройти обучение снова",Modifier.size(20.dp))
            }
            if (!phone) controls()
        }
        if (phone) rails.SaveableStateProvider(if (target == null) "tools" else "guide-tools") {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp)) {
                controls()
            }
        }
        if (!wide) {
            WorkspaceDivider()
            rail()
        }
        WorkspaceDivider()
    }
}
