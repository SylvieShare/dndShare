package ru.dndshare.preview.characters

import ru.dndshare.preview.*

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.creationStats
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
    "basic-actions" -> SheetTab.Reference
    else -> SheetTab.Stats
}

internal enum class SheetTab(val title: String, val icon: DrawableResource) {
    Stats("Статы", Res.drawable.sheet_tab_stats),
    Actions("Оружие", Res.drawable.sheet_tab_weapons),
    Magic("Магия", Res.drawable.sheet_tab_magic),
    Features("Способности", Res.drawable.sheet_tab_skills),
    Inventory("Предметы", Res.drawable.sheet_container_box),
    Personality("Личность", Res.drawable.sheet_tab_personality),
    Diary("Дневник", Res.drawable.sheet_edit_note),
    Reference("Памятка", Res.drawable.sheet_tab_actions),
    History("История", Res.drawable.lucide_clock_3),
}

@Composable
internal fun SheetTabs(tabs: List<SheetTab>, current: SheetTab, select: (SheetTab) -> Unit) {
    val wide = LocalWindow.current == ShareWindow.Desktop
    val tablet = LocalWindow.current == ShareWindow.Tablet
    val labels = tabs.map {
        when {
            wide && it == SheetTab.Inventory -> "Снаряжение"
            else -> it.title
        }
    }
    Box(Modifier.fillMaxWidth().background(Share.colors.header),contentAlignment=Alignment.Center) {
        ShareIconTabs(labels, tabs.indexOf(current), { select(tabs[it]) },
            Modifier.widthIn(max=if (tablet) 730.dp else 1600.dp).shareGuideAnchor("sheet-tabs")
                .padding(horizontal=6.dp,vertical=if(tablet) 3.dp else 6.dp),
            selectedLabelOnly = !wide && !tablet) { index ->
            Icon(painterResource(tabs[index].icon), null, Modifier.size(21.dp))
        }
    }
}

