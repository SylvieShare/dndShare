package ru.dndshare.preview.characters

import ru.dndshare.preview.*
import kotlinx.coroutines.flow.first

import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.sylvieshare.ui.*

@Composable
private fun ViewerNote() {
    Row(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=9.dp),
        horizontalArrangement=Arrangement.spacedBy(9.dp),verticalAlignment=Alignment.CenterVertically) {
        Icon(painterResource(Res.drawable.lucide_eye),null,Modifier.size(16.dp),tint=Share.colors.muted)
        Text("Режим просмотра",fontSize=11.sp,lineHeight=14.sp,color=Share.colors.secondary,fontWeight=FontWeight.Bold)
        Text("Персонаж другого игрока.",Modifier.weight(1f),fontSize=11.sp,lineHeight=14.sp,
            color=Share.colors.muted)
    }
}

internal fun activeSheetSession(sessions:List<CharacterSession>,requested:String?):String? =
    sessions.selectedSession(requested)?.uuid

internal val SheetStatsWidth = 310.dp
internal val SheetUtilitiesWidth = 280.dp
internal val SheetThreeColumnMinWidth = SheetStatsWidth + 600.dp + SheetUtilitiesWidth
internal val SheetDesktopMaxWidth = SheetStatsWidth + LegacySheetCenterWidth + SheetUtilitiesWidth
internal val LocalSheetSidePanels = staticCompositionLocalOf { false }

/** The wizard already owns this immutable snapshot. No cache read, remote
 * refresh or lifecycle retry is needed before rendering it. */
@Composable
private fun <T> previewSnapshot(snapshot: T): Request<T> = remember(snapshot) {
    Request<T>().apply {
        value = snapshot
        loading = false
    }
}

