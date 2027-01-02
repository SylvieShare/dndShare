package ru.dndshare.preview.characters

import ru.dndshare.preview.*

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.creationStats
import ru.dndshare.client.model.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun StatCards(editor: SheetEditor, derived: DndDerivedValues) {
    val passives=remember(derived) { derived.passiveChecks().associateBy { it.skill } }
    @Composable fun card(id: String) {
        val checks = remember(derived,id) { derived.checks(id) }
        val values = derived.metrics.stats.getValue(id)
        val meta = derived.metadata.suggests["16"]?.firstOrNull { it.id==creationStats.indexOf(id)+1L }
        val title = meta?.value?.takeIf(String::isNotBlank) ?: checks.ability.title
        val tint = meta?.color?.removePrefix("#")?.takeIf { it.length==6 }?.toIntOrNull(16)
            ?.let { Color(it or 0xff000000.toInt()) } ?: statPalette[creationStats.indexOf(id)]
        var editing by remember { mutableStateOf<String?>(null) }
        if (editing!=null && editor.canEdit) {
            StatEditor(editor,derived,id,editing?.takeIf(String::isNotBlank)) { editing=null }
        }
        val compact = LocalWindow.current != ShareWindow.Desktop
        StatCardSurface(tint) {
            StatCardHeader {
                if (!meta?.iconImageUrl.isNullOrBlank()) {
                    Artwork(meta.iconImageUrl, title, Modifier.size(if (compact) 48.dp else 40.dp),
                        handbook = true, fit = true)
                }
                Column(Modifier.weight(1f)) {
                    val editable = editor.enabled && editor.canEdit
                    val editLabel = "Изменить характеристику · $title"
                    val name = Modifier.fillMaxWidth().then(if (editable) Modifier
                        .clickable(onClickLabel = editLabel) { editing = "" }
                        .semantics { contentDescription = editLabel } else Modifier)
                    BasicText(title.uppercase(), name,
                        style = LocalTextStyle.current.copy(color = Share.colors.muted,
                            lineHeight = 16.sp, fontWeight = FontWeight.Bold),
                        autoSize = TextAutoSize.StepBased(8.sp, if (compact) 14.sp else 12.sp),
                        maxLines = 1, softWrap = false)
                    var anchor by remember { mutableStateOf<IntRect?>(null) }
                    val focus = remember { FocusRequester() }
                    val inputMode = LocalInputModeManager.current
                    val mode = remember(derived, checks.ability) { derived.resolvedRollMode(checks.ability) }
                    val score = derived.score(id)
                    val checkLabel = checks.ability.rollControlLabel(mode, score)
                    Row(Modifier.onGloballyPositioned { anchor = it.boundsInWindow().roundToIntRect() }
                        .focusRequester(focus)
                        .clickable(onClickLabel = "Проверка · $title") {
                            editor.rolls.prompt(checks.ability, stat = StatTarget(id, bounds = anchor,
                                restoreFocus = focus.takeIf { inputMode.inputMode == InputMode.Keyboard }))
                        }.semantics { contentDescription = checkLabel },
                        verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(signed(values.modifier), Modifier.clearAndSetSemantics {},
                            fontSize = if (compact) 36.sp else 30.sp,
                            lineHeight = 36.sp, fontWeight = FontWeight.Bold, color = tint)
                        Text("($score)", Modifier.padding(bottom = 3.dp).clearAndSetSemantics {}, fontSize = 14.sp,
                            lineHeight = 17.sp, color = Share.colors.secondary, fontWeight = FontWeight.SemiBold)
                        ModeIcon(mode, compact, Modifier.align(Alignment.CenterVertically).clearAndSetSemantics {})
                    }
                }
                CheckButton(derived, checks.save, save = true) { bounds, focus ->
                    editor.rolls.prompt(checks.save, stat = StatTarget(id, save = true, bounds = bounds, restoreFocus = focus))
                }
            }
            if (checks.skills.isNotEmpty()) Spacer(Modifier.height(2.dp))
            for ((i,skill) in checks.skills.withIndex()) key(checks.skillKeys[i]) {
                val code=checks.skillKeys[i]
                val desc=derived.metadata.suggests["15"]?.firstOrNull { it.id==skill.skill }?.desc.orEmpty()
                val passive=passives[skill.skill]?.score?.passive
                var showing by remember { mutableStateOf(false) }
                StatSkillRow {
                    Box(Modifier.weight(1f)) {
                        val detailsLabel = "Описание · ${skill.title}"
                        Row(Modifier.fillMaxWidth().clickable(onClickLabel = detailsLabel) {
                            showing = true
                        }.semantics { contentDescription = detailsLabel }.padding(vertical = 8.dp, horizontal = 1.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(skill.title, Modifier.weight(1f, fill = false), fontSize = 15.sp, lineHeight = 20.sp)
                            ProficiencyIcon(skill.proficiencyRank)
                        }
                        if (showing) ActionMenu({ showing=false },anchored=true,title={ ShareHeading(skill.title) },
                            confirmButton={
                                if(editor.canEdit) ShareTextButton({ showing=false; editing=code },enabled=editor.enabled) {
                                    Text("Редактировать")
                                }
                                ShareButton({ showing=false; editor.rolls.prompt(skill, stat = StatTarget(id, code)) }) { Text("Проверка") }
                            }) {
                            Column(Modifier.verticalScroll(rememberScrollState())) {
                                if (passive != null) ShareHint("Пассивно · $passive")
                                if(desc.isNotBlank()) RichDescription(desc)
                                val sources = remember(derived, id, code, skill) { derived.statSources(skill, id, code) }
                                StatBreakdown(derived, id, skill, sources, showTotal = true)
                            }
                        }
                    }
                    CheckButton(derived, skill, save = false) { bounds, focus ->
                        editor.rolls.prompt(skill, stat = StatTarget(id, code, bounds = bounds, restoreFocus = focus))
                    }
                }
            }
        }
    }
    StatCardLayout { card(it) }
}

@Composable
internal fun StatLoadingCards(sheet: CharacterSheet?) {
    val compact = LocalWindow.current != ShareWindow.Desktop
    StatCardLayout { id ->
        val tint = statPalette[creationStats.indexOf(id)]
        val skillCount = statSkills(id, sheet?.values?.get(id).objectValue()).size
        StatCardSurface(tint) {
            StatCardHeader {
                SheetPlaceholder(Modifier.size(if (compact) 48.dp else 40.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SheetPlaceholder(Modifier.size(82.dp, 12.dp))
                    SheetPlaceholder(Modifier.size(56.dp, 24.dp))
                }
                SheetPlaceholder(Modifier.size(if (compact) 76.dp else 64.dp, if (compact) 32.dp else 28.dp))
            }
            if (skillCount != 0) Spacer(Modifier.height(2.dp))
            repeat(skillCount) {
                StatSkillRow {
                    Box(Modifier.weight(1f)) { SheetPlaceholder(Modifier.size(74.dp, 12.dp)) }
                    SheetPlaceholder(Modifier.size(if (compact) 64.dp else 52.dp, if (compact) 32.dp else 28.dp))
                }
            }
        }
    }
}

@Composable
private fun StatCardLayout(card: @Composable (String) -> Unit) {
    if (LocalWindow.current == ShareWindow.Tablet) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (group in listOf(listOf("STR", "DEX", "INT"), listOf("CON", "WIS", "CHA"))) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (id in group) key(id) { card(id) }
                }
            }
        }
    } else for (id in creationStats) key(id) { card(id) }
}