@Composable
internal fun SheetHeader(
    editor: SheetEditor, derived: DndDerivedValues, wide: Boolean, preview: Boolean, levelUp: (() -> Unit)?, visibility: () -> Unit,
    clone: () -> Unit, history: () -> Unit, teach: (() -> Unit)?, edition: (Edition) -> Unit,
    party:@Composable ()->Unit,
) {
    val nav = LocalNav.current
    val sheet = editor.sheet
    val dnd = sheet.templateName == "DND5"
    val tablet = LocalWindow.current==ShareWindow.Tablet
    val signedIn=LocalSpace.current.user!=null
    var panel by remember { mutableStateOf("") }
    val iconAction = rememberAction()
    val hp = sheet.values["hp"].objectValue()
    val name = sheet.name
    val max = derived.hpMaximum()
    val current = hp["current"].number()
    val temp = hp["temp"].number()
    Column(Modifier.fillMaxWidth().shareGuideAnchor("sheet-heading").background(Share.colors.header)) {
        Row(Modifier.fillMaxWidth().heightIn(min = if(dnd) 78.dp else 73.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if ((wide || LocalWindow.current==ShareWindow.Desktop || (tablet && dnd)) && !preview) ShareTextButton({ nav.go("/chars") }) {
                Icon(painterResource(Res.drawable.lucide_arrow_left),null,Modifier.size(16.dp))
                Text("Персонажи",style = MaterialTheme.typography.labelSmall)
            } else ShareIconButton(nav::back) { Icon(painterResource(Res.drawable.lucide_arrow_left),"Назад") }
            val changeIcon = editor.owner && LocalPhotos.current != null
            CharacterFace(sheet.iconImageUrl ?: sheet.portrait, name, Modifier.size(48.dp).then(
                if (changeIcon) Modifier.clickable(onClickLabel = "Изменить иконку персонажа") { panel = "Иконка персонажа" }
                else Modifier))

            Column(if (wide) Modifier.widthIn(max = 200.dp) else Modifier.weight(1f)) {
                Text(name, style = if(dnd) MaterialTheme.typography.displayLarge.copy(fontSize=21.sp,lineHeight=25.sp)
                    else MaterialTheme.typography.titleLarge.copy(fontSize=20.sp,fontWeight=FontWeight.Bold),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (dnd && hp.isNotEmpty()) {
                    val tint = if (current <= max / 3) Share.colors.danger else Share.colors.success
                    Row(Modifier.shareGuideAnchor("sheet-health").clip(MaterialTheme.shapes.small).background(tint.copy(alpha = .14f))
                        .border(1.dp, tint.copy(alpha = .45f), MaterialTheme.shapes.small)
                        .clickable(enabled = editor.enabled) { panel = "Хиты" }
                        .padding(horizontal = 12.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(painterResource(Res.drawable.lucide_heart), "Хиты", Modifier.size(18.dp), tint = tint)
                        Text(current.toString(), style = MaterialTheme.typography.displayLarge.copy(
                            fontSize = 26.sp, lineHeight = 29.sp, color = tint))
                        Text("/ $max", color = Share.colors.muted, fontSize = 12.sp)
                        if (temp > 0) Text("+$temp", fontSize = 12.sp, color = Share.colors.info, maxLines = 1, softWrap = false)
                    }
                } else if (sheet.templateName=="CYBERPUNK_RED") {
                    val names = rememberRequest(Unit) { redCore().roles.associate { it.text("key") to it.text("name") } }
                    Text(redRoleSummary(sheet.values,names.value.orEmpty()),color=Share.colors.secondary,fontSize=11.sp,lineHeight=14.sp,maxLines=2)
                } else if (dnd) ShareHint(sheet.subtitle().ifBlank { sheet.sourceName })
            }
            if (wide && dnd) {
                SheetMetrics(derived) { panel = it }
                Spacer(Modifier.weight(1f))
            }
            if (dnd && !preview) {
                party()
                if ((wide || tablet) && editor.owner) ShareIconButton({ panel = "Отдых" }) {
                    Icon(painterResource(Res.drawable.lucide_moon),"Отдых")
                }
            }
            if (editor.saved.pending) ShareIconButton(editor::send, enabled = editor.enabled) {
                Icon(painterResource(Res.drawable.lucide_refresh_cw),
                    "Отправить изменения · ${editor.saved.draft.edits.size}", tint = Share.colors.highlight)
            }
            if (preview) ShareTextButton(nav::back) { Text("К созданию") }
            else if (!dnd) ShareTextButton({ panel="Настройки листа" },Modifier.shareGuideAnchor("sheet-settings")) { Text("Меню") }
            else ShareIconButton({ panel = "Настройки листа" },Modifier.shareGuideAnchor("sheet-settings")) {
                Icon(painterResource(Res.drawable.lucide_settings), "Настройки листа")
            }
        }
        if (!wide && dnd) {
            HorizontalDivider(color = Share.colors.border)
            SheetMetrics(derived) { panel = it }
        }
        HorizontalDivider(color = Share.colors.border)
    }
    if (panel.isEmpty()) return
    ShareDialog(
        onDismissRequest = { if (!iconAction.busy) panel = "" }, title = { ShareHeading(panel) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (panel) {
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
                    "КД", "Скорость", "Маст." -> MetricSettings(panel,editor,derived)
                    "Хиты" -> HitTools(editor,hp,max)
                    "Кубики" -> Dice()
                    "Иниц." -> InitiativePanel(editor, derived) { panel = "" }
                    "Состояния" -> StatusList(editor,derived,embedded=true) { panel="" }
                    "Отдых" -> RestControls(editor, derived)
                    else -> {
                        if (editor.owner) {
                            if (dnd) EditableText(editor, "Имя", listOf("name"))
                            ShareTextButton({ editor.history(false) }, enabled = editor.enabled && editor.saved.draft.undo.isNotEmpty()) { Text("Отменить правку") }
                            ShareTextButton({ editor.history(true) }, enabled = editor.enabled && editor.saved.draft.redo.isNotEmpty()) { Text("Повторить правку") }
                            if (levelUp != null) ShareTextButton({ panel = ""; levelUp() }) { Text("Повысить уровень") }
                            if (dnd) ShareTextButton({ panel = "Отдых" }) { Text("Отдых") }
                            ShareTextButton({ visibility(); panel = "" }, enabled = editor.enabled && !editor.saved.pending) {
                                Text(if (sheet.publicVisible) "Закрыть доступ" else "Открыть доступ по ссылке")
                            }
                            ShareTextButton({ clone(); panel = "" }, enabled = editor.enabled && !editor.saved.pending) { Text("Создать копию") }
                            if (dnd && sheet.sourceVersionId != null) ShareTextButton({ panel = "Редакция" },
                                enabled = editor.enabled && !editor.saved.pending) { Text("Сменить редакцию") }
                            ShareTextButton({ history(); panel = "" }) { Text("История изменений") }
                        }
                        if (!editor.owner && !preview) ShareTextButton({
                            panel = ""
                            if (signedIn) clone() else nav.login()
                        },enabled=!iconAction.busy) { Text(if (signedIn) "Клонировать себе" else "Войти для копирования") }
                        ShareTextButton({ panel = ""; nav.go(nav.current + "/print") }) { Text("Версия для печати") }
                        if (teach != null) ShareTextButton({ panel = ""; teach() }) { Text("Пройти обучение снова") }
                        ShareHint(sheet.sourceName + " · " + sheet.sourceVersion)
                        ShareTextButton({ panel = ""; nav.go("/chars") }) { Text("Персонажи") }
                    }
                }
            }
        },
        confirmButton = { ShareTextButton({ panel = "" }, enabled = !iconAction.busy) { Text("Закрыть") } },
    )
}

@Composable
private fun SheetMetrics(derived: DndDerivedValues, open: (String) -> Unit) {
    val sheet = derived.sheet
    val bonus = derived.initiativeScore()
    val wide = LocalWindow.current == ShareWindow.Desktop
    val tablet = LocalWindow.current == ShareWindow.Tablet
    BoxWithConstraints(Modifier.widthIn(max = if (wide) 458.dp else 492.dp)) {
        val width = (maxWidth / 6).coerceAtLeast(58.dp)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp),verticalAlignment = Alignment.CenterVertically) {
            @Composable fun metric(icon: DrawableResource, title: String, value: String = "") {
                val modifier = Modifier.clickable { open(title) }
                Column(modifier.width(width).heightIn(min = 58.dp).padding(horizontal = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (title=="Кубики") Icon(painterResource(icon),null,Modifier.size(27.dp),tint=Share.colors.highlight)
                        else Icon(painterResource(icon), null, Modifier.size(21.dp), tint = Share.colors.muted)
                        if (value.isNotEmpty()) Text(" $value",fontSize = 19.sp,fontWeight = FontWeight.Bold,maxLines = 1)
                        if (title=="Скорость" && tablet) Text(" фт",fontSize=10.sp,color=Share.colors.muted)
                    }
                    Text(when {
                        title=="Состояния" -> "Состояние"
                        tablet && title=="Иниц." -> "Инициатива"
                        tablet && title=="Маст." -> "Мастерство"
                        else -> title
                    }, fontSize = 10.sp, lineHeight = 14.sp, color = Share.colors.secondary,maxLines = 1)
                }
            }
            metric(Res.drawable.lucide_shield, "КД", derived.armor.total.toString())
            metric(Res.drawable.lucide_footprints, "Скорость", derived.speed().toString())
            metric(Res.drawable.lucide_zap, "Иниц.", signed(bonus))
            metric(Res.drawable.lucide_award, "Маст.", signed(derived.proficiency))
            metric(Res.drawable.lucide_hexagon, "Кубики")
            metric(Res.drawable.lucide_activity, "Состояния")
        }
    }
}

