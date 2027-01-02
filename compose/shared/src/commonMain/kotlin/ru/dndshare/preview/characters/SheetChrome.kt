package ru.dndshare.preview.characters

import ru.dndshare.preview.*

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.redRoleSummary
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal fun sheetLinkTab(name:String?):SheetTab = when(name) {
    "weapons" -> SheetTab.Actions
    "spells" -> SheetTab.Magic
    "abilities" -> SheetTab.Features
    "inventory" -> SheetTab.Inventory
    "personality" -> SheetTab.Personality
    "journal" -> SheetTab.Diary
    "history" -> SheetTab.History
    "basic-actions", "combat" -> SheetTab.Reference
    else -> SheetTab.Stats
}

internal fun SheetTab.sectionId(showReference:Boolean=false):String?=when(this) {
    SheetTab.Stats -> null
    SheetTab.Actions -> "weapons"
    SheetTab.Features -> "abilities"
    SheetTab.Inventory -> "inventory"
    SheetTab.Magic -> "spells"
    SheetTab.Personality -> "personality"
    SheetTab.Diary -> "journal"
    SheetTab.History -> "history"
    SheetTab.Reference -> if (showReference) "basic-actions" else "combat"
}

private val mutedSilver = Color(0xffdce4ef)

internal enum class SheetTab(val title: String, val icon: DrawableResource) {
    Stats("Статы", Res.drawable.tab_stats),
    Actions("Оружие", Res.drawable.tab_weapon),
    Magic("Магия", Res.drawable.tab_magic),
    Features("Способности", Res.drawable.tab_features),
    Inventory("Предметы", Res.drawable.tab_inventory),
    Personality("Личность", Res.drawable.tab_identity),
    Diary("Дневник", Res.drawable.tab_diary),
    Reference("Бой", Res.drawable.metric_initiative),
    History("История", Res.drawable.tab_history),
}

internal fun availableSheetTabs(dnd: Boolean, wide: Boolean, preview: Boolean, selected: String, owner: Boolean = true): List<SheetTab> {
    val tabs = if (dnd) SheetTab.entries.filter {
        (!wide || it != SheetTab.Stats) && (it != SheetTab.History || selected == it.name)
    } else listOf(SheetTab.Stats, SheetTab.Diary, SheetTab.History)
    return when {
        preview -> tabs - setOf(SheetTab.Diary, SheetTab.History)
        !owner -> tabs - SheetTab.History
        else -> tabs
    }
}

internal val LocalAsyncSheetArtwork = staticCompositionLocalOf { false }

/** Start loading the local artwork while the browser is still showing the
 * character list or wizard. Compose owns the decoded resources and their lifetime.
 * Do not block opening a sheet on images, or warm item and dictionary artwork here.
 */
@Composable
internal fun PrepareSheetArtwork(preview: Boolean) {
    if (!LocalAsyncSheetArtwork.current || !LocalForeground.current) return
    val icons = remember(preview) {
        buildSet {
            add(Res.drawable.character_placeholder)
            for (metric in HeaderMetric.entries) if (metric != HeaderMetric.Dice) add(metric.icon)
            for (tab in availableSheetTabs(true, false, preview, "")) add(tab.icon)
        }
    }
    for (icon in icons) key(icon) {
        painterResource(icon)
        Unit
    }
}

@Composable
internal fun SheetTabs(tabs: List<SheetTab>, current: SheetTab, motion: ShareTabMotion, select: (SheetTab) -> Unit, guideTarget: String? = null) {
    val wide = LocalWindow.current == ShareWindow.Desktop
    val tablet = LocalWindow.current == ShareWindow.Tablet
    val labels = remember(tabs,wide) {
        tabs.map { if (wide && it == SheetTab.Inventory) "Снаряжение" else it.title }
    }
    Box(Modifier.fillMaxWidth().background(Share.colors.header),contentAlignment=Alignment.Center) {
        ShareIconTabs(labels, tabs.indexOf(current), { select(tabs[it]) },
            Modifier.widthIn(max=if (tablet) 730.dp else 1600.dp).shareGuideAnchor("sheet-tabs")
                .padding(horizontal=6.dp,vertical=3.dp),
            selectedLabelOnly = !wide && !tablet, position = { motion.position }, centered = true) { index ->
            val active = tabs[index] == current
            Box(Modifier.guideControl("sheet-tab-"+tabs[index].name,guideTarget)) {
                GameIcon(
                    painterResource(tabs[index].icon), null, size = 26.dp,
                    mode = GameIconMode.Tinted, tint = lerp(mutedSilver, Share.colors.highlight, LocalShareTabProgress.current),
                    selected = active,
                )
            }
        }
    }
}

