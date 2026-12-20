package ru.dndshare.preview.characters

import ru.dndshare.preview.*

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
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
                .padding(horizontal=6.dp,vertical=3.dp),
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
    val compact=dnd && with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp()<380.dp }
    val signedIn=LocalSpace.current.user!=null
    var panel by remember { mutableStateOf("") }
    val iconAction = rememberAction()
    val canChangeIcon = editor.owner && LocalPhotos.current != null
    val hp = sheet.values["hp"].objectValue()
    val name = sheet.name
    val max = derived.hpMaximum()
    val current = hp["current"].number()
    val temp = hp["temp"].number()
    Column(Modifier.fillMaxWidth().shareGuideAnchor("sheet-heading").background(Share.colors.header)) {
        Row(Modifier.fillMaxWidth().heightIn(min = if(dnd) 73.dp else 73.dp).padding(horizontal = if(compact) 2.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if(compact) 3.dp else 8.dp)) {
            if ((wide || LocalWindow.current==ShareWindow.Desktop || (tablet && dnd)) && !preview) ShareTextButton({ nav.go("/chars") }) {
                Icon(painterResource(Res.drawable.lucide_arrow_left),null,Modifier.size(16.dp))
                Text("Персонажи",style = MaterialTheme.typography.labelSmall)
            } else ShareIconButton(nav::back) { Icon(painterResource(Res.drawable.lucide_arrow_left),"Назад") }
            val identity=Modifier.clickable(enabled=dnd || canChangeIcon,onClickLabel="Меню персонажа") {
                panel=if(dnd) "Персонаж" else "Иконка персонажа"
            }
            CharacterFace(sheet.iconImageUrl ?: sheet.portrait, name, Modifier.size(if(compact) 38.dp else 52.dp).then(identity))
            Column((if (wide) Modifier.widthIn(max = 200.dp) else Modifier.weight(1f)).then(identity)) {
                Text(name, style = if(dnd) MaterialTheme.typography.displayLarge.copy(fontSize=21.sp,lineHeight=25.sp)
                    else MaterialTheme.typography.titleLarge.copy(fontSize=20.sp,fontWeight=FontWeight.Bold),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (dnd && hp.isNotEmpty()) {
                    val tint = if (current <= max / 3) Share.colors.danger else Share.colors.success
                    BoxWithConstraints(Modifier.shareGuideAnchor("sheet-health").clip(MaterialTheme.shapes.small)
                        .background(tint.copy(alpha = .14f))
                        .border(1.dp, tint.copy(alpha = .45f), MaterialTheme.shapes.small)
                        .clickable(enabled = editor.enabled) { panel = "Хиты" }) {
                        val narrow=maxWidth<126.dp || current>=100 || max>=100 || temp>=100
                        val label="$current/$max"+if (temp>0) " +$temp" else ""
                        Row(Modifier.widthIn(min = if (narrow) 0.dp else 112.dp)
                            .padding(horizontal=if(narrow) 6.dp else 12.dp,vertical=3.dp),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
                            if(!narrow || this@BoxWithConstraints.maxWidth>=110.dp) Icon(painterResource(Res.drawable.lucide_heart),
                                "Хиты",Modifier.size(if(narrow) 15.dp else 18.dp),tint=tint)
                            if(narrow) {
                                BasicText(label, maxLines=1,softWrap=false,
                                    style=MaterialTheme.typography.titleMedium.copy(color=tint),
                                    autoSize=TextAutoSize.StepBased(8.sp,16.sp))
                            } else {
                                Text(current.toString(), style = MaterialTheme.typography.displayLarge.copy(
                                    fontSize = 29.sp, lineHeight = 30.sp, color = tint))
                                Text("/ $max", color = Share.colors.muted, fontSize = 12.sp,maxLines=1)
                                if (temp > 0) Text("+$temp", fontSize = 12.sp, color = Share.colors.info, maxLines = 1, softWrap = false)
                            }
                        }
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
            WorkspaceDivider()
            SheetMetrics(derived) { panel = it }
        }
        WorkspaceDivider()
    }
    if (panel.isEmpty()) return
    ActionMenu(asMenu=panel in setOf("Настройки листа","Кубики","Отдых","Персонаж","Редакция"),
        onDismissRequest = { if (!iconAction.busy) panel = "" }, title = { ShareHeading(if(panel=="Персонаж") name else panel) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (panel) {
                    "Персонаж" -> {
                        ShareHint(sheet.subtitle().ifBlank { sheet.sourceName })
                        val xp=sheet.values["lvl"].objectValue().text("exp")
                        if(xp.isNotBlank()) ShareValueRow("Опыт",xp)
                        if (canChangeIcon) ShareValueRow("Изменить иконку","›",onClick={ panel="Иконка персонажа" })
                        if (editor.owner) {
                            ShareValueRow("Изменить имя","›",onClick={ panel="Имя" })
                            if (levelUp!=null) ShareValueRow("Повысить уровень","›",onClick={ panel="";levelUp() })
                        }
                        if (hp.isNotEmpty() && editor.enabled)
                            ShareValueRow("Изменить хиты","$current / $max",onClick={ panel="Хиты" })
                        ShareValueRow("Состояния и эффекты","›",onClick={ panel="Состояния" })
                    }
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
                    "КД", "Скорость", "Маст." -> MetricSettings(panel,editor,derived)
                    "Хиты" -> HitTools(editor,hp,max)
                    "Кубики" -> {
                        var rolled by remember { mutableStateOf("") }
                        FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                            for (sides in listOf(4,6,8,10,12,20,100)) ShareTextButton({
                                rolled="d$sides   →   "+rollDice("1d$sides").total
                            }) { Text("d$sides") }
                        }
                        if(rolled.isNotEmpty()) ShareHeading(rolled)
                        Dice()
                    }
                    "Иниц." -> InitiativePanel(editor, derived) { panel = "" }
                    "Состояния" -> StatusList(editor,derived,embedded=true) { panel="" }
                    "Отдых" -> RestControls(editor, derived)
                    else -> {
                        if (editor.owner) {
                            if (dnd) ShareValueRow("Изменить имя","›",onClick={ panel="Имя" })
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
                        ShareTextButton({ panel = ""; nav.go(nav.current.substringBefore('?') + "/print") }) { Text("Версия для печати") }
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
        val width = (maxWidth / 6).coerceAtLeast(52.dp)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp),verticalAlignment = Alignment.CenterVertically) {
            @Composable fun metric(icon: DrawableResource, title: String, value: String = "") {
                val modifier = Modifier.clickable { open(title) }
                Box(modifier.width(width),contentAlignment = Alignment.Center) {
                    if (title!="КД") WorkspaceDivider(Modifier.align(Alignment.CenterStart).height(54.dp),vertical=true)
                    Column(Modifier.heightIn(min = 58.dp).padding(horizontal = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (title=="Кубики") Icon(painterResource(icon),null,Modifier.size(27.dp),tint=Share.colors.highlight)
                            else Icon(painterResource(icon), null, Modifier.size(if(width<60.dp) 16.dp else 21.dp), tint = Share.colors.muted)
                            if (value.isNotEmpty()) BasicText(value,Modifier.padding(start=2.dp),maxLines=1,softWrap=false,
                                style=LocalTextStyle.current.copy(color=Share.colors.text,fontWeight=FontWeight.Bold),
                                autoSize=TextAutoSize.StepBased(10.sp,if(width<60.dp) 16.sp else 19.sp))
                            if (title=="Скорость" && tablet) Text(" фт",fontSize=10.sp,color=Share.colors.muted)
                        }
                        Text(when {
                            title=="Состояния" -> if(width<58.dp) "Сост." else "+ состояние"
                            tablet && title=="Иниц." -> "Инициатива"
                            tablet && title=="Маст." -> "Мастерство"
                            else -> title
                        }, fontSize = if(width < 70.dp && title=="Состояния") 9.sp else 10.sp, fontWeight = FontWeight.SemiBold, lineHeight = 14.sp, color = Share.colors.secondary,maxLines = 1)
                    }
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