@Composable
internal fun StatCards(editor: SheetEditor, derived: DndDerivedValues) {
    var selected by remember { mutableStateOf("") }
    var mode by remember(selected) { mutableStateOf("auto") }
    val sheet = editor.sheet
    @Composable fun card(id:String) {
        val index=creationStats.indexOf(id)
        val title = ru.dndshare.client.character.creation.statTitles[index]
        val score = derived.score(id)
        val modifier = derived.metrics.stats.getValue(id).modifier
        val stat = sheet.values[id].objectValue()
        val checks = remember(derived, id) { derived.checks(id) }
        val bonus = checks.save.bonus
        fun roll(save: Boolean) {
            val request = if (save) checks.save else checks.ability
            editor.rolls.prompt(request, if (mode == "auto") request.manualMode else mode)
        }
        ShareTile(Modifier.fillMaxWidth().padding(horizontal = 4.dp), onClick = { selected = id }, padding = PaddingValues(0.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 80.dp).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(3.dp).height(54.dp).background(Share.colors.muted, RoundedCornerShape(2.dp)))
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text(id, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Share.colors.muted)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(signed(modifier), fontSize = 32.sp, lineHeight = 37.sp, fontWeight = FontWeight.Bold, color = Share.colors.secondary)
                        Text("  ($score)", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Text("СПАС  |  " + signed(bonus), Modifier.clip(MaterialTheme.shapes.medium).clickable { roll(true) }
                    .background(Share.colors.raised).padding(horizontal = 10.dp, vertical = 8.dp), fontSize = 12.sp, lineHeight = 16.sp)
            }
        }
        var editing by remember(selected,id) { mutableStateOf<String?>(null) }
        @Composable fun editButton(skill:String,label:String) {
            if (editor.owner) ShareIconButton({ editing=skill },enabled=editor.enabled) {
                Icon(painterResource(Res.drawable.lucide_pencil),"Изменить · $label",
                    Modifier.size(16.dp),tint=Share.colors.highlight)
            }
        }
        if (selected==id && editing!=null && editor.owner) {
            StatEditor(editor,derived,id,editing?.takeIf(String::isNotBlank)) { editing=null }
        } else if (selected == id) ShareDialog(
            onDismissRequest = { selected = "" }, title = {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { ShareHeading(title) }
                    editButton("",title)
                }
            },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (editor.enabled) {
                        val base = stat["value"].objectValue()["base"].number(stat["value"].number(10))
                        Counter("База", base, 1..30) { editor.edit { listOf(sheet.manualStatPatch(id, it)) } }
                    }
                    if (checks.skills.isNotEmpty()) ShareHeading("Навыки")
                    for ((i,skill) in checks.skills.withIndex()) {
                        val label = skill.title + when (skill.proficiencyRank) {
                            2 -> " · ×2"
                            1 -> " · ×1"
                            else -> ""
                        }
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                ShareValueRow(label, signed(skill.bonus), filled = true, onClick = {
                                    val selectedMode=if(mode=="auto") skill.manualMode else mode
                                    selected = ""
                                    editor.rolls.prompt(skill,selectedMode)
                                })
                            }
                            editButton(checks.skillKeys[i],skill.title)
                        }
                        if (skill.skill==10L || skill.skill==9L) {
                            val passive=derived.metrics.stats.getValue(id).skills.getValue(checks.skillKeys[i]).passive
                            ShareHint("Пассивно · $passive")
                        }
                    }
                    for ((key, label) in listOf("auto" to "Автоматически", "normal" to "Обычно", "advantage" to "Преимущество", "disadvantage" to "Помеха")) {
                        ShareValueRow(label, if (mode == key) "Выбрано" else "", filled = mode == key, onClick = { mode = key })
                    }
                }
            },
            confirmButton = { ShareButton({ selected = ""; roll(false) }) { Text("Проверка " + signed(checks.ability.bonus)) } },
            dismissButton = { ShareTextButton({ selected = ""; roll(true) }) { Text("Спас " + signed(bonus)) } },
        )
    }
    if (LocalWindow.current==ShareWindow.Tablet) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            for (group in listOf(listOf("STR","DEX","INT"),listOf("CON","WIS","CHA"))) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    for (id in group) key(id) { card(id) }
                }
            }
        }
    } else for (id in creationStats) key(id) { card(id) }
}