@Composable
private fun StatCardSurface(tint: Color, content: @Composable ColumnScope.() -> Unit) {
    val strip = Modifier.drawWithContent {
        drawContent()
        val stroke = 3.dp.toPx()
        val margin = 14.dp.toPx()
        drawLine(tint, Offset(stroke / 2, margin), Offset(stroke / 2, size.height - margin),
            strokeWidth = stroke, cap = StrokeCap.Round)
    }
    ShareTile(Modifier.fillMaxWidth().padding(horizontal = 4.dp).then(strip),
        padding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 10.dp), gap = 0.dp, content = content)
}

@Composable
private fun StatCardHeader(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
private fun StatSkillRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 38.dp), verticalAlignment = Alignment.CenterVertically, content = content)
}

internal val statPalette = listOf(Color(0xffed9186),Color(0xff79d3ac),Color(0xffffb578),
    Color(0xff91bcfa),Color(0xffccb3ff),Color(0xfff099c1))

@Composable
private fun ProficiencyIcon(rank: Int) {
    if (rank <= 0) return
    val expert = rank >= 2
    Icon(painterResource(if (expert) Res.drawable.lucide_gem else Res.drawable.lucide_circle_check),
        if (expert) "Экспертиза" else "Владение", Modifier.size(14.dp), tint = Share.colors.secondary)
}

