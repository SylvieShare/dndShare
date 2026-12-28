package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun VampireSheet(editor: SheetEditor,totals:VampireTotals) {
    val wide = LocalWindow.current == ShareWindow.Desktop
    val sections = if (wide) listOf("База", "Личность", "Заметки")
        else listOf("База", "Характеристики", "Способности", "Преимущества", "Личность", "Заметки")
    val nav=LocalNav.current
    val linked=linkArgument(nav.current,"tab")
    val keys=if (wide) listOf("base","personality","journal") else vampireSheetIds
    var tab by rememberSaveable(editor.id,linked,wide) { mutableStateOf(sections.getOrElse(keys.indexOf(linked)) { "База" }) }
    fun select(index:Int) {
        tab=sections[index]
        nav.sheetSection(editor.id,keys[index].takeIf { index!=0 })
    }
    val current = tab.takeIf { it in sections } ?: "База"
    val icons = if (wide) listOf(Res.drawable.sheet_tab_personality,Res.drawable.sheet_tab_personality,Res.drawable.sheet_edit_note)
        else listOf(Res.drawable.sheet_tab_personality,Res.drawable.sheet_tab_stats,Res.drawable.sheet_tab_skills,
            Res.drawable.sheet_tab_magic,Res.drawable.sheet_tab_personality,Res.drawable.sheet_edit_note)
    val tabMotion = remember { ShareTabMotion() }
    SystemSections(sections,icons,sections.indexOf(current).coerceAtLeast(0),
        distribute=LocalWindow.current!=ShareWindow.Phone, motion=tabMotion) { select(it) }
    ShareTabPager(sections, current, { select(sections.indexOf(it)) }, swipeEnabled = !wide, tabMotion = tabMotion) { page ->
        Page {
            when {
                page == "База" && wide -> Row(horizontalArrangement=Arrangement.spacedBy(20.dp)) {
                    Column(Modifier.fillMaxWidth(.285f),verticalArrangement=Arrangement.spacedBy(15.dp)) {
                        VampireBase(editor,totals)
                    }
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(20.dp)) {
                        for ((title,range) in listOf("Характеристики" to 0..2,"Способности" to 3..5)) {
                            HeadingLine(title)
                            Row(horizontalArrangement=Arrangement.spacedBy(20.dp)) {
                                for (index in range) Column(Modifier.weight(1f)) { VampireGroups(editor,index..index) }
                            }
                        }
                        HeadingLine("Преимущества")
                        Row(horizontalArrangement=Arrangement.spacedBy(20.dp)) {
                            Column(Modifier.weight(1f)) { NamedRanks(editor,"disciplines","Дисциплины") }
                            Column(Modifier.weight(1f)) { NamedRanks(editor,"backgrounds","Предыстории") }
                            Column(Modifier.weight(1f)) { VampireGroups(editor,6..6) }
                        }
                        VampireGroups(editor,7..7)
                    }
                }
                page == "База" -> VampireBase(editor,totals)
                page == "Характеристики" -> VampireGroups(editor, 0..2)
                page == "Способности" -> VampireGroups(editor, 3..5)
                page == "Преимущества" -> Advantages(editor)
                page == "Личность" -> ShareTile(Modifier.fillMaxWidth()) { PersonalValue(editor,"clan_weakness","Слабость клана",true) }
                page == "Заметки" -> ShareTile(Modifier.fillMaxWidth()) { PersonalValue(editor,"notes","Заметки",true) }
            }
        }
    }
}