@Composable
private fun PassiveChecks(derived:DndDerivedValues) {
    val checks=remember(derived) { derived.passiveChecks() }
    if (checks.isEmpty()) return
    ShareTile(Modifier.fillMaxWidth().padding(6.dp),padding=PaddingValues(10.dp),gap=8.dp) {
        ShareHint("Пассивные показатели")
        for (check in checks) Row(verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(check.label,fontSize=14.sp,fontWeight=FontWeight.SemiBold)
                ShareHint(check.formula)
            }
            Text(check.score.passive.toString(),fontSize=20.sp,fontWeight=FontWeight.Bold,
                color=Share.colors.highlight)
        }
    }
}

@Composable
private fun compactSheetHeader(dnd: Boolean) =
    dnd && with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() < 380.dp }

@Composable
private fun SheetHeaderFrame(
    dnd: Boolean,
    wide: Boolean,
    compact: Boolean,
    metrics: @Composable () -> Unit,
    identity: @Composable RowScope.() -> Unit,
    actions: @Composable RowScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth().shareGuideAnchor("sheet-heading").background(Share.colors.header)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 73.dp).padding(horizontal = if (compact) 2.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 8.dp),
        ) {
            identity()
            if (wide && dnd) {
                metrics()
                Spacer(Modifier.weight(1f))
            }
            actions()
        }
        if (!wide && dnd) {
            WorkspaceDivider()
            metrics()
        }
        WorkspaceDivider()
    }
}

@Composable
internal fun SheetBack(dnd: Boolean, wide: Boolean, preview: Boolean) {
    val nav = LocalNav.current
    val window = LocalWindow.current
    val exit=nav.sheetExit(LocalSpace.current.user!=null)
    val leave={ if (preview) nav.back() else nav.replace(exit.route) }
    if ((wide || window == ShareWindow.Desktop || (window == ShareWindow.Tablet && dnd)) && !preview) {
        ShareTextButton(leave) {
            Icon(painterResource(Res.drawable.lucide_arrow_left), null, Modifier.size(16.dp))
            Text(if (exit.route=="/chars") "Персонажи" else exit.title, style = MaterialTheme.typography.labelSmall)
        }
    } else ShareIconButton(leave) { Icon(painterResource(Res.drawable.lucide_arrow_left), "Назад") }
}

@Composable
private fun SheetName(name: String, dnd: Boolean, modifier: Modifier = Modifier) {
    ShareTitle(
        name, modifier,
        style = if (dnd) MaterialTheme.typography.displayLarge.copy(fontSize = 21.sp, lineHeight = 25.sp)
            else MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold),
    )
}