@Composable
private fun ModeIcon(resolved: ResolvedRollMode, compact: Boolean, modifier: Modifier = Modifier) {
    val mode = resolved.mode
    if (resolved.cancelled) {
        Box(modifier.size(if (compact) 32.dp else 28.dp).clearAndSetSemantics {
            contentDescription = "Преимущество и помеха взаимно отменяются"
        }, contentAlignment = Alignment.Center) {
            Text("=", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Share.colors.secondary)
        }
        return
    }
    if (mode == "normal") return
    val advantage = mode == "advantage"
    SystemDie(20, if (compact) 32.dp else 28.dp, tint = if (advantage) Share.colors.success else Share.colors.danger,
        modifier = modifier, mode = mode)
}

private fun SheetRollRequest.rollControlLabel(mode: ResolvedRollMode, score: Int? = null): String = buildString {
    if (kind != "saving_throw") append("Проверка · ")
    append(title)
    append(" · ")
    append(signed(bonus))
    if (score != null) append(" · значение $score")
    when {
        proficiencyRank >= 2 -> append(" · экспертиза")
        proficiencyRank == 1 -> append(" · владение")
    }
    when {
        mode.cancelled -> append(" · преимущество и помеха взаимно отменяются")
        mode.mode == "advantage" -> append(" · преимущество")
        mode.mode == "disadvantage" -> append(" · помеха")
    }
}

@Composable
private fun CheckButton(
    derived: DndDerivedValues, request: SheetRollRequest, save: Boolean, roll: (IntRect?, FocusRequester?) -> Unit,
) {
    val compact = LocalWindow.current != ShareWindow.Desktop
    val width = if (compact) 64.dp else 52.dp
    var bounds by remember { mutableStateOf<IntRect?>(null) }
    val focus = remember { FocusRequester() }
    val inputMode = LocalInputModeManager.current
    val mode = remember(derived, request) { derived.resolvedRollMode(request) }
    val background = when (mode.mode) {
        "advantage" -> Share.colors.success.copy(alpha = .12f)
        "disadvantage" -> Share.colors.danger.copy(alpha = .12f)
        else -> Share.colors.raised
    }
    if (mode.mode != "normal" || mode.cancelled) {
        ModeIcon(mode, compact, Modifier.clearAndSetSemantics {})
        Spacer(Modifier.width(6.dp))
    }
    val interactions = remember { MutableInteractionSource() }
    // Keep the larger hit target while drawing all feedback inside the visible value.
    Box(Modifier.onGloballyPositioned { bounds = it.boundsInWindow().roundToIntRect() }
        .heightIn(min = if (save) 48.dp else 38.dp)
        .focusRequester(focus)
        .clickable(interactionSource = interactions, indication = null,
            onClickLabel = request.title, onClick = { roll(bounds, focus.takeIf { inputMode.inputMode == InputMode.Keyboard }) })
        .semantics { contentDescription = request.rollControlLabel(mode) }, contentAlignment = Alignment.Center) {
        Row(Modifier.widthIn(min = if (save) width + 12.dp else width)
            .clearAndSetSemantics {}
            .heightIn(min = if (compact) 32.dp else 28.dp)
            .clip(MaterialTheme.shapes.small)
            .background(background)
            .indication(interactions, LocalIndication.current)
            .padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically) {
            if (save) {
                Text("СПАС", fontSize = 11.sp, color = Share.colors.secondary)
                VerticalDivider(Modifier.height(11.dp), color = Share.colors.muted)
                ProficiencyIcon(request.proficiencyRank)
            }
            Text(signed(request.bonus), fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
        }
    }
}
