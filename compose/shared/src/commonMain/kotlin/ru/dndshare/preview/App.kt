package ru.dndshare.preview

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.Font
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.preview.account.*
import ru.dndshare.preview.catalogue.*
import ru.dndshare.preview.creation.*
import ru.dndshare.preview.characters.*
import ru.dndshare.preview.sessions.*
import ru.dndshare.preview.maps.*
import ru.dndshare.preview.music.*
import ru.dndshare.preview.tools.*
import ru.dndshare.resources.*
import ru.dndshare.data.*
import ru.sylvieshare.ui.*

internal val LocalWindow = staticCompositionLocalOf { ShareWindow.Phone }

@Composable
fun DndApp(client: Client, media: Media, navigation: Navigation, versionName: String? = null, photos: PhotoPicker? = null, printer: SheetPrinter? = null, tracks: TrackPicker? = null, platform: String = "android") {
    val display = FontFamily(Font(Res.font.cormorant_garamond, weight = FontWeight.SemiBold))
    val typography = ShareTypography.copy(
        displayLarge = ShareTypography.displayLarge.copy(fontFamily = display, fontWeight = FontWeight.SemiBold),
    )
    val account = client.account
    val state by account.state.collectAsState()
    val space = remember(client, state.revision) { client.workspace(state) }
    val start = rememberAction()
    LaunchedEffect(client) { start.run { account.restore() } }
    val sources = rememberRequest(space, cache = space::cachedSources) { space.sources() }
    val edition = sources.value.orEmpty().preferred(state.edition)
    val path = navigation.current
    val creation = path == "/chars/new" || path.startsWith("/chars/new/")
    val history = navigation.history()
    val pages = key(state.user?.id) { rememberSaveableStateHolder() }
    val retained = remember(pages) { mutableSetOf<String>() }
    SideEffect {
        (retained - history.toSet()).forEach { pages.removeState(it); retained.remove(it) }
        retained.add(path)
    }
    LaunchedEffect(state.offline, state.checking) {
        if (state.offline && !state.checking) {
            while (true) {
                delay(60000)
                start.run { account.restore(); sources.retry() }
            }
        }
    }
    LaunchedEffect(state.revision, path, state.checking) {
        if (privateRoute(path) && state.user == null && !state.checking) navigation.login()
    }
    LaunchedEffect(space, path, state.checking) {
        if (space.user == null || state.checking) return@LaunchedEffect
        val openedSheet = path.takeIf { it.startsWith("/char/") }?.substringAfter("/char/")?.substringBefore('/')
        val openedMap = path.takeIf { it.startsWith("/maps/editor/") }?.substringAfterLast('/')
        while (true) {
            try { space.maps.retryPending(openedMap) } catch (problem: Exception) { problem.explanation() }
            try { space.characters.retryPending(openedSheet) } catch (problem: Exception) { problem.explanation() }
            delay(30000)
        }
    }
    LaunchedEffect(state.user?.id) {
        val previous = navigation.owner
        if (previous != null && previous != state.user?.id) {
            navigation.creating = null
            navigation.creatingRed = null
            navigation.preview = null
        }
        navigation.owner = state.user?.id
    }
    ShareTheme(DndColors, DndSizes, typography) {
        CompositionLocalProvider(
            LocalSpace provides space, LocalMedia provides media, LocalTracks provides tracks, LocalPhotos provides photos, LocalNav provides navigation, LocalEdition provides edition,
            LocalOffline provides state.offline, LocalPrinter provides printer,
        ) {
            val targets = remember(space,path) { ShareGuideTargets() }
            CompositionLocalProvider(LocalGuideTargets provides targets) {
                ShareGuideScope(targets) {
                    ReportSurface(platform) {
                        ShareCanvas {
                            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
                                val width = maxWidth.value
                                CompositionLocalProvider(LocalWindow provides DndSizes.window(maxWidth)) {
                                    if (path.startsWith("/screen/")) {
                                        key(space, path) { PlayerDisplay(path.substringAfterLast('/')) { code -> BroadcastPlayer(code) } }
                                    } else if (path.startsWith("/map-screen/")) {
                                        key(space, path) { MapPage(path.substringAfterLast('/'), public = true) }
                                    } else PageFrame(state,path,creation) {
                                        key(space, path) {
                                            pages.SaveableStateProvider(path) {
                                                Column(Modifier.fillMaxSize()) {
                                                    Feedback(start)
                                                    if (state.offline) Row(
                                                        Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
                                                    ) {
                                                        ShareHint("Нет связи с сервером", Modifier.weight(1f))
                                                        ShareTextButton({ start.run { account.restore(); sources.retry() } }, enabled = !start.busy) { Text("Повторить") }
                                                    }
                                                    when {
                                                        state.checking && state.user == null && path.startsWith("/char/") ->
                                                            Page { repeat(3) { ShareSkeleton(Modifier.height(84.dp)) } }
                                                        privateRoute(path) && state.user == null -> Page {
                                                            if (state.checking) ShareSkeleton(Modifier.height(96.dp))
                                                            else ShareButton({ navigation.login() }) { Text("Войти в аккаунт") }
                                                        }
                                                        path == "/" -> StartPage(width)
                                                        path == "/account" -> AccountPage(account, state, sources.value.orEmpty())
                                                        path == "/chars" -> CharactersPage()
                                                        path == "/chars/preview" -> {
                                                            val preview = navigation.preview
                                                            if (preview == null) Page {
                                                                ShareHint("Откройте предпросмотр из черновика.")
                                                                ShareButton({ navigation.go("/chars/new") }) { Text("К созданию персонажа") }
                                                            } else SheetPage("preview", preview)
                                                        }
                                                        path.startsWith("/char/") && path.endsWith("/print") ->
                                                            PrintSheet(path.removePrefix("/char/").substringBefore('/'))
                                                        path.startsWith("/char/") -> SheetPage(path.removePrefix("/char/").substringBefore('/'))
                                                        path == "/sessions" -> SessionList()
                                                        path.startsWith("/sessions/") -> SessionPage(path.substringBefore('?').substringAfterLast('/'),
                                                            requested = if (path.contains("?view=journal")) path.substringAfter("occurrence=","0").toLongOrNull() else null,
                                                            music = { view, active, open -> MusicPage(view,active,open) }) { view, book ->
                                                            MapWorkspace(view, book)
                                                        }
                                                        path.startsWith("/join/") -> JoinPage(path.substringAfterLast('/'))
                                                        path == "/maps" || path == "/maps/editor" -> MapList(startNew = path == "/maps/editor")
                                                        path.startsWith("/maps/editor/") -> MapPage(path.substringAfterLast('/'))
                                                        path == "/music" -> MusicPage()
                                                        path.substringBefore('?') == "/admin" && space.administration.reviewer -> AdminPage()
                                                        path.startsWith("/rules") -> RulesPage(path)
                                                        creation || path.startsWith("/handbook") || path == "/search" -> {
                                                            if (edition == null) Loaded(sources) {
                                                                if (it.isEmpty()) ShareHint("Нет доступных игровых систем.")
                                                            } else key(edition.sourceVersionId) {
                                                                if (creation) {
                                                                    val all = sources.value.orEmpty()
                                                                    val system = when (path.substringAfterLast('/')) {
                                                                        "cyberpunk-red" -> "Cyberpunk"
                                                                        "vtm-v20" -> "Vampire"
                                                                        "dnd5e" -> "DND5e"
                                                                        else -> null
                                                                    }
                                                                    val chosen = if (system == null) edition else all.filter {
                                                                        it.name.startsWith(system, ignoreCase = true)
                                                                    }.preferred(null)
                                                                    if (chosen != null) CreationPage(chosen, all)
                                                                    else ShareHint("Эта игровая система недоступна.")
                                                                }
                                                                else HandbookPage(edition, path)
                                                            }
                                                        }
                                                        else -> Page { ShareHint("Страница недоступна.") }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if (navigation.auth) AuthDialog(account, navigation)
                            if (navigation.picker) EditionDialog(account, sources)
                            if (navigation.settings) ShareDialog(
                                onDismissRequest = { navigation.settings = false },
                                title = { ShareHeading("DnD Share · Preview") },
                                text = {
                                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Text("Предварительная версия общего клиента. Данные аккаунта синхронизируются с dndshare.ru.")
                                        versionName?.let { ShareHint("Версия $it") }
                                    }
                                },
                                confirmButton = { ShareTextButton({ navigation.settings = false }) { Text("Закрыть") } },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PageFrame(state: AccountState,path: String,creation: Boolean,content: @Composable () -> Unit) {
    if (path.startsWith("/sessions/") && state.user != null) {
        content()
        return
    }
    ShareWorkspace(
        sidebar = { expanded,overlay,toggle -> Sidebar(state,expanded,overlay,toggle) },
        header = { openMenu ->
            if (!path.startsWith("/char/") && !creation && path != "/chars/preview") Header(state,openMenu)
        },
    ) { content() }
}

@Composable
private fun StartPage(width: Float) {
    val nav = LocalNav.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier.widthIn(max = 1320.dp).fillMaxWidth()
                .padding(horizontal = (width * .04f).coerceIn(18f, 52f).dp)
                .padding(top = if (width <= 700) 20.dp else (width * .04f).coerceIn(24f, 54f).dp, bottom = 56.dp),
        ) {
            Hero(width, nav::go)
            HorizontalDivider(color = Share.colors.border)
            Tools(width, nav::go)
        }
    }
}

@Composable
private fun Header(state: AccountState, openMenu: (() -> Unit)?) {
    val nav = LocalNav.current
    val path = nav.current
    Row(
        Modifier.fillMaxWidth().background(Share.colors.header).heightIn(min = 64.dp)
            .padding(horizontal = if (openMenu == null || LocalWindow.current != ShareWindow.Phone) 16.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (openMenu != null) ShareIconButton(openMenu) {
            Icon(painterResource(Res.drawable.lucide_menu), "Открыть меню")
        }
        if (path == "/account" || (path.startsWith("/rules/") && openMenu != null)) ShareTextButton(nav::back) {
            Icon(painterResource(Res.drawable.lucide_arrow_left), null, Modifier.size(16.dp))
            Text("Назад", style = MaterialTheme.typography.labelSmall)
        } else if (nav.canGoBack && !path.startsWith("/rules/") && path !in setOf("/chars", "/handbook", "/sessions", "/maps", "/admin")) ShareIconButton(nav::back) { Icon(painterResource(Res.drawable.lucide_arrow_left), "Назад") }
        val title = when (path.substringBefore('?').split('/').getOrNull(1)) {
            "handbook" -> "Справочник"
            "chars" -> if (path == "/chars/new") "Создание героя" else "Персонажи"
            "char" -> "Лист персонажа"
            "sessions", "join" -> "Сессии"
            "maps", "map-screen" -> "Карты"
            "rules" -> "Правила игрока"
            "account" -> "Аккаунт"
            "admin" -> if (state.admin) "Админка" else "Заявки"
            "music" -> "Музыка"
            "search" -> "Поиск"
            "" -> "Главная"
            else -> "DnD Share"
        }
        Column(Modifier.weight(1f).padding(start = if (openMenu != null) 8.dp else 0.dp)) {
            ShareHeading(title)
            if (path != "/handbook" && openMenu != null) LocalEdition.current?.let {
                Text(it.caption(), style = MaterialTheme.typography.labelSmall, color = Share.colors.secondary)
            }
        }
        if (path == "/handbook") {
            ShareTextButton({ nav.picker = true }) { Text(LocalEdition.current?.caption() ?: "Система") }
        } else if (path == "/chars") {
            var open by remember { mutableStateOf(false) }
            Box {
                ShareButton({ open = true }) {
                    Icon(painterResource(Res.drawable.lucide_plus),null,Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (LocalWindow.current == ShareWindow.Phone) "Новый" else "Новый персонаж")
                }
                DropdownMenu(open,{ open = false },containerColor = Share.colors.popup) {
                    for ((key,name) in listOf("dnd5e" to "D&D 5e","vtm-v20" to "Vampire: TM","cyberpunk-red" to "Cyberpunk RED")) {
                        DropdownMenuItem(text = { Text(name) },onClick = { open = false; nav.go("/chars/new/$key") })
                    }
                }
            }
        } else if (path == "/maps") {
            ShareButton({ nav.go("/maps/editor") }) {
                Icon(painterResource(Res.drawable.lucide_plus),null,Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Создать")
            }
        } else if (path == "/" && LocalWindow.current != ShareWindow.Phone) {
            ShareIconButton({ nav.go("/search") }) {
                Icon(painterResource(Res.drawable.lucide_search), "Поиск")
            }
            ShareIconButton({ if (state.user == null) nav.login() else nav.go("/account") }) {
                Icon(painterResource(Res.drawable.lucide_user_round), state.user?.login ?: "Войти")
            }
            ShareIconButton({ nav.settings = true }) {
                Icon(painterResource(Res.drawable.lucide_settings), "О приложении", tint = Share.colors.secondary)
            }
        }
    }
}

@Composable
private fun Sidebar(state: AccountState, expanded: Boolean, overlay: Boolean, toggle: () -> Unit) {
    val nav = LocalNav.current
    val edition = LocalEdition.current
    val user = state.user
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (expanded) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ShareIconButton({ if (overlay) toggle(); nav.go("/") }) {
                    Image(painterResource(Res.drawable.brand_mark), "Главная", Modifier.size(38.dp))
                }
                Text("DnD Share", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                ShareIconButton(toggle) {
                    Icon(painterResource(if (overlay) Res.drawable.lucide_x else Res.drawable.lucide_panel_left_close),
                        if (overlay) "Закрыть меню" else "Свернуть панель")
                }
            }
        } else ShareIconButton(toggle) {
            Icon(painterResource(Res.drawable.lucide_panel_left_open), "Раскрыть панель")
        }
        Spacer(Modifier.height(12.dp))
        @Composable fun entry(title: String, icon: org.jetbrains.compose.resources.DrawableResource, path: String, run: () -> Unit = { nav.go(path) }) {
            val action = { if (overlay) toggle(); run() }
            val tint = if (path.isNotBlank() && nav.current.startsWith(path)) Share.colors.highlight else Share.colors.text
            if (expanded) ShareMenuItem(
                text = { Text(title, color = tint) },
                leadingIcon = { Icon(painterResource(icon), null, tint = tint) }, onClick = action,
            ) else ShareIconButton(action) { Icon(painterResource(icon), title, tint = tint) }
        }
        entry("Поиск", Res.drawable.lucide_search, "/search")
        entry(edition?.caption() ?: "Выбрать систему", Res.drawable.lucide_dices, "") { nav.picker = true }
        HorizontalDivider(color = Share.colors.border)
        entry("Справочник", Res.drawable.lucide_book_open, "/handbook")
        if (expanded) SidebarLabel("Для игрока")
        entry("Правила игрока", Res.drawable.lucide_book_open_check, "/rules")
        if (user?.hasCharacters == true) entry("Персонажи", Res.drawable.lucide_users, "/chars")
        else entry("Создать персонажа", Res.drawable.lucide_wand_sparkles, "/chars/new")
        if (user != null) {
            if (expanded) SidebarLabel("Для мастера")
            entry("Сессии", Res.drawable.lucide_scroll_text, "/sessions")
            entry("Карты", Res.drawable.lucide_map, "/maps")
            entry("Музыка", Res.drawable.lucide_list, "/music")
            if (state.admin || "ERROR_REPORT_REVIEWER" in user.roles) {
                if (expanded) SidebarLabel("Служебное")
                if (state.admin) entry("Админка", Res.drawable.lucide_shield_check, "/admin")
                if (expanded || !state.admin) {
                    val count = LocalReviewCount.current
                    entry("Заявки" + (count?.let { " · $it" } ?: ""), Res.drawable.lucide_list_filter,
                        "/admin?tab=error-reports")
                }
            }
        }
        Spacer(Modifier.weight(1f))
        HorizontalDivider(color = Share.colors.border)
        if (overlay) entry("О приложении", Res.drawable.lucide_settings, "") { nav.settings = true }
        entry("Сообщить об ошибке", Res.drawable.lucide_info, "") { nav.report = true }
        if (user != null) entry(user.login, Res.drawable.lucide_user_round, "/account")
        else {
            entry("Войти", Res.drawable.lucide_user_round, "") { nav.login() }
            if (expanded) entry("Регистрация", Res.drawable.lucide_plus, "") { nav.login(true) }
        }
    }
}

@Composable
private fun SidebarLabel(label: String) {
    Text(label.uppercase(), Modifier.fillMaxWidth().padding(start = 16.dp, top = 14.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelSmall, color = Share.colors.muted, fontWeight = FontWeight.Bold)
}