@Composable
internal fun SheetLoadingHeader(sheet: CharacterSheet?, entry: SheetEntry?, dnd: Boolean, wide: Boolean, preview: Boolean) {
    val holder = LocalSpace.current.user?.id
    val own = holder != null && (sheet?.userId == holder || sheet == null && entry != null)
    val compact = compactSheetHeader(dnd)
    val tablet = LocalWindow.current == ShareWindow.Tablet
    val name = sheet?.name ?: entry?.name
    val portrait = sheet?.let { it.iconImageUrl ?: it.portrait } ?: entry?.portrait
    SheetHeaderFrame(dnd, wide, compact, metrics = { SheetMetrics(null, "", null) }, identity = {
        SheetBack(dnd, wide, preview)
        val icon = Modifier.size(if (compact) 38.dp else 52.dp)
        if (name == null) SheetPlaceholder(icon) else CharacterFace(portrait, name, icon)
        Column(if (wide && name == null) Modifier.width(112.dp) else if (wide) Modifier.widthIn(max = 200.dp)
            else Modifier.weight(1f)) {
            if (name == null) SheetPlaceholder(Modifier.width(90.dp).height(18.dp))
            else SheetName(name, dnd)
            if (dnd && (sheet == null || sheet.values["hp"].objectValue().isNotEmpty())) {
                SheetPlaceholder(Modifier.padding(top = 2.dp).size(if (compact) 104.dp else 132.dp, 38.dp))
            }
        }
    }, actions = {
        if (!preview && own) {
            ShareIconButton({}, enabled = false) { Icon(painterResource(Res.drawable.lucide_users), null) }
            if (dnd && (wide || tablet)) ShareIconButton({}, enabled = false) { Icon(painterResource(Res.drawable.lucide_moon), null) }
        }
        if (preview) ShareTextButton(LocalNav.current::back) { Text("К созданию") }
        else ShareIconButton({}, enabled = false) { Icon(painterResource(Res.drawable.lucide_settings), null) }
    })
}