@Composable
private fun VampireBase(editor: SheetEditor,totals:VampireTotals) {
    val values = editor.sheet.values
    val wide = LocalWindow.current==ShareWindow.Desktop
    val tablet=LocalWindow.current==ShareWindow.Tablet
    val profile: @Composable () -> Unit = {
        StringLine("Имя персонажа",values.text("char_name"),editor.enabled,Modifier.fillMaxWidth(),true,true) {
            editor.set(listOf("char_name"),JsonPrimitive(it))
        }
        val portrait: @Composable () -> Unit = {
            var photo by remember { mutableStateOf(false) }
            val url = editor.sheet.portrait
            Box(Modifier.width(if(wide) 220.dp else if(tablet) 160.dp else 112.dp)
                .height(if(wide) 360.dp else if(tablet) 228.dp else 186.dp)
                .clip(MaterialTheme.shapes.large).background(Share.colors.selection)
                .clickable(editor.owner && editor.enabled,onClickLabel="Изменить фото") { photo=true },contentAlignment=Alignment.Center) {
                if (url!=null) Artwork(url,editor.sheet.name,Modifier.fillMaxSize())
                else Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Icon(painterResource(Res.drawable.lucide_image),null,Modifier.size(28.dp),tint=Share.colors.highlight)
                    Text("Фото",fontSize=12.sp,color=Share.colors.highlight)
                }
            }
            if (photo && editor.owner) FormDialog(onDismissRequest={ photo=false },title={ ShareHeading("Фото персонажа") },
                text={ PortraitField(values["ava"] as? JsonObject,false,editor.enabled) { image ->
                    editor.set(listOf("ava"),image ?: JsonNull);photo=false
                } },confirmButton={ ShareTextButton({ photo=false }) { Text("Закрыть") } })
        }
        val fields: @Composable () -> Unit = {
            Column {
                for ((key,label) in listOf("clan" to "Клан","nature" to "Натура","mask" to "Маска",
                    "persona" to "Амплуа","sire" to "Сир")) {
                    StringLine(label,values.text(key),editor.enabled,Modifier.fillMaxWidth(),prominent=key=="clan") {
                        editor.set(listOf(key),JsonPrimitive(it))
                    }
                }
            }
        }
        val showPortrait = editor.owner || editor.sheet.portrait != null
        if (wide) {
            if (showPortrait) portrait()
            fields()
        } else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(14.dp),
            verticalAlignment=Alignment.CenterVertically) {
            if (showPortrait) portrait()
            Box(Modifier.weight(1f)) { fields() }
        }
    }
    if (wide) profile() else ShareTile(Modifier.fillMaxWidth(),gap=12.dp) { profile() }
    if (tablet) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(14.dp)) {
        Column(Modifier.weight(1f)) { VampireHealth(editor,totals) }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            BloodPool(editor,totals)
            VampireProgress(editor,totals)
        }
    } else {
        VampireHealth(editor,totals)
        BloodPool(editor,totals)
        VampireProgress(editor,totals)
    }
}

@Composable
private fun VampireHealth(editor:SheetEditor,totals:VampireTotals) {
    val wide=LocalWindow.current==ShareWindow.Desktop
    val values=editor.sheet.values
    Panel {
        val wound=woundLevels.getOrNull(totals.lastWound)
        HeadingLine(if(wound==null) "Здоровье" else "Здоровье · "+wound.first+" "+wound.second)
        val health = values["health"].arrayValue()
        woundLevels.forEachIndexed { index, (name, penalty) ->
            val severity = when ((health.getOrNull(index) as? JsonPrimitive)?.contentOrNull) {
                "bashing" -> "/"
                "lethal" -> "X"
                "aggravated" -> "*"
                else -> ""
            }
            Row(Modifier.fillMaxWidth().heightIn(min=if(wide)32.dp else 38.dp)
                .clickable(enabled=editor.enabled,role=Role.Checkbox) {
                    editor.set(listOf("health"),totals.nextWound(values,index))
                }.semantics { contentDescription = name+" · "+severity.ifEmpty { "Нет ранения" } },
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Text(penalty,Modifier.width(30.dp),color=Share.colors.danger,fontSize=13.sp)
                Text(name,Modifier.weight(1f),fontSize=14.sp)
                Box(Modifier.size(25.dp).border(2.dp,Share.colors.outline,MaterialTheme.shapes.extraSmall),
                    contentAlignment=Alignment.Center) { Text(severity,color=Share.colors.danger,fontWeight=FontWeight.Bold) }
            }
        }
        ShareHint("/ поверхностный · X смертельный · * агравированный")
    }
}

