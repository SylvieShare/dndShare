package ru.dndshare.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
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
import ru.dndshare.client.model.GameSource
import ru.dndshare.client.model.GameContext
import ru.sylvieshare.ui.*

internal val LocalSheetEngine=staticCompositionLocalOf<ru.dndshare.client.character.SheetEngine> { error("Sheet engine missing") }
internal val LocalWorkspaceFocus = staticCompositionLocalOf<()->Unit> { {} }
internal val LocalReducedMotion = staticCompositionLocalOf { false }
val LocalLinkSettings=staticCompositionLocalOf<(() -> Boolean)?> { null }
val LocalGalleryDisplay=staticCompositionLocalOf<GalleryDisplay?> { null }
internal val LocalProfileSignal=compositionLocalOf { 0 }
internal val LocalForeground = staticCompositionLocalOf { true }
internal val LocalForegroundStart = compositionLocalOf { 0 }
internal val LocalWindow = staticCompositionLocalOf { ShareWindow.Phone }

internal val LocalOpenReview = compositionLocalOf<(() -> Unit)?> { null }
internal val LocalReviewCount = compositionLocalOf<Int?> { null }

@Composable
fun DndApp(client: Client, media: Media, navigation: Navigation, engine: ru.dndshare.client.character.SheetEngine, versionName: String? = null, photos: PhotoPicker? = null, printer: SheetPrinter? = null, uploads: UploadPicker? = null, platform: String = "android", issueSource:IssueSource?=null, foreground: Boolean = true,
    initialSession:kotlinx.coroutines.Deferred<Unit>?=null, foregroundStart:Int=0, networkRestored:Int=0,
) {
    val display = FontFamily(Font(Res.font.cormorant_garamond, weight = FontWeight.SemiBold))
    val typography = ShareTypography.copy(
        displayLarge = ShareTypography.displayLarge.copy(fontFamily = display, fontWeight = FontWeight.SemiBold),
    )
    val account = client.account
    val state by account.state.collectAsState()
    val space = remember(client, state.revision, state.offline) { client.workspace(state) }
    val artworkScope = rememberCoroutineScope()
    val artworkMemory = remember(space, media) {
        ArtworkMemory<ImageBitmap>(artworkScope) { image -> image.width.toLong() * image.height * 4 }
    }
    DisposableEffect(artworkMemory) { onDispose { artworkMemory.clear() } }
    val sheetMemory = remember(space, engine) { SheetDisplayMemory() }
    val issues=remember(space) { if (space.administration.admin) ClientIssues { navigation.current } else null }
    DisposableEffect(issues,issueSource) {
        val clear=if (issues==null) null else issueSource?.observe(issues::browser)
        onDispose { clear?.invoke() }
    }
    val start = rememberAction()
    LaunchedEffect(client) { start.run { initialSession?.await() ?: account.restore() } }
    // A private route cannot use guest preferences or show account data before verification.
    val path=navigation.displayPath(state)
    val sources=if (state.checking) remember { Request<List<GameSource>>() }
        else rememberRequest(space,cache=space::cachedSources) { space.sources() }
    val allSources=sources.value.orEmpty()
    val inherited = space.priorPreferences?.guest(state,allSources)
    LaunchedEffect(space,inherited) {
        if (inherited != null) start.run { account.inheritGuestEdition(inherited,state.revision) }
    }
    val linkedVersion=linkArgument(navigation.current,"sourceVersionId")?.toLongOrNull()
    val rule=navigation.current.takeIf { it.startsWith("/rules/") }?.let(::rulesEdition)
    val edition = allSources.firstNotNullOfOrNull { source ->
        source.versions.firstOrNull {
            it.id==linkedVersion || (rule!=null && source.context(it).rulesRoot()==rule)
        }?.let { source.context(it) }
    } ?: allSources.preferred(state.edition ?: inherited)
    val activeSource by rememberUpdatedState(edition?.sourceId)
    val handbookSources = remember(allSources) { allSources.map { it.id }.distinct() }
    // Warm the already-downloaded edition once per Android workspace. Opening the sheet
    // shares the same snapshot lock, so navigation must not cancel an in-flight read.
    LaunchedEffect(space,foreground,state.checking) {
        val owner=space.user
        if (platform!="android" || !foreground || state.checking || owner?.hasCharacters!=true || path!="/chars")
            return@LaunchedEffect
        val source=owner.gameContext.sourceId.takeIf { it>0 } ?: return@LaunchedEffect
        try { withContext(Dispatchers.Default) { space.catalogue.offline(source) } }
        catch (e:Exception) { e.explanation() }
    }
    val syncHandbook = foreground && space.user != null && !state.checking && !state.offline
    LaunchedEffect(space, handbookSources, syncHandbook, foregroundStart) {
        if (!syncHandbook) return@LaunchedEffect
        while (true) {
            if (handbookSources.isEmpty() && !sources.loading) sources.retry()
            val preferred = activeSource
            val checks = handbookSources.sortedBy { it != preferred }.map { source ->
                try {
                    withContext(Dispatchers.Default) { space.catalogue.refreshIfDue(source) }
                } catch (e: Exception) {
                    e.explanation()
                    30_000L
                }
            }
            delay(checks.minOrNull() ?: 30_000L)
        }
    }
    DictionaryArtworkSync(space, media, handbookSources, syncHandbook)
    val uploader=remember(uploads,state.user?.id,state.revision,state.offline) {
        client.bindUploads(uploads,state)
    }
    val showSheetLoading = path.startsWith("/char/") && rememberSheetLoadingDelay(path).value
    val inviteWizard = path.startsWith("/join/") && path.endsWith("?create=1")
    val creation = inviteWizard || path == "/chars/new" || path.startsWith("/chars/new/")
    val history = navigation.history()
    val pages = key(state.user?.id) { rememberSaveableStateHolder() }
    val retained = remember(pages) { mutableSetOf<String>() }
    SideEffect {
        (retained - history.map { it.pageKey }.toSet()).forEach { pages.removeState(it); retained.remove(it) }
        retained.add(path.pageKey)
    }
    var lastWake by remember(client) { mutableStateOf(foregroundStart to networkRestored) }
    LaunchedEffect(space,state.offline,state.connectionLost,state.checking,foreground,foregroundStart,networkRestored) {
        if (!foreground || state.checking) return@LaunchedEffect
        val wake=foregroundStart to networkRestored
        val resumed=lastWake!=wake
        lastWake=wake
        if (!state.offline) return@LaunchedEffect
        if (resumed) start.run { account.restore() }
        space.offlineChecks(state) { start.run { account.restore() } }
    }
    LaunchedEffect(space,foreground,state.checking,LocalProfileSignal.current) {
        if (state.user==null || state.checking) return@LaunchedEffect
        while (true) {
            try { account.checkLocalSession(state.revision) }
            catch (e:Exception) { e.explanation() }
            if (!foreground) break
            delay(30000)
        }
    }
    val inPanel = path.substringBefore('?')=="/admin"
    var resumed by remember(space) { mutableStateOf(false) }
    LaunchedEffect(space,foreground,inPanel,state.checking) {
        if (state.checking || state.offline || state.user==null) return@LaunchedEffect
        if (!foreground) {
            resumed = true
            return@LaunchedEffect
        }
        val revision=state.revision
        var immediate=inPanel || resumed
        resumed=false
        while (true) {
            if (!immediate) delay(if (inPanel) 15000L else 60000L)
            immediate=false
            try { account.refreshRoles(revision) }
            catch (e:Exception) { e.explanation() }
        }
    }
    LaunchedEffect(state.revision, path, state.checking, state.offline) {
        if (state.checking) return@LaunchedEffect
        navigation.resolveOwner(state.user?.id,state.expired)
        if (state.user!=null) navigation.restrictAdministration(state.admin,state.reviewer)
        if (privateRoute(navigation.current) && state.user == null) navigation.login()
    }
    LaunchedEffect(space, state.checking,state.offline) {
        if (space.user == null || state.checking || state.offline) return@LaunchedEffect
        // Navigation wakes the outbox without cancelling a write already sent by this account.
        val wake = snapshotFlow { navigation.current.pageKey }.map { Unit }
        val timer = flow { while (true) { delay(30000); emit(Unit) } }
        merge(wake,timer).conflate().collect {
            val current = navigation.current.substringBefore('?')
            val openedMap = current.takeIf { it.startsWith("/maps/editor/") }?.substringAfterLast('/')
            try { space.maps.retryPending(openedMap) } catch (problem: Exception) { problem.explanation() }
            val openedSheet = navigation.current.substringBefore('?').removePrefix("/char/")
                .takeIf { it.isNotBlank() && '/' !in it && it!="preview" }
            try { space.characters.retryPending(openedSheet) } catch (problem: Exception) { problem.explanation() }
        }
    }
    ShareTheme(DndColors, DndSizes, typography) {
        CompositionLocalProvider(
            LocalNotices provides remember(space) { NoticeCenter() },
            LocalBagHints provides remember(space,path.pageKey) { BagHintState() },
            LocalDieClock provides rememberDieClock(),
            LocalAsyncSheetArtwork provides (platform == "web"),
            LocalArtworkMemory provides artworkMemory,
            LocalSheetDisplayMemory provides sheetMemory,
            LocalCataloguePicker provides { CataloguePickerPanel(it) },
            LocalSheetEngine provides engine, LocalSpace provides space, LocalMedia provides media, LocalUploads provides uploader, LocalPhotos provides photos, LocalNav provides navigation, LocalEdition provides edition,
            LocalForeground provides foreground, LocalForegroundStart provides foregroundStart, LocalOffline provides state.offline, LocalPrinter provides printer, LocalIssues provides issues,
        ) {
            // A direct browser link bypasses both the character list and the wizard.
            // Start the same local resources while the account and sheet are being read.
            if (platform=="web" && path.startsWith("/char/") && !path.endsWith("/print") &&
                sheetMemory.entry?.id != path.substringBefore('?').removePrefix("/char/")) {
                PrepareSheetArtwork(preview = false)
            }
            val targets = remember(space,path.pageKey) { ShareGuideTargets() }
            val visit = remember(space,path.pageKey) { GuideVisit() }
            CompositionLocalProvider(LocalGuideTargets provides targets, LocalGuideVisit provides visit) {
                ShareGuideScope(targets) {
                    ShareMenuHost(Modifier.fillMaxSize()) {
                        ReportSurface(platform) {
                            ShareCanvas {
                                if (path.startsWith("/map-screen/")) key(client,path) {
                                    // A read-only screen belongs to its link, outside the account-keyed viewport.
                                    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                                        CompositionLocalProvider(LocalOffline provides false) {
                                            TableScreen(path.substringAfterLast('/'),client.publicScreens,client.mapQuality,networkRestored)
                                        }
                                    }
                                } else AccountViewport(state) {
                                    CompositionLocalProvider(LocalWindow provides DndSizes.window(maxWidth)) {
                                        val pageMotion = Modifier.sharePageTransition(path.pageKey, history.size)
                                        if (path.startsWith("/screen/")) {
                                            key(space, path) {
                                                PlayerDisplay(path.substringAfterLast('/'),networkRestored) { code,revision ->
                                                    BroadcastPlayer(code,revision)
                                                }
                                            }
                                        } else PageFrame(state,path,creation,platform=="web") {
                                            key(path.pageKey) {
                                                pages.SaveableStateProvider(path.pageKey) {
                                                    Column(Modifier.fillMaxSize().then(pageMotion)) {
                                                        Feedback(start)
                                                        if (state.priorBackupFailed && !state.offline) Row(
                                                            Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
                                                        ) {
                                                            ShareHint("Не удалось защитить данные прежнего сайта. До повторной проверки не меняйте аккаунт.", Modifier.weight(1f))
                                                            ShareTextButton({ start.run { account.restore() } }, enabled = !start.busy) { Text("Повторить") }
                                                        }
                                                        if (state.offline) Row(
                                                            Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
                                                        ) {
                                                            ShareHint("Нет связи с сервером", Modifier.weight(1f))
                                                            ShareTextButton({ start.run { account.restore() } }, enabled = !start.busy) { Text("Повторить") }
                                                        }
                                                        when {
                                                            state.checking && state.user == null && path.startsWith("/char/") -> {
                                                                if (showSheetLoading) SheetLinkLoading()
                                                            }
                                                            privateRoute(path) && state.user == null -> Page {
                                                                if (state.checking) ShareSkeleton(Modifier.height(96.dp))
                                                                else ShareButton({ navigation.login() }) { Text("Войти в аккаунт") }
                                                            }
                                                            path == "/" -> Page { ShareSkeleton(Modifier.height(96.dp)) }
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
                                                            path.startsWith("/char/") -> SheetPage(
                                                                path.substringBefore('?').removePrefix("/char/"), loadingAllowed = showSheetLoading,
                                                            ) { PartyButton(it) }
                                                            path == "/sessions" -> SessionList()
                                                            path.startsWith("/sessions/") -> SessionPage(path.substringBefore('?').substringAfterLast('/'),
                                                                requested = if (path.contains("?view=journal")) path.substringAfter("occurrence=","0").toLongOrNull() else null,
                                                                reader = { view, content ->
                                                                    SessionReferences(space.catalogue,sessionContext(view.session),content)
                                                                },
                                                                music = { view, active, open -> MusicPage(view,active,open) }) { view, book, chapter, openChapter ->
                                                                MapWorkspace(view,book,chapter,openChapter)
                                                            }
                                                            path.startsWith("/join/") -> JoinPage(path,{ sheetMemory.select(it,it.portraitUrl()) }) { invitation ->
                                                                val all = sources.value.orEmpty()
                                                                val context = all.firstNotNullOfOrNull { game ->
                                                                    game.versions.find { it.id==invitation.sourceVersionId }?.let { game.context(it) }
                                                                } ?: all.filter { it.name==invitation.systemName }.preferred(null)
                                                                    ?: edition?.takeIf { invitation.systemName.isNullOrBlank() }
                                                                if (context == null) Page {
                                                                    ShareHint("Не удалось загрузить правила сессии.")
                                                                    ShareTextButton(sources::retry) { Text("Повторить") }
                                                                    ShareTextButton(navigation::back) { Text("Назад") }
                                                                } else CompositionLocalProvider(LocalCreationInvitation provides invitation) {
                                                                    CreationWithReader(context,all,account)
                                                                }
                                                            }
                                                            path == "/maps" || path.substringBefore('?') == "/maps/editor" ->
                                                                MapList(startNew = path == "/maps/editor",copySource=linkArgument(path,"copy"))
                                                            path.startsWith("/maps/editor/") -> MapPage(path.substringAfterLast('/'))
                                                            path == "/music" -> MusicPage()
                                                            path.substringBefore('?') == "/admin" && space.administration.reviewer -> AdminPage()
                                                            path == "/rules" -> {
                                                                if (edition == null) Loaded(sources) {
                                                                    ShareHint("Не удалось определить редакцию. Выберите игровую систему.")
                                                                } else LaunchedEffect(edition) { navigation.replace(edition.rulesRoot()) }
                                                            }
                                                            path.startsWith("/rules/") -> RulesPage(path)
                                                            creation || path.startsWith("/handbook") || path.substringBefore('?') == "/search" -> {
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
                                                                        if (chosen != null) {
                                                                            CreationWithReader(chosen,all,account)
                                                                        }
                                                                        else ShareHint("Эта игровая система недоступна.")
                                                                    }
                                                                    else HandbookPage(edition, path.substringBefore('?'))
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
                                if (navigation.search) ShareDialog(onDismissRequest={ navigation.search=false },
                                    title={ ShareHeading("Поиск по справочнику") },
                                    text={
                                        if (edition==null) ShareHint("Выберите игровую систему.")
                                        else key(space,edition) { GlobalSearch(edition) { navigation.search=false } }
                                    },confirmButton={ ShareTextButton({ navigation.search=false }) { Text("Закрыть") } })
                                if (navigation.auth) AuthDialog(account, navigation)
                                if (navigation.picker) EditionDialog(account, sources)
                                if (navigation.settings) ShareDialog(
                                    onDismissRequest = { navigation.settings = false },
                                    title = { ShareHeading(if(platform=="web") "DnD Share" else "DnD Share · Preview") },
                                    text = {
                                        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                            if (platform=="web") {
                                                val legacy = navigation.legacyPage?.invoke("/")
                                                if (!legacy.isNullOrEmpty()) {
                                                    val browser = androidx.compose.ui.platform.LocalUriHandler.current
                                                    Text("В прежней версии нужно войти отдельно. Данные аккаунта общие.")
                                                    ShareTextButton({ browser.openUri(legacy) }) { Text("Открыть прежнюю версию") }
                                                }
                                            } else Text("Данные аккаунта синхронизируются с dndshare.ru.")
                                            LocalLinkSettings.current?.let { open ->
                                                var failed by remember { mutableStateOf(false) }
                                                ShareHint("Чтобы открывать ссылки DnD Share в приложении, выберите нужные адреса в настройках Android.")
                                                ShareTextButton({ failed=!open() }) { Text("Настроить открытие ссылок") }
                                                if (failed) ShareHint("Откройте настройки приложения в Android и выберите «По умолчанию».")
                                            }
                                            ClientIssueButton()
                                            versionName?.let { ShareHint("Версия $it") }
                                        }
                                    },
                                    confirmButton = { ShareTextButton({ navigation.settings = false }) { Text("Закрыть") } },
                                )
                            }
                        }
                        InventoryHintLayer()
                        key(space) { NoticeStack() }
                    }
                }
            }
        }
    }
}

// Bind the layout subcomposition to the account before measuring it. A recreated
// Activity has a new Workspace instance, even when the owner and permissions match.
private data class PageScope(val owner:Long?, val revision:Int, val offline:Boolean)

@Composable
private fun AccountViewport(state:AccountState,content:@Composable BoxWithConstraintsScope.()->Unit) {
    key(PageScope(state.user?.id,state.revision,state.offline)) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(),content=content)
    }
}

private fun AccountState.waitingForOwner(path:String)=checking && user==null && (path=="/" || privateRoute(path))

@Composable
private fun PageFrame(state: AccountState,path: String,creation: Boolean,web:Boolean,content: @Composable () -> Unit) {
    if (state.waitingForOwner(path) ||
        ((path.startsWith("/sessions/") || path.startsWith("/maps/editor/")) && state.user != null) ||
        (path.startsWith("/char/") && path.endsWith("/print"))) {
        content()
        return
    }
    val sheetRoute = path.startsWith("/char/") || path == "/chars/preview"
    ShareWorkspace(
        edgeSwipeOnly = true,
        preferCollapsedRail = web && sheetRoute,
        sidebar = { expanded,overlay,toggle -> Sidebar(state,expanded,overlay,toggle,LocalReviewCount.current,web) },
        header = { openMenu ->
            if (!path.startsWith("/char/") && !creation && path != "/chars/preview") Header(state,openMenu)
        },
    ) {
        if (sheetRoute) {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                val desktop = LocalWindow.current == ShareWindow.Desktop
                val width = if (desktop) minOf(maxWidth, SheetDesktopMaxWidth) else maxWidth
                val sidePanels = desktop && width >= SheetThreeColumnMinWidth
                CompositionLocalProvider(LocalSheetSidePanels provides sidePanels) {
                    Box(Modifier.width(width).fillMaxHeight()) { content() }
                }
            }
        } else content()
    }
}

@Composable
private fun Header(state: AccountState, openMenu: (() -> Unit)?) {
    val nav = LocalNav.current
    val path = nav.displayPath(state)
    Row(
        Modifier.fillMaxWidth().background(Share.colors.header).heightIn(min = 64.dp)
            .padding(horizontal = if (openMenu == null || LocalWindow.current != ShareWindow.Phone) 16.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (openMenu != null) ShareIconButton(openMenu,Modifier.shareDrawerToggle()) {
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
            else -> "DnD Share"
        }
        Column(Modifier.weight(1f).padding(start = if (openMenu != null) 8.dp else 0.dp)) {
            val collection=nav.collectionTitle?.takeIf { path.startsWith("/handbook/") }
            if (collection==null) ShareHeading(title) else Row(verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Text("Справочник",Modifier.clickable { nav.go("/handbook") },fontWeight=FontWeight.Bold,
                    fontSize=18.sp,maxLines=1)
                Text("·",color=Share.colors.muted)
                if (collection.iconImageUrl!=null) HandbookArtwork(collection.iconImageUrl,collection.name,Modifier.size(21.dp))
                ShareTitle(collection.name, Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
            if (path != "/handbook" && !path.startsWith("/join/") && openMenu != null) LocalEdition.current?.let {
                if (!path.startsWith("/rules/") || it.rulesRoot() == rulesEdition(path)) {
                    Text(it.caption(), style = MaterialTheme.typography.labelSmall, color = Share.colors.secondary)
                }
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
                ShareMenu(open,{ open = false }) {
                    for ((key,name) in listOf("dnd5e" to "D&D 5e","vtm-v20" to "Vampire: TM","cyberpunk-red" to "Cyberpunk RED")) {
                        ShareActionItem(name, onClick = shareMenuExitAction { open = false; nav.go("/chars/new/$key") })
                    }
                }
            }
        } else if (path == "/sessions") {
            ShareButton({ nav.creatingSession = true }) {
                Icon(painterResource(Res.drawable.lucide_plus), null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (LocalWindow.current == ShareWindow.Phone) "Создать" else "Создать сессию")
            }
        } else if (path == "/maps") {
            ShareButton({ nav.go("/maps/editor") }) {
                Icon(painterResource(Res.drawable.lucide_plus),null,Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Создать")
            }
        }
    }
}

@Composable
private fun CreationWithReader(context: GameContext,all: List<GameSource>,account: Account) {
    CompositionLocalProvider(LocalWizardReader provides { item, library ->
        val type = library.metadata.types.find { it.id == item.typeId }
            ?: ru.dndshare.client.model.ItemType(item.typeId, "")
        val repo = LocalSpace.current.catalogue
        ReferenceReader(repo, null, library) {
            EntryCard(repo, library, item, type, {}, preview = true)
        }
    }) { CreationPage(context,all,account) { PrepareSheetArtwork(preview = true) } }
}