@Composable
internal fun SheetHeader(
    editor: SheetEditor, derived: DndDerivedValues, wide: Boolean, preview: Boolean, levelUp: ((Int?) -> Unit)?, visibility: () -> Unit,
    clone: () -> Unit, history: () -> Unit, teach: (() -> Unit)?, edition: (Edition) -> Unit,
    party:@Composable ()->Unit,
) {
    val nav = LocalNav.current
    val sheet = editor.sheet
    val dnd = sheet.templateName == "DND5"
    val tablet = LocalWindow.current==ShareWindow.Tablet
    val compact = compactSheetHeader(dnd)
    val signedIn=LocalSpace.current.user!=null
    val linked=linkArgument(nav.current,"tab")
    var panel by remember(editor.id,linked) {
        mutableStateOf(if (dnd && editor.canEdit) when (linked) {
            "health" -> "Хиты"
            "states" -> HeaderMetric.States.label
            else -> ""
        } else "")
    }
    val iconAction = rememberAction()
    val canChangeIcon = editor.owner && LocalPhotos.current != null
    val hp = sheet.values["hp"].objectValue()
    val name = sheet.name
    val max = derived.hpMaximum()
    val current = hp["current"].number()
    SheetHeaderFrame(dnd, wide, compact, metrics = { SheetMetrics(derived, panel) { panel = it } }, identity = {
            SheetBack(dnd, wide, preview)
            val label = if (dnd) "Меню персонажа" else "Иконка персонажа"
            val identity = if (dnd || canChangeIcon) Modifier.clickable(onClickLabel = label) {
                panel = if (dnd) "Персонаж" else "Иконка персонажа"
            } else Modifier
            val portrait = Modifier.size(if (compact) 38.dp else 52.dp).then(identity)
                .then(if (dnd || canChangeIcon) Modifier.semantics { contentDescription = "$label · $name" } else Modifier)
            CharacterFace(sheet.iconImageUrl ?: sheet.portrait, name, portrait)
            Column(if (wide) Modifier.widthIn(max = 200.dp) else Modifier.weight(1f)) {
                SheetName(name, dnd, identity)
                if (dnd && hp.isNotEmpty()) {
                    SheetHealth(hp, max, readOnly = !editor.canEdit,
                        open = if (!editor.canEdit || editor.enabled) ({ panel = "Хиты" }) else null)
                } else if (sheet.templateName=="CYBERPUNK_RED") {
                    val roles=redRoleSummary(sheet.values,redRoleNames).replace(" · ","\u00a0·\u00a0")
                    Text(roles,color=Share.colors.secondary,fontSize=11.sp,lineHeight=14.sp,maxLines=2,
                        overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                } else if (dnd) ShareHint(sheet.subtitle().ifBlank { sheet.sourceName })
            }
    }, actions = {
            if (editor.owner && !preview) party()
            if (dnd && !preview && (wide || tablet) && editor.canEdit) ShareIconButton({ panel = "Отдых" }) {
                Icon(painterResource(Res.drawable.lucide_moon),"Отдых")
            }
            if (preview) ShareTextButton(nav::back) { Text("К созданию") }
            else ShareIconButton({ panel = "Настройки листа" },Modifier.shareGuideAnchor("sheet-settings")) {
                Icon(painterResource(Res.drawable.lucide_settings), "Настройки листа")
            }
    })
    if (panel.isEmpty()) return
    if (panel == "Настройки листа" || panel == "Персонаж") {
        val settings = panel == "Настройки листа"
        val close = { panel = "" }
        val ready = editor.enabled && !editor.saved.pending
        ShareActionMenu(close, anchor = ShareMenuAnchor.Pointer, width = 280.dp, maxHeight = 620.dp,
            footer = {
                if (settings && editor.canEdit && editor.saved.pending) {
                    ShareMenuDivider()
                    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Есть несинхронизированные данные", fontSize = 13.sp,
                            lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, color = Share.colors.warning)
                        ShareHint("Правок в очереди · ${editor.saved.draft.edits.size}")
                    }
                    if (editor.saved.draft.blocked == null) {
                        ShareActionItem("Синхронизировать", enabled = editor.enabled,
                            icon = { Icon(painterResource(Res.drawable.lucide_refresh_cw), null) },
                            onClick = editor::send)
                    }
                }
            }) {
            ShareMenuLabel(if (settings) sheet.sourceName + " · " + sheet.sourceVersion else name)
            if (!settings) {
                ShareHint(sheet.subtitle().ifBlank { sheet.sourceName }, Modifier.padding(horizontal = 10.dp))
                ShareMenuDivider()
                if (canChangeIcon) SheetAction("Изменить иконку", Res.drawable.lucide_image) { panel = "Иконка персонажа" }
            }
            if (editor.canEdit && dnd) SheetAction("Изменить имя", Res.drawable.lucide_pencil) { panel = "Имя" }
            if (dnd) {
                val xp = sheet.values["lvl"].objectValue()["exp"].number()
                if (editor.canEdit) SheetAction("Опыт и уровень · $xp", Res.drawable.lucide_award) { panel = "Опыт и уровень" }
                else ShareValueRow("Опыт", xp.toString())
            }
            if (levelUp != null) SheetAction("Повысить уровень", Res.drawable.lucide_plus) { close(); levelUp(null) }
            if (!settings) {
                if (hp.isNotEmpty()) {
                    val label=if (editor.canEdit) "Изменить хиты" else "Здоровье"
                    SheetAction("$label · $current / $max",Res.drawable.lucide_heart) { panel="Хиты" }
                }
                if (dnd) PassiveChecks(derived)
                SheetAction("Состояния и эффекты", Res.drawable.lucide_activity) { panel = "Состояния" }
            } else {
                if (editor.canEdit) {
                    if (dnd) SheetAction("Отдых", Res.drawable.lucide_moon) { panel = "Отдых" }
                    if (dnd && sheet.sourceVersionId != null) {
                        SheetAction("Источники персонажа", Res.drawable.lucide_book_open, editor.enabled) { panel = "Источники" }
                        if (editor.owner) SheetAction("Сменить редакцию", Res.drawable.lucide_book_open, ready) { panel = "Редакция" }
                    }
                    ShareMenuDivider()
                    ShareSubmenu("История и правки", close, icon = {
                        Icon(painterResource(Res.drawable.lucide_clock_3), null)
                    }) { done ->
                        SheetAction("Отменить правку", Res.drawable.lucide_undo_2,
                            editor.enabled && editor.saved.draft.undo.isNotEmpty()) { done(); editor.history(false) }
                        SheetAction("Повторить правку", Res.drawable.lucide_redo_2,
                            editor.enabled && editor.saved.draft.redo.isNotEmpty()) { done(); editor.history(true) }
                        SheetAction("История изменений", Res.drawable.lucide_clock_3) { done(); history() }
                    }
                    if (editor.owner) SheetAction(if (sheet.publicVisible) "Закрыть доступ" else "Открыть доступ по ссылке",
                        Res.drawable.lucide_link, ready) { close(); visibility() }
                    if (editor.owner) SheetAction("Создать копию", Res.drawable.lucide_copy, ready) { close(); clone() }
                } else if (!preview) {
                    SheetAction(if (signedIn) "Клонировать себе" else "Войти для копирования", Res.drawable.lucide_copy) {
                        close()
                        if (signedIn) clone() else nav.login()
                    }
                }
                SheetAction("Версия для печати", Res.drawable.lucide_book_open) {
                    close()
                    nav.printSheet()
                }
                ShareMenuDivider()
                if (teach != null) SheetAction("Пройти обучение снова", Res.drawable.lucide_info) { close(); teach() }
                LocalOpenReview.current?.let { open ->
                    SheetAction("Заявки по ошибкам · "+LocalReviewCount.current,Res.drawable.lucide_book_open) {
                        close()
                        open()
                    }
                }
                SheetAction("Персонажи", Res.drawable.lucide_users) { close(); nav.go("/chars") }

            }
        }
        return
    }
    if (panel == "Источники" && dnd && editor.canEdit && sheet.sourceVersionId != null) {
        SheetSourceSettings(editor) { panel = "" }
        return
    }
    val metric = HeaderMetric.entries.find { it.label == panel }
    if (metric != null) {
        val close = { panel = "" }
        when (metric) {
            HeaderMetric.Dice -> HeaderDice(editor.rolls, close)
            HeaderMetric.States -> HeaderStates(editor, derived, close)
            else -> MetricSettings(metric, editor, derived, close)
        }
        return
    }
    val close = { if (!iconAction.busy) panel = "" }
    val content: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (panel) {
                "Имя" -> EditableText(editor,"Имя",listOf("name"))
                "Иконка персонажа" -> {
                    val value = sheet.iconImageUrl?.let { buildJsonObject { put("url",it) } }
                    EditablePhoto(value, true, editor.enabled && !editor.saved.pending, iconAction, true) {
                        editor.icon(it)
                        panel = ""
                    }
                    if (editor.saved.pending) ShareHint("Дождитесь отправки изменений листа.")
                    else ShareHint("Иконка видна в списках персонажей и участников сессии.")
                }
                "Редакция" -> EditionSettings(editor) { next -> panel = ""; edition(next) }
                "Хиты" -> HitTools(editor,derived)
                "Опыт и уровень" -> ExperienceCalculator(editor, levelUp?.let { advance ->
                    { experience -> panel = ""; advance(experience) }
                })
                "Отдых" -> RestControls(editor, derived)
            }
        }
    }
    val title: @Composable () -> Unit = { ShareHeading(panel) }
    val closeButton: @Composable () -> Unit = {
        ShareTextButton(close, enabled = !iconAction.busy) { Text("Закрыть") }
    }
    if (panel in setOf("Отдых", "Редакция")) {
        ActionMenu(onDismissRequest = close, title = title, confirmButton = closeButton) {
            Column(Modifier.verticalScroll(rememberScrollState())) { content() }
        }
    } else FormDialog(onDismissRequest = close, title = title, confirmButton = closeButton,
        scrollable = true, text = content)
}