@Composable
private fun BloodPool(editor:SheetEditor,totals:VampireTotals) {
    val values=editor.sheet.values
    Panel {
        HeadingLine("Запас крови")
        val pool = values["blood_pool"].objectValue()
        val maximum=totals.maximum
        val current=totals.current
        if (editor.enabled) {
            Counter("Максимум", maximum, 1..Int.MAX_VALUE) { editor.set(listOf("blood_pool"), changeBlood(pool, it, current)) }
            Counter("Осталось", current, 0..maximum) { editor.set(listOf("blood_pool"), changeBlood(pool, maximum, it)) }
        } else ShareValueRow("Осталось", "$current / $maximum")
        if (maximum <= 100) {
            Column(Modifier.widthIn(max=360.dp).fillMaxWidth()) {
                for (start in 1..maximum step 10) Row(Modifier.fillMaxWidth()) {
                    for (i in start until start+10) {
                        if (i>maximum) Spacer(Modifier.weight(1f))
                        else Box(Modifier.weight(1f).height(32.dp)
                            .clickable(enabled=editor.enabled,role=Role.Button) {
                                editor.set(listOf("blood_pool"),changeBlood(pool,maximum,if (current==i) i-1 else i))
                            }.semantics { contentDescription="Запас крови · $i";selected=i<=current },
                            contentAlignment=Alignment.Center) {
                            Box(Modifier.size(18.dp).background(if (i<=current) Share.colors.danger else Share.colors.raised,CircleShape))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VampireProgress(editor:SheetEditor,totals:VampireTotals) {
    Panel {
        HeadingLine("Опыт")
        totals.available?.let { ShareValueRow("Доступно",it.toString()) }
        ScoreEditor(editor,"xp_total","Всего опыта",totals.earned)
        ScoreEditor(editor,"xp_spent","Потрачено",totals.spent)
        Spacer(Modifier.height(10.dp))
        HeadingLine("Кошелёк")
        CurrencyRows(editor,listOf("1"),mapOf("1" to "Доллары"))
    }
}

@Composable
private fun Panel(content: @Composable () -> Unit) {
    if (LocalWindow.current==ShareWindow.Desktop) Column { content() }
    else ShareTile(Modifier.fillMaxWidth(),gap=4.dp) { content() }
}

@Composable
private fun HeadingLine(title: String) {
    Kicker(title)
    HorizontalDivider(Modifier.padding(top=6.dp,bottom=8.dp),color=Share.colors.border)
}

@Composable
private fun ScoreLine(label: String,score: Int,limit: Int,enabled: Boolean,
                      rename: (() -> Unit)?=null,change: (Int) -> Unit) {
    val wide = LocalWindow.current==ShareWindow.Desktop
    val filled = Color(0xfffcbe24)
    val buttons: @Composable () -> Unit = {
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            for (i in 1..limit) {
                val diameter = if (wide) 18.dp else if (limit==5) 29.dp else 26.dp
                Box(Modifier.width(diameter).height(if (wide) 28.dp else 36.dp)
                    .clickable(enabled=enabled,role=Role.Button) { change(if(i==score) score-1 else i) }
                    .semantics { contentDescription="$label · $i из $limit";selected=i<=score },
                    contentAlignment=Alignment.Center) {
                    Box(Modifier.size(if (wide) 14.dp else 18.dp)
                        .border(2.dp,if(i<=score) filled else Share.colors.outline,CircleShape)
                        .background(if (i<=score) filled else Color.Transparent,CircleShape))
                }
            }
        }
    }
    if (limit>5 && !wide) {
        Text(label,fontSize=14.sp)
        buttons()
    } else Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        val editable = rename!=null && enabled
        val field = Modifier.weight(1f).then(if (editable) Modifier.clickable { rename.invoke() }
            .heightIn(min=if(wide) 28.dp else 36.dp) else Modifier)
        Box(field,contentAlignment=Alignment.CenterStart) {
            Text(label.ifBlank { "—" },fontSize=if(wide) 12.sp else 14.sp,lineHeight=16.sp,
                maxLines=2,overflow=TextOverflow.Ellipsis)
        }
        buttons()
    }
}

@Composable
private fun VampireGroups(editor: SheetEditor, range: IntRange) {
    val values = editor.sheet.values
    for (index in range) {
        val (group,fields) = vtmPointGroups[index]
        Panel {
            HeadingLine(group)
            for ((key,label) in fields) {
                ScoreLine(label,values[key].number(),if(index==7)10 else 5,editor.enabled) {
                    editor.set(listOf(key),JsonPrimitive(it))
                }
            }
        }
    }
}

@Composable
private fun NamedRanks(editor: SheetEditor,key: String,label: String) {
    val values=editor.sheet.values
    val rows=values[key].arrayValue()
    Panel {
        HeadingLine(label)
        repeat(5) { index ->
            val row=rows.getOrNull(index).objectValue()
            val original=row.text("name")
            var editing by remember { mutableStateOf(false) }
            ScoreLine(original,row["value"].number(),5,editor.enabled,{ editing=true }) {
                editor.set(listOf(key),editVampireRow(values,key,index,name=original,points=it))
            }
            if (editing) {
                var name by remember(original) { mutableStateOf(original) }
                FormDialog(onDismissRequest={ editing=false },title={ ShareHeading(label) },
                    text={ ShareLabeledField(name,{name=it.take(160)},"Название") },
                    confirmButton={ ShareButton({
                        editor.set(listOf(key),editVampireRow(values,key,index,name=name.trim()))
                        editing=false
                    },enabled=editor.enabled && name!=original) { Text("Сохранить") } },
                    dismissButton={ ShareTextButton({ editing=false }) { Text("Отмена") } })
            }
        }
    }
}

@Composable
private fun Advantages(editor: SheetEditor) {
    NamedRanks(editor,"disciplines","Дисциплины")
    NamedRanks(editor,"backgrounds","Предыстории")
    VampireGroups(editor,6..7)
}