@Composable
internal fun SheetPage(
    id: String, preview: SheetPreview? = null, loadingAllowed: Boolean? = null,
    party: @Composable (PartyAccess) -> Unit = {},
) = CompositionLocalProvider(LocalOverscrollFactory provides null) {
    // At a scroll boundary the sheet stops after its fling, without a second stretch animation.
    val space = LocalSpace.current
    val nav = LocalNav.current
    val session = linkArgument(nav.current, "session")
    val master = remember(space, id, preview, session) {
        if (session != null && preview == null && space.user != null) space.characters.masterSheet(id, session) else null
    }
    val repo = space.characters
    val gallery=LocalGalleryDisplay.current
    val request = if (preview != null) previewSnapshot(preview.saved)
    else rememberRequest(repo, id, master, cache = { repo.cached(id) }) {
        try { master?.open() ?: repo.open(id) }
        catch (error:Problem) {
            if (gallery!=null && error.status in setOf(401,403,404))
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { gallery.stop(id) }
            throw error
        }
    }
    val action = rememberAction()
    val memory = LocalSheetDisplayMemory.current
    val entry = memory.entry?.takeIf { it.id == id }
    val template = request.value?.sheet?.templateName ?: entry?.template
    val linked=linkArgument(nav.current,"tab")
    var selected by rememberSaveable(id,linked) { mutableStateOf(sheetLinkTab(linked).name) }
    fun selectTab(next:SheetTab) {
        selected=next.name
        if (preview==null) nav.sheetSection(id,next.sectionId())
    }
    // A neighbouring page can be composed before it is selected. Derive the
    // mode from the link on every change and keep the wizard preview local.
    var previewGuide by rememberSaveable(id) { mutableStateOf(false) }
    val showReference=if (preview==null) linked=="basic-actions" else previewGuide
    val tabMotion = remember { ShareTabMotion() }
    val showLoading = loadingAllowed ?: rememberSheetLoadingDelay(id).value
    val loading: @Composable (CharacterSheet?) -> Unit = {
        if (showLoading) SheetLoading(it, entry, template, selected, preview != null, tabMotion) { next -> selectTab(next) }
    }
    if (master==null && preview==null) {
        val shared=request.value?.sheet?.takeIf { it.userId!=space.user?.id }
        WatchSharedSheet(id,shared?.version,request)
    }
    val registry = androidx.compose.runtime.saveable.LocalSaveableStateRegistry
    CompositionLocalProvider(registry provides if (master != null && request.value?.sheet?.userId != space.user?.id) null else registry.current) {
    SheetPalette(template=="CYBERPUNK_RED") {
    val pane = if (preview == null) Modifier else Modifier.semantics { paneTitle = "Предпросмотр персонажа" }
    Column(Modifier.fillMaxSize().then(pane)) {
        if (request.value == null && request.loading) {
            loading(null)
            return@Column
        }
        val revoked=master?.revoked?.collectAsState()?.value==true
        if (revoked || request.value==null && request.failure!=null) {
            if (revoked || request.failureStatus in setOf(401,403,404)) {
                LaunchedEffect(id,gallery) { gallery?.stop(id);memory.forget(id) }
            }
            SheetFallback(request,revoked)
            return@Column
        }
        Loaded(request) { latest ->
            val live=remember(latest) { latest.displayed }
            WatchDisplayedPhotos(id,live.values)
            val repo = master?.repository(live) ?: space.characters
            val offline = LocalOffline.current
            if (master != null && live.userId != space.user?.id) {
                WatchMasterSheet(master,latest,offline,action.busy || request.loading,request::retry)
            }
            if (master != null && repo.masterSession != null) {
                MasterNotice(master, latest, action, offline) { action.run { request.value = repo.syncSnapshot(id, latest) } }
            }
            val editable=preview==null && live.userId==space.user?.id
            val rolls=remember(repo,id,editable,session) { RollPanelState(session) }
            val sources = if (preview != null) previewSnapshot(preview.library) else {
                val referenceIds=remember(live.data) { space.catalogue.referenceIds(live.data) }
                rememberRequest(id,live.userId,live.sourceId,latest.sheet.sourceVersionId,referenceIds) {
                    if (live.templateName!="DND5") return@rememberRequest Library(HandbookMetadata(),emptyMap())
                    space.sheetLibraries.load(id,live,referenceIds)
                }
            }
            // Sync follows the durable outbox, never a transient projection.
            // Recomputing values must not replay a different tab's pending packet.
            // Reconnect wakes the open sheet immediately. The global queue skips it.
            LaunchedEffect(repo,id,latest.pending,latest.draft.blocked,offline) {
                if (!offline && latest.pending && latest.draft.blocked==null) {
                    while (true) {
                        snapshotFlow { action.busy }.first { !it }
                        action.run {
                            try {
                                request.value=repo.syncSnapshot(id,request.value)
                            } catch (error:Problem) {
                                if (error.status in setOf(403,404) && repo.cached(id)==null) {
                                    request.failure=error.explanation()
                                    request.value=null
                                }
                                throw error
                            }
                        }
                        delay(30000)
                    }
                }
            }
            val display=sheetDisplay(id,latest,live,sources,editable,memory) { loading(live) } ?: return@Loaded
            val (saved,derived,data)=display
            val sheet=derived.sheet
            val current=latest==saved && sources.value==data && (repo.masterSession == null || !offline && !latest.pending)
            val dnd = sheet.templateName == "DND5"
            // An old membership reply may race a closed stream. Do not reopen a rejected room
            // during this visit. A transfer to another room should still be discovered immediately.
            var detached by remember(id,space) { mutableStateOf(emptySet<String>()) }
            val memberships = rememberRequest(id,space,editable,detached) {
                if (editable) repo.sessions(id).filterNot { it.uuid in detached } else emptyList()
            }
            val eventSession=repo.masterSession ?: activeSheetSession(memberships.value.orEmpty(),rolls.chosen)
            // PartyButton owns the single owner stream for every system.
            // A GM editing someone else's sheet has a separate, revocable grant.
            val editor=remember(repo,id,saved,editable,data,current,eventSession) {
                SheetEditor(saved,editable,action,repo,id,{ request.value=it },rolls,data,current,eventSession)
            }
            if (sheet.templateName=="DND5" && derived.missingEffects) {
                ShareHint("Не все состояния загружены. Показатели неполные, сотворение недоступно.")
                ShareTextButton(sources::retry) { Text("Обновить справочник") }
            }
            val red = sheet.templateName == "CYBERPUNK_RED"
            val window = LocalWindow.current
            val wide = dnd && LocalSheetSidePanels.current
            val tabs = availableSheetTabs(dnd, wide, preview != null, selected, editor.canEdit)
            val guide = sheetGuide(sheet, editable, data != null && !request.loading && !saved.pending, wide)
            val shown = guide.previewTab ?: selected
            val tab = tabs.find { it.name == shown } ?: tabs.first()
            val levelForm=rememberLevelForm(id,sheet)
            val level = sheet.values["lvl"].objectValue()["level"].number(1)
            val canAdvance = dnd && editor.owner && editor.enabled && !saved.pending && level in 1..19
            if (dnd && editor.owner && !saved.pending && level in 1..19) LevelUp(editor,levelForm)
            SheetHeader(editor, derived, wide, preview = preview != null,
                edition = { next -> action.run { request.value = repo.edition(id,saved,next) } },
                teach = if (guide.profile != null) guide::start else null,
                levelUp = if (canAdvance) levelForm::open else null, visibility = {
                action.run { repo.visibility(id, !sheet.publicVisible); request.retry() }
            }, clone = {
                action.run { nav.go("/char/" + repo.clone(id)) }
            }, history = { selectTab(SheetTab.History) }, party = {
                if (editable) party(PartyAccess(id,memberships,rolls.chosen,{ rolls.chosen=it },
                    { room -> detached=detached+room },
                    editor.enabled && !saved.pending && !request.loading && !action.busy,sheet,{ request.retry() }))
            })
            if (preview != null) Surface(color = Share.colors.selection, modifier = Modifier.fillMaxWidth()) {
                Box(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
                    Text("Предпросмотр черновика · только чтение", color = Share.colors.highlight,
                        fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            val sharing=rememberFormulaSharing(id,editor.owner)
            val descriptionRoll=remember(rolls,sharing,memberships) {
                sharing?.let { SheetDescriptionRolls(rolls,it,memberships) }
            }
            if (dnd) {
                SheetRollPanel(id,editor,derived,memberships,sharing) { request.value = it }
                if (editor.owner) PendingApplication(id,editor) { request.value = it }
            }
            var review by remember(saved) { mutableStateOf<SheetReview?>(null) }
            if (review==null && (!saved.pending || action.error != "Нет связи с сервером.")) Feedback(action)
            if (saved.draft.blocked != null) {
                ShareHint(saved.draft.blocked.orEmpty(), Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp))
                var confirm by remember { mutableStateOf(false) }
                if (confirm) ShareDialog(
                    onDismissRequest = { confirm = false },
                    text = { Text("Локальные правки этого листа будут удалены. Загрузить версию с сервера?") },
                    confirmButton = { ShareButton({ confirm = false; action.run { request.value = repo.discardConflict(id, saved) } }) { Text("Загрузить") } },
                    dismissButton = { ShareTextButton({ confirm = false }) { Text("Отмена") } },
                )
                var refreshed by remember(saved) { mutableStateOf(false) }
                FlowRow(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                    ShareTextButton({ action.run { review = repo.review(id, saved) } }, enabled = !action.busy) {
                        Text("Сравнить правки")
                    }
                    ShareTextButton({ confirm = true }, enabled = !action.busy) { Text("Принять версию сервера") }
                }
                review?.let { current ->
                    ReviewDialog(current, action, refreshed, change = {
                        refreshed = false
                        review = it
                    }, apply = {
                        action.run {
                            try {
                                request.value = repo.resolve(id, current)
                                review = null
                            } catch (changed: SheetReviewChanged) {
                                review = changed.updated
                                refreshed = true
                            }
                        }
                    })
                }
            }
            if (sources.failure != null && !saved.pending) ShareTextButton(sources::retry) { Text("Обновить данные справочника для расчётов") }
            val viewer=preview==null && !editor.canEdit
            if (viewer && (!dnd || wide)) ViewerNote()
            if (red || sheet.templateName == "VTM20") {
                if (sharing!=null) {
                    if (rolls.details?.formula==null) PendingFormulaNotice(sharing)
                    val rooms=memberships.value.orEmpty()
                    SheetRollResults(rolls,sharing,rooms,rooms.selectedSession(rolls.chosen))
                }
                CompositionLocalProvider(LocalSheetFormula provides descriptionRoll) {
                    if (tab == SheetTab.History) {
                        ShareTextButton({ selectTab(SheetTab.Stats) }) { Text("Вернуться к листу") }
                        Page { ChangeList(editor, repo, request::retry) }
                    } else if (red) RedSheet(id, editor, preview != null, memberships, master?.takeIf { repo.masterSession != null }) { request.value = it }
                    else VampireSheet(editor,requireNotNull(display.vampire))
                }
                return@Loaded
            }
            val combat = remember(derived) { CombatActions(derived) }
            val manualActions = remember(id,repo) { ManualActionEditor() }
            val transferRoom = memberships.value?.firstOrNull { it.uuid==eventSession && !it.isGm }
            val transfer = if (transferRoom!=null && editor.owner) rememberSheetTransfer(editor,transferRoom) { request.retry() } else null
            CompositionLocalProvider(LocalSheetFormula provides descriptionRoll,
                LocalCombat provides combat, LocalCombatSession provides !memberships.value.isNullOrEmpty(),
                LocalSheetTransfer provides transfer, LocalManualActionEditor provides manualActions) {
                manualActions.Form(editor,combat)
                Box(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxSize()) {
                        if (wide) {
                            Column(Modifier.width(SheetStatsWidth).fillMaxHeight().shareGuideAnchor("sheet-stats").verticalScroll(rememberScrollState()).padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)) { StatCards(editor, derived) }
                        }
                        Column(Modifier.weight(1f).fillMaxHeight()) {
                            SheetTabs(tabs,tab,tabMotion,::selectTab,guide.page?.target)
                            if (viewer && dnd && !wide) ViewerNote()
                            ShareTabPager(tabs,tab,::selectTab, swipeEnabled = !wide && guide.page == null,
                                tabMotion = tabMotion, warmFirstNeighbor = dnd && !wide && guide.page==null &&
                                    tabs.firstOrNull()==SheetTab.Stats && tabs.getOrNull(1)==SheetTab.Actions) { page ->
                                when (page) {
                                    SheetTab.Diary -> JournalPage(editor,space.journal,walkthrough=guide.page!=null,active=tab==page,
                                        notes=dnd && (editor.canEdit || sheet.values.text("notes").isNotBlank()))
                                    SheetTab.Actions -> AttackList(editor, derived)
                                    SheetTab.Magic -> Spells(id,editor,derived,!memberships.value.isNullOrEmpty(), selected = tab == page)
                                    SheetTab.Stats -> Page { if (dnd) StatCards(editor, derived) else ShareHint("Шаблон недоступен.") }
                                    SheetTab.Features -> Page { Abilities(editor, derived) }
                                    SheetTab.Inventory -> Page { Inventory(editor, derived) }
                                    SheetTab.Personality -> Page { Personality(editor) }
                                    SheetTab.History -> Page { if (tab == page) ChangeList(editor, repo, request::retry) }
                                    SheetTab.Reference -> key(showReference) {
                                        Page {
                                            CombatTab(editor,derived,showReference) {
                                                if (preview!=null) previewGuide=!previewGuide
                                                else nav.sheetSection(id,SheetTab.Reference.sectionId(!showReference))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (wide) {
                            Column(Modifier.width(SheetUtilitiesWidth).fillMaxHeight().verticalScroll(rememberScrollState()).padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                ShareTile(Modifier.fillMaxWidth()) {
                                    ShareHeading("Уровень $level")
                                    ShareHint(sheet.subtitle())
                                    if (canAdvance) ShareTextButton({ levelForm.open() }) { Text("Повысить уровень") }
                                }
                                if (sheet.values.dndConditionCount() > 0) StatusList(editor,derived)
                                SheetUtilities(editor,derived)
                            }
                        }
                    }
                    if (guide.page?.target == CalculatorTarget) {
                        val hp = sheet.values["hp"].objectValue()
                        ShareTile(Modifier.align(Alignment.BottomCenter).widthIn(max=450.dp).fillMaxWidth()
                            .padding(12.dp).shareGuideAnchor(CalculatorTarget), color=Share.colors.popup) {
                            ShareHeading("Хиты")
                            HealthCalculator(HealthPools(hp["current"].number().coerceAtLeast(0),
                                derived.hpMaximum(),hp["temp"].number().coerceAtLeast(0)),false) { _,_,_ -> }
                        }
                    }
                }
            }
        }
    }
}
}

}

/** The old revision stays mounted during a recalculation. A response for a
 * superseded document can only update its own request and never the new one. */
@Composable
private fun sheetDisplay(id:String,saved:SavedSheet,sheet:CharacterSheet,sources:Request<Library>,
                         editable:Boolean,memory:SheetDisplayMemory,loading: @Composable () -> Unit):SheetDisplay? {
    val data=sources.value
    val raw=remember(sheet,data) { DndDerivedValues(sheet,data?.entries.orEmpty(),data?.metadata ?: HandbookMetadata()) }
    if (sheet.templateName !in listOf("DND5","VTM20")) return SheetDisplay(saved,raw,data)
    val engine=LocalSheetEngine.current
    var previous by remember(id,sheet.userId,editable,engine) {
        mutableStateOf(if (editable) memory.get(id, sheet) else null)
    }
    val dnd = sheet.templateName == "DND5"
    if (dnd && sources.loading && data == null) {
        if (previous == null) loading()
        return previous
    }
    val statIcons = remember(data) {
        data?.metadata?.suggests?.get("16").orEmpty().filter { it.id in 1L..6L }.mapNotNull { it.iconImageUrl }
    }
    val artworkReady = !dnd || previous != null || handbookArtworkReady(statIcons)
    val calculated=rememberRequest(engine,raw) {
        if (sheet.templateName=="VTM20") raw to vampireTotals(sheet.values,engine)
        else raw.evaluate(engine,partial=true) to null
    }
    if (calculationFailed(calculated)) return null
    val value=calculated.value
    if (value==null || !artworkReady) {
        if (previous==null) loading()
        return previous
    }
    val next=remember(saved,value,data) { SheetDisplay(saved,value.first,data,value.second) }
    SideEffect {
        previous = next
        if (editable) memory.put(id, next)
    }
    return next
}

private suspend fun Characters.syncSnapshot(id:String,before:SavedSheet?):SavedSheet = try {
    flush(id)
} catch (failure:Problem) {
    if (failure.status!=409) throw failure
    val updated=cached(id)
    if (updated==null || updated==before) throw failure
    updated
}

internal class SheetEditor(
    val saved: SavedSheet, val owner: Boolean, private val action: Action,
    private val repo: Characters, val id: String, private val show: (SavedSheet) -> Unit, val rolls: RollPanelState = RollPanelState(),
    private val library:Library?=null,private val current:Boolean=true,val eventSession:String?=null,
) {
    val sheetItems get()=library?.entries.orEmpty()
    fun pauseEdits()=SheetEditor(saved,owner,action,repo,id,show,rolls,library,false)
    val sheet get() = saved.displayed
    val canEdit get() = owner || repo.masterSession != null
    val enabled get() = current && canEdit && !action.busy && !rolls.busy && !rolls.pending && !rolls.applying && saved.draft.blocked == null
    fun applyToSheet(api:SheetApplications,task:Action,complete:()->Unit,job:suspend ()->ApplicationReceipt) {
        if (!owner || !enabled || saved.pending || task.busy) return
        task.run {
            rolls.applying=true
            try {
                val receipt=job()
                show(receipt.sheet)
                rolls.acceptApplication(receipt)
                complete()
            } catch (e:IllegalArgumentException) {
                throw Problem(400,e.message ?: "Проверьте параметры применения.")
            } finally {
                withContext(NonCancellable) {
                    try { rolls.applying=api.pending(id) } finally { rolls.applicationUpdate++ }
                }
            }
        }
    }

    suspend fun icon(png: ByteArray?) = show(repo.icon(id, saved, png))
    suspend fun recordSave(outcome: StatusSaveOutcomes,total: Int) {
        require(owner && sheet.values["states"]==outcome.before)
        val next = outcome.resolve(total)
        if (next!=outcome.before) show(repo.edit(id,saved,listOf(
            SheetPatch(path=sheetPath("values","states"),value=next))))
    }
    suspend fun advance(patches:List<SheetPatch>,content:Library?) {
        if (!enabled || saved.pending) throw Problem(409,"Сначала дождитесь сохранения листа.")
        val edits=if (content==null) patches else withContext(Dispatchers.Default) {
            reconcileFeatures(sheet,patches,library?.entries.orEmpty()+content.entries,content.metadata)
        }
        show(repo.edit(id,saved,edits))
    }

    fun send() = action.run { show(repo.syncSnapshot(id,saved)) }
    fun history(redo: Boolean) = action.run { show(repo.undo(id, saved, redo)) }
    fun apply(patches: List<SheetPatch>, committed: () -> Unit) = checked(committed) { patches }
    fun edit(block: () -> List<SheetPatch>) = checked({},block=block)
    fun checked(committed:()->Unit,gear:CatalogueItem?=null,metadata:List<JsonObject> = emptyList(),block:()->List<SheetPatch>) {
        if (!enabled) return
        action.run {
            val patches = try {
                val edits=block()
                when {
                    library==null -> edits
                    gear?.typeId==19L -> reconcileFeatures(sheet,edits,library.entries+(gear.id to gear),library.metadata,true)
                    else -> reconcileFeatures(sheet,edits,library.entries,library.metadata)
                }
            } catch (e: IllegalArgumentException) {
                throw Problem(400, e.message ?: "Проверьте значения.")
            } catch (e: IllegalStateException) {
                throw Problem(409, e.message ?: "Действие больше недоступно.")
            }
            if (patches.isNotEmpty()) {
                show(repo.edit(id,saved,patches,metadata))
                committed()
            }
        }
    }
    fun set(keys: List<String>, value: JsonElement) = edit {
        listOf(SheetPatch(path = sheetPath("values", *keys.toTypedArray()), value = value))
    }
}