internal enum class HeaderMetric(val label: String, val title: String, val icon: DrawableResource, val field: String = "") {
    Armor("КД", "Класс доспеха", Res.drawable.metric_armor, "armor"),
    Speed("Скорость", "Скорость", Res.drawable.metric_speed, "speed"),
    Initiative("Иниц.", "Инициатива", Res.drawable.metric_initiative, "initiative"),
    Proficiency("Маст.", "Мастерство", Res.drawable.metric_proficiency, "prof_bonus"),
    Dice("Кубики", "Кубики", Res.drawable.lucide_hexagon),
    States("Состояния", "Состояния", Res.drawable.metric_states);

    val artworkTint: Color get() = when (this) {
        Armor -> Color(0xffaecdf7)
        Speed -> Color(0xffa4deca)
        Initiative -> Color(0xffffd895)
        Proficiency -> Color(0xffebc09b)
        States -> Color(0xfff39eae)
        Dice -> mutedSilver
    }

    fun value(derived: DndDerivedValues): String = when (this) {
        Armor -> derived.armor.total.toString()
        Speed -> derived.speed().toString()
        Initiative -> signed(derived.initiativeScore())
        Proficiency -> signed(derived.proficiency)
        States -> derived.sheet.values.dndConditionCount().takeIf { it > 0 }?.toString().orEmpty()
        Dice -> ""
    }
}

