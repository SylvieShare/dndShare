package ru.dndshare.preview.sessions

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalDensity
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal data class SessionTab(val title: String, val icon: DrawableResource)

@Composable
internal fun TableHeader(
    view:SessionView,active:String,select:(String)->Unit,refresh:()->Unit,
    guide:GuideSession,timers:TimerDeck?,reserves:()->Unit,inventoryOpen:Boolean,closeInventory:()->Unit,
    stock:@Composable ((Boolean)->Unit)->Unit,exit:()->Unit,
) {
    val density=LocalDensity.current
    val width=with(density) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp() }
    val phone=width<=760.dp
    val wide=LocalWindow.current==ShareWindow.Desktop
    val target=guide.page?.target
    val bag=inventoryOpen && target==null
    var bagBounds by remember { mutableStateOf<IntRect?>(null) }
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
    val labels=tabs.map { it.title }
    val measurer=rememberTextMeasurer()
    val style=LocalTextStyle.current.copy(fontWeight=FontWeight.SemiBold,fontSize=12.sp,lineHeight=14.sp)
    val touch=Share.sizes.touch
    val needed=remember(labels,measurer,style,density,touch) {
        with(density) {
            labels.fold(8.dp+4.dp*(labels.size-1)) { sum,label ->
                sum+maxOf(touch,measurer.measure(label,style).size.width.toDp()+18.dp)
            }
        }
    }
    // Back, status, guide and refresh flank the tabs. Reserve the actual optional tools.
    val review=LocalOpenReview.current
    val buttons=actions.size+4+(if (view.master) 1 else 0)+(if (review!=null) 1 else 0)
    val spare=width-needed-touch*buttons-20.dp
    val inline=wide && spare>=138.dp
    val narrowHeader=inline && spare<230.dp
    val controls: @Composable () -> Unit = {
        actions.forEach { action ->
            val anchor = when (action.title) {
                "Экран" -> "session-screen"
                "Таймеры" -> "session-timers"
                "Настройки" -> "session-settings"
                "Кубики" -> "session-dice"
                else -> null
            }
            val inventory=action.title=="Инвентарь"
            val button=when {
                inventory -> Modifier.onGloballyPositioned { bagBounds=it.boundsInWindow().roundToIntRect() }
                anchor!=null -> Modifier.guideControl(anchor,target)
                else -> Modifier
            }
            if (action.title=="Таймеры" && timers!=null) TimerTrigger(timers,button) { select(action.title) }
            else ShareIconButton({ select(action.title) },button) {
                Icon(painterResource(action.icon),action.title,Modifier.size(21.dp),
                    tint = if (active == action.title || inventory && bag) Share.colors.highlight else Share.colors.secondary)
            }
        }
        if (view.master) ShareIconButton(reserves,Modifier.guideControl("session-reserve",target)) {
            Icon(painterResource(Res.drawable.lucide_box), "Запасы существ", Modifier.size(20.dp))
        }
        ShareIconButton(refresh) { Icon(painterResource(Res.drawable.lucide_refresh_cw),"Обновить",Modifier.size(19.dp)) }
        review?.let { open ->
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
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val compact=phone || maxWidth<needed
                ShareIconTabs(labels,tabs.indexOfFirst { it.title == active },{ select(tabs[it].title) },
                    Modifier.shareGuideAnchor("session-tabs").padding(4.dp),selectedLabelOnly=compact,
                    distribute=compact && !phone,centered=wide) { i ->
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
    }
    Column(Modifier.fillMaxWidth().onSizeChanged { timers?.headerHeight=it.height }.background(Share.colors.header)) {
        Row(Modifier.fillMaxWidth().shareGuideAnchor("session-heading").heightIn(min = if (wide) 72.dp else 64.dp)
            .padding(horizontal = 10.dp),verticalAlignment = Alignment.CenterVertically) {
            if (narrowHeader) ShareIconButton(exit) {
                Icon(painterResource(Res.drawable.lucide_arrow_left),"К сессиям",Modifier.size(20.dp))
            } else ShareTextButton(exit) {
                Icon(painterResource(Res.drawable.lucide_arrow_left), null, Modifier.size(16.dp))
                Text("Сессии",style = MaterialTheme.typography.labelSmall)
            }
            ShareIconButton({ select("Партия") },Modifier.shareGuideAnchor("session-party")) {
                Icon(painterResource(Res.drawable.lucide_circle_check), "Партия и статус сессии",
                    tint = if (view.session.status == "active") Share.colors.success else Share.colors.muted)
            }
            Column(if (inline) Modifier.width(if (narrowHeader) 138.dp else 164.dp) else Modifier.weight(1f)) {
                ShareTitle(view.session.name, style = MaterialTheme.typography.titleMedium)
                val arcName = view.currentChapter?.text("arcName").orEmpty()
                ShareHint(arcName.ifBlank { view.session.systemName.orEmpty() })
            }
            if (inline) Box(Modifier.weight(1f)) { rail() }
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
        if (!inline) {
            WorkspaceDivider()
            rail()
        }
        WorkspaceDivider()
    }
    if (bag) bagBounds?.let { InventoryPopover(it,closeInventory,stock) }
}

@Composable
private fun InventoryPopover(target:IntRect,close:()->Unit,content:@Composable ((Boolean)->Unit)->Unit) {
    var writing by remember { mutableStateOf(false) }
    val dismiss={ if (!writing) close() }
    ShareActionMenu(dismiss,anchor=ShareMenuAnchor.End,target=target,width=444.dp,maxHeight=680.dp,
        header={
            Row(Modifier.fillMaxWidth().padding(start=12.dp),verticalAlignment=Alignment.CenterVertically) {
                ShareTitle("Инвентарь мастера",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                ShareIconButton(shareMenuExitAction(dismiss),enabled=!writing) {
                    Icon(painterResource(Res.drawable.lucide_x),"Закрыть инвентарь",Modifier.size(20.dp))
                }
            }
            ShareMenuDivider()
        }) {
        CompositionLocalProvider(LocalBagHints provides remember { BagHintState() }) {
            Box(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    content { writing=it }
                }
                InventoryHintLayer()
            }
        }
    }
}
