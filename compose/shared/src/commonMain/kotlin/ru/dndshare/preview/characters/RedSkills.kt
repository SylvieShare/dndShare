package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun RedSkills(actor:RedPlay,editor:SheetEditor,stats:RedModifiers,allowed:Boolean,
                       roll:(kotlinx.serialization.json.JsonObject)->Unit,quick:Boolean=false,openAll:()->Unit={}) {
    val rows=remember(actor) { actor.skillList() }
    val trained=rows.filter { it.rank>0 }
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("") }
    val groups=actor.core.data["groups"].objectValue()
    val shown=remember(rows,query,category,quick) {
        if (quick) trained.sortedByDescending { stats.base(it.ref)+it.rank }.take(5)
        else rows.filter { it.matches(category,query) }
    }
    if (!quick && LocalWindow.current!=ShareWindow.Phone) {
        RedAttributes(editor,RedHealth(actor,stats),if(LocalWindow.current==ShareWindow.Desktop) 10 else 5)
    }
    if (quick) {
        RedTitle("Изученные навыки") {
            ShareTextButton(openAll) { Text("Все · "+rows.size) }
        }
        if (shown.isEmpty()) ShareHint("Поднимите ранг навыка, чтобы он появился в сводке.")
    } else {
        SearchField(query,"Навык или специализация") { query=it }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            for ((code,label) in listOf("" to "Все","trained" to "Изученные · "+trained.size)+
                groups.keys.map { it to groups.text(it) }) {
                ShareChip(category==code,{category=code}) { Text(label) }
            }
        }
        if (shown.isEmpty()) {
            ShareHint("По такому запросу навыков нет.")
            ShareTextButton({ category="";query="" }) {Text("Сбросить фильтры")}
        }
    }
    val columns=when {
        quick -> 1
        LocalWindow.current==ShareWindow.Desktop -> 3
        LocalWindow.current==ShareWindow.Tablet -> 2
        else -> 1
    }
    val sections=if (quick) mapOf("" to shown) else shown.groupBy { it.ref.text("groupKey") }
    for ((group,entries) in sections) key(group) {
        if(!quick) RedTitle(groups.text(group).ifBlank { "Другие навыки" }) { ShareHint(entries.size.toString()) }
        for (line in entries.chunked(columns)) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                for (entry in line) key(entry.key,entry.row.text("uid")) {
                    Box(Modifier.weight(1f)) { SkillRow(actor,entry,editor,stats,allowed,roll) }
                }
                repeat(columns-line.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun SkillRow(actor:RedPlay,entry:RedSkillLine,editor:SheetEditor,stats:RedModifiers,allowed:Boolean,
                     roll:(kotlinx.serialization.json.JsonObject)->Unit) {
    val word=LocalRedDictionary.current.skills[entry.key]
    val value=stats.base(entry.ref)+entry.rank
    val stat=entry.ref.text("statKey")
    val raw=stats.score(stat)
    val extra=value-raw-entry.rank
    var editing by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    val color=if (entry.rank>0) redCyan else Share.colors.secondary
    val breakdown=stat+" "+raw+" + "+entry.rank+if(extra==0) "" else " "+signed(extra)
    Row(Modifier.fillMaxWidth().clip(redControl).background(Share.colors.surface).heightIn(min=66.dp)
        .padding(start=12.dp,end=4.dp,top=5.dp,bottom=5.dp),verticalAlignment=Alignment.CenterVertically) {
        word?.iconImageUrl?.let {
            HandbookArtwork(it,entry.title,Modifier.padding(end=8.dp).size(27.dp))
        }
        Column(Modifier.weight(1f).clickable(onClickLabel="О навыке") { info=true }.padding(vertical=4.dp)) {
            Text(entry.title,fontSize=15.sp,lineHeight=19.sp,fontWeight=FontWeight.Bold)
            Text(breakdown,fontSize=12.sp,lineHeight=17.sp,color=color)
        }
        ShareIconButton({ info=true },Modifier.size(36.dp)) {
            RedIcon(Res.drawable.lucide_info,label="Подробнее · "+entry.title)
        }
        if(editor.owner) ShareIconButton({ editing=true },Modifier.size(36.dp),enabled=editor.enabled) {
            RedIcon(Res.drawable.lucide_pencil,label="Изменить навык "+entry.title)
        }
        Row(Modifier.padding(horizontal=4.dp).clip(redControl).background(color.copy(alpha=.12f))
            .clickable(enabled=allowed,role=Role.Button,onClickLabel="Бросок · "+entry.title) {
                roll(redSkillRequest(actor,entry.key,entry.title,entry.row))
            }.heightIn(min=46.dp).widthIn(min=56.dp).padding(horizontal=8.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp,Alignment.CenterHorizontally)) {
            RedIcon(Res.drawable.lucide_dices,color)
            Text(value.toString(),fontSize=18.sp,fontWeight=FontWeight.Bold,color=color)
        }
    }
    if (editing) RedSkillEditor(actor,editor,entry.ref,entry.row.takeIf { it.isNotEmpty() }) { editing=false }
    if (info) ShareDialog(onDismissRequest={info=false},title={ShareHeading(entry.title)},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            ShareValueRow(actor.core.stats.firstOrNull { it.text("key")==stat }?.text("name") ?: stat,raw.toString())
            ShareValueRow("Ранг",entry.rank.toString())
            if (extra!=0) ShareValueRow("Эффекты, роль и ранения",signed(extra))
            ShareValueRow("До броска d10",value.toString(),filled=true)
            if(entry.ref["costMultiplier"].number(1)>1) ShareHint("Повышение ранга стоит вдвое больше IP.")
            val description=word?.desc.orEmpty().ifBlank {entry.ref.text("description")}.ifBlank { actor.catalogue[entry.key]?.data?.text("description").orEmpty() }
            if(description.isNotBlank()) RichDescription(description)
            else ShareHint("К значению до броска прибавляются результат d10, потраченная удача и ручной модификатор.")
        }
    },confirmButton={ShareTextButton({info=false}) {Text("Закрыть")}})
}