@Composable
private fun SheetMetrics(derived: DndDerivedValues?, panel: String, open: ((String) -> Unit)?) {
    val wide = LocalWindow.current == ShareWindow.Desktop
    BoxWithConstraints(Modifier.widthIn(max = if (wide) 480.dp else 520.dp)) {
        val width = (maxWidth / HeaderMetric.entries.size).coerceAtLeast(48.dp)
        val textWidth = width / LocalDensity.current.fontScale.coerceAtLeast(1f)
        val compact = textWidth < 61.dp
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            for (metric in HeaderMetric.entries) {
                val interaction = remember(metric) { MutableInteractionSource() }
                val value = derived?.let(metric::value).orEmpty()
                val selected = panel == metric.label
                val accent = selected || metric == HeaderMetric.States && value.isNotEmpty()
                val color = if (accent) Share.colors.highlight else Share.colors.muted
                val label = when {
                    metric == HeaderMetric.Speed && textWidth < 44.dp -> "Скор."
                    metric == HeaderMetric.States && compact -> "Сост."
                    metric == HeaderMetric.States && value.isEmpty() -> "+ состояние"
                    textWidth >= 76.dp && metric != HeaderMetric.Armor -> metric.title
                    else -> metric.label
                }
                Box(Modifier.width(width), contentAlignment = Alignment.Center) {
                    if (metric != HeaderMetric.Armor)
                        WorkspaceDivider(Modifier.align(Alignment.CenterStart).height(52.dp), vertical = true)
                    Column(Modifier.fillMaxWidth().padding(horizontal = 2.dp).clip(MaterialTheme.shapes.small)
                        .background(if (selected) Share.colors.selection else androidx.compose.ui.graphics.Color.Transparent)
                        .then(if (open == null) Modifier else Modifier.clickable(
                            interactionSource = interaction, indication = LocalIndication.current, onClickLabel = metric.title,
                        ) { open(metric.label) })
                        .heightIn(min = 58.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
                        Row(Modifier.height(29.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (metric == HeaderMetric.Dice) SystemDie(20, 30.dp, face = null, tint = Share.colors.highlight)
                            else GameIcon(
                                painterResource(metric.icon), null,
                                size = when {
                                    metric == HeaderMetric.States && value.isEmpty() -> 29.dp
                                    compact -> 21.dp
                                    else -> 26.dp
                                },
                                mode = GameIconMode.Tinted, tint = if (accent) Share.colors.highlight else metric.artworkTint,
                                selected = selected, interactionSource = interaction,
                            )
                            if (derived == null && metric.field.isNotEmpty()) {
                                SheetPlaceholder(Modifier.size(if (compact) 15.dp else 22.dp, 13.dp))
                            }
                            if (value.isNotEmpty()) BasicText(value, maxLines = 1, softWrap = false,
                                style = LocalTextStyle.current.copy(color = if (accent) color else Share.colors.text,
                                    fontWeight = FontWeight.Bold),
                                autoSize = TextAutoSize.StepBased(10.sp, if (compact) 16.sp else 19.sp))
                            if (metric == HeaderMetric.Speed && textWidth >= 79.dp)
                                Text("фт", fontSize = 10.sp, color = Share.colors.secondary)
                        }
                        BasicText(label, maxLines = 1, softWrap = false,
                            style = LocalTextStyle.current.copy(color = if (accent) color else Share.colors.secondary,
                                fontWeight = FontWeight.SemiBold, lineHeight = 14.sp, letterSpacing = 0.sp),
                            autoSize = TextAutoSize.StepBased(8.sp, 11.sp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetAction(label: String, icon: DrawableResource, enabled: Boolean = true, onClick: () -> Unit) {
    ShareActionItem(label, enabled = enabled, icon = {
        Icon(painterResource(icon), null)
    }, onClick = shareMenuExitAction(onClick))
}
