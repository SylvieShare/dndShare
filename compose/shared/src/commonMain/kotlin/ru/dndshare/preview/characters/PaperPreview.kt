package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

// Fixed paper palette shared by the device preview and the printer's static document.
private val ink = Color(0xff201d19)
private val rule = Color(0xff897961)
private val faint = Color(0xffc8baa0)
private val paper = Color(0xfffffefa)
private val desk = Color(0xffe9e5dc)

@Composable
internal fun PaperPreview(request: Request<PrintModel>,back: () -> Unit,available:Boolean,
                          failed:Boolean,portrait:Request<PrintPortrait>?,print:(PrintModel) -> Unit) {
    val result=remember(request.value,portrait?.value) { request.value?.withPortrait(portrait?.value) }
    if (result==null) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            ShareTextButton(back) { Text("К персонажу") }
            Loaded(request) {}
        }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(desk)) {
        val compact = maxWidth < 740.dp
        val inset = if (compact) 12.dp else 20.dp
        Column(Modifier.fillMaxSize().padding(horizontal=inset).padding(top=if (compact) 12.dp else 28.dp),
            horizontalAlignment=Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max=794.dp).fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,
                verticalAlignment=Alignment.CenterVertically) {
                ShareTextButton(back,Modifier.background(paper,RoundedCornerShape(8.dp))) {
                    Icon(painterResource(Res.drawable.lucide_arrow_left),null,Modifier.size(16.dp),tint=ink)
                    Spacer(Modifier.width(6.dp))
                    Text("К персонажу",color=ink,fontSize=13.sp)
                }
                ShareTextButton({ print(result) },Modifier.background(ink,RoundedCornerShape(8.dp)),enabled=available && portrait?.loading!=true) {
                    Text(if (portrait?.loading==true) "Готовим портрет…" else "Печать / PDF",color=paper,fontSize=13.sp)
                }
            }
            if (failed || !available) Text("Не удалось открыть системный диалог печати.",color=ink)
            if (portrait?.failure!=null && !portrait.loading) {
                Row(Modifier.widthIn(max=794.dp).fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text("Портрет недоступен. Можно напечатать лист без него.",Modifier.weight(1f),fontSize=13.sp,color=ink)
                    ShareTextButton(portrait::retry) { Text("Повторить",color=ink) }
                }
            }
            Spacer(Modifier.height(14.dp))
            LazyColumn(Modifier.widthIn(max=794.dp).fillMaxWidth().weight(1f)
                .shadow(10.dp).background(paper).padding(horizontal=if(compact) 8.dp else 20.dp)
                .border(1.dp,rule).padding(4.dp).border(1.dp,faint),
                contentPadding=PaddingValues(horizontal=if(compact) 10.dp else 22.dp,vertical=24.dp)) {
                item {
                    if (result.front!=null) FrontPreview(result.name,result.front,compact)
                    else PaperHeading(result.name)
                }
                for (section in result.sections) {
                    item {
                        Text(section.name,color=ink,style=MaterialTheme.typography.displayLarge,
                            fontSize=23.sp,lineHeight=27.sp,fontWeight=FontWeight.Bold,
                            modifier=Modifier.padding(top=20.dp,bottom=5.dp))
                        HorizontalDivider(color=rule)
                    }
                    val photo=section.portrait
                    val beside=if (photo==null) emptyList() else section.values.take(if (compact) 3 else 6)
                        .takeWhile { it.first.length<=34 && it.second.length<=60 }
                    if (photo!=null) item {
                        Row(Modifier.fillMaxWidth().padding(top=8.dp),horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                            val right=photo.layout==PortraitLayout.Red
                            @Composable fun portraitImage() {
                                Image(photo.bitmap,"Портрет персонажа",
                                    Modifier.width(if (compact) 102.dp else if (right) 165.dp else 190.dp)
                                        .aspectRatio(.8f).border(1.dp,faint))
                            }
                            if (!right) portraitImage()
                            Column(Modifier.weight(1f)) {
                                for ((key,value) in beside) PaperLine(key,value)
                            }
                            if (right) portraitImage()
                        }
                    }
                    val chunks=section.values.drop(beside.size).chunked(if (compact || !section.compact) 1 else 2)
                    items(chunks) { group ->
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                            for ((label,value) in group) Column(Modifier.weight(1f)) {
                                PaperLine(label,value)
                            }
                            if (!compact && section.compact && group.size==1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PaperHeading(name:String) {
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        Icon(painterResource(Res.drawable.lucide_sparkles),null,Modifier.size(10.dp),tint=rule)
        Text("ЛИСТ ПЕРСОНАЖА",color=rule,fontSize=10.sp,fontWeight=FontWeight.Bold)
    }
    Text(name,color=ink,style=MaterialTheme.typography.displayLarge,fontWeight=FontWeight.Bold,
        fontSize=34.sp,lineHeight=37.sp)
}

@Composable
private fun PaperLine(label:String,value:String) {
    if (value.length>60 || label.length>38) {
        Text(label,color=ink,fontWeight=FontWeight.Bold,fontSize=13.sp,modifier=Modifier.padding(top=7.dp))
        Text(value,color=ink,fontSize=13.sp,lineHeight=18.sp,modifier=Modifier.padding(bottom=7.dp))
    } else Row(Modifier.fillMaxWidth().padding(vertical=4.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        Text(label,color=ink,fontSize=12.sp,lineHeight=15.sp,modifier=Modifier.weight(1f))
        Text(value,color=ink,fontSize=12.sp,lineHeight=15.sp,fontWeight=FontWeight.Bold,
            modifier=if (value.length>12) Modifier.weight(1f) else Modifier,textAlign=TextAlign.End)
    }
    HorizontalDivider(color=faint,thickness=.5.dp)
}

@Composable
private fun PaperMark(rank: Int) {
    val label = when { rank > 1 -> "Компетентность"; rank > 0 -> "Владение"; else -> "Нет владения" }
    Box(Modifier.size(9.dp).semantics { contentDescription = label }.border(1.dp,rule,CircleShape)
        .padding(if (rank>1) 2.dp else 0.dp).background(if (rank>0) ink else paper,CircleShape))
}

@Composable
private fun PaperRoll(title:String,value:String,rank:Int) {
    Row(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        PaperMark(rank)
        Text(value,color=ink,fontWeight=FontWeight.Bold,fontSize=11.sp,lineHeight=14.sp)
        Text(title,Modifier.weight(1f),color=ink,fontSize=11.sp,lineHeight=14.sp)
    }
    HorizontalDivider(color=faint,thickness=.5.dp)
}

@Composable
private fun SaveRow(title:String,marks:Int) {
    Row(Modifier.fillMaxWidth().padding(vertical=3.dp).semantics(mergeDescendants=true) {
        contentDescription = "$title · $marks из 3"
    },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        Text(title,Modifier.weight(1f),color=ink,fontSize=12.sp,lineHeight=15.sp)
        for (i in 1..3) Box(Modifier.size(10.dp).border(1.dp,rule,CircleShape)
            .background(if (i<=marks) ink else paper,CircleShape))
    }
}

@Composable
private fun PaperBlock(label:String,modifier:Modifier=Modifier,content:@Composable ColumnScope.()->Unit) {
    Column(modifier.border(1.dp,rule).padding(3.dp).border(1.dp,faint).padding(7.dp)) {
        Text(label.uppercase(),Modifier.fillMaxWidth().padding(bottom=4.dp),textAlign=TextAlign.Center,
            lineHeight=13.sp,fontSize=10.sp,fontWeight=FontWeight.Bold,color=ink)
        content()
    }
}

@Composable
private fun Metric(label:String,value:String,modifier:Modifier) {
    Column(modifier.heightIn(min=85.dp).border(1.dp,rule,RoundedCornerShape(10.dp))
        .padding(3.dp).border(1.dp,faint,RoundedCornerShape(8.dp)).padding(4.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
        Text(value,color=ink,fontWeight=FontWeight.Bold,fontSize=19.sp)
        Text(label.uppercase(),color=ink,fontSize=9.sp,lineHeight=11.sp,
            fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
    }
}

@Composable
private fun FrontPreview(name:String,front:DndFront,compact:Boolean) {
    val fields: @Composable ()->Unit = {
        for (pair in front.identity.chunked(2)) Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            for ((label,value) in pair) Column(Modifier.weight(1f).padding(vertical=4.dp)) {
                Text(value.ifBlank { "—" },color=ink,fontSize=13.sp,fontWeight=FontWeight.Bold,lineHeight=16.sp)
                Text(label.uppercase(),color=rule,fontSize=9.sp,lineHeight=12.sp)
                HorizontalDivider(color=faint)
            }
        }
    }
    if (compact) {
        PaperHeading(name)
        fields()
    } else Row(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(32.dp)) {
        Column(Modifier.weight(.37f)) { PaperHeading(name) }
        Column(Modifier.weight(.63f)) { fields() }
    }
    HorizontalDivider(Modifier.padding(vertical=12.dp),color=rule)
    val stats: @Composable ()->Unit = {
        for (group in front.stats.chunked(if(compact)3 else 1)) Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            for (row in group) Column(Modifier.weight(1f).heightIn(min=94.dp)
                .border(1.dp,rule,RoundedCornerShape(10.dp)).padding(3.dp).border(1.dp,faint,RoundedCornerShape(7.dp)),
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                Text(row.title.take(3).uppercase(),fontWeight=FontWeight.Bold,fontSize=10.sp,color=ink)
                Text(row.modifier,fontWeight=FontWeight.Bold,fontSize=21.sp,color=ink)
                Text(row.score.toString(),color=ink,fontSize=12.sp)
            }
        }
        PaperBlock("Спасброски") {
            for (row in front.stats) PaperRoll(if(compact) row.title else row.title.take(3).uppercase(),row.save,if (row.trained) 1 else 0)
        }
    }
    val health: @Composable ()->Unit = {
        for (group in front.metrics.chunked(if(compact)2 else 4)) Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            for ((label,value) in group) Metric(label,value,Modifier.weight(1f))
        }
        PaperBlock("Максимум хитов · ${front.maximum}") {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                for ((label,value) in listOf("Текущие" to front.hp,"Временные" to front.temp)) {
                    Column(horizontalAlignment=Alignment.CenterHorizontally) {
                        Text(value.toString(),color=ink,fontSize=21.sp,fontWeight=FontWeight.Bold)
                        Text(label,color=ink,fontSize=11.sp)
                    }
                }
            }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            PaperBlock("Кости хитов",Modifier.weight(.4f).heightIn(min=81.dp)) {
                Text(front.dice.ifBlank { "—" },color=ink,fontSize=12.sp)
            }
            PaperBlock("Спасброски от смерти",Modifier.weight(.6f)) {
                SaveRow("Успехи",front.successes)
                SaveRow("Провалы",front.failures)
            }
        }
        PaperBlock("Атаки") {
            for ((title,details) in front.attacks) PaperLine(title,details)
            repeat((5-front.attacks.size).coerceAtLeast(0)) { PaperLine(" "," ") }
        }
    }
    val skills: @Composable ()->Unit = {
        PaperBlock("Пассивное восприятие · ${front.passive}") {}
        PaperBlock("Навыки") {
            for (skill in front.skills) PaperRoll(skill.name,skill.bonus,skill.rank)
        }
    }
    val spacing=Arrangement.spacedBy(9.dp)
    if (compact) Column(verticalArrangement=spacing) { stats();health();skills() }
    else Row(Modifier.fillMaxWidth(),horizontalArrangement=spacing) {
        Column(Modifier.weight(.162f),verticalArrangement=spacing) { stats() }
        Column(Modifier.weight(.555f),verticalArrangement=spacing) { health() }
        Column(Modifier.weight(.283f),verticalArrangement=spacing) { skills() }
    }
}
