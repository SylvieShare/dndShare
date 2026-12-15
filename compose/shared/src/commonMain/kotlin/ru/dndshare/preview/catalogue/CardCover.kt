package ru.dndshare.preview.catalogue

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal fun Mark.icon()=when(this) {
    Mark.Info->Res.drawable.lucide_layers
    Mark.Health->Res.drawable.lucide_heart
    Mark.Armor->Res.drawable.lucide_shield
    Mark.Move->Res.drawable.lucide_footprints
    Mark.Level->Res.drawable.lucide_gauge
    Mark.Magic->Res.drawable.lucide_wand_sparkles
    Mark.Time->Res.drawable.lucide_clock_3
    Mark.Range->Res.drawable.lucide_scan
    Mark.Cost->Res.drawable.lucide_coins
    Mark.Weight->Res.drawable.lucide_weight
    Mark.Book->Res.drawable.lucide_book_open
    Mark.Choice->Res.drawable.lucide_list_filter
    Mark.Link->Res.drawable.lucide_link
    Mark.Power->Res.drawable.lucide_dumbbell
    Mark.Effect->Res.drawable.lucide_zap
    Mark.Star->Res.drawable.lucide_sparkles
    Mark.Vision->Res.drawable.lucide_eye
    Mark.Action->Res.drawable.lucide_activity
}

@Composable
internal fun SmallLabel(value:String,color:Color=Share.colors.secondary) {
    Text(value.uppercase(),fontSize=10.sp,lineHeight=13.sp,fontWeight=FontWeight.Bold,
        letterSpacing=.48.sp,color=color)
}

@Composable
internal fun DetailBadge(value:String,tint:Color=Share.colors.highlight,dark:Boolean=false) {
    if (value.isBlank()) return
    Box(Modifier.background(if(dark) Color(0xe3222129) else tint.copy(alpha=.13f),MaterialTheme.shapes.small)
        .padding(horizontal=8.dp,vertical=4.dp)) { SmallLabel(value,tint) }
}

@Composable
private fun FactTile(fact:Fact,modifier:Modifier=Modifier,wide:Boolean=false,rail:Boolean=false) {
    val ink=when(fact.mark) {
        Mark.Level->Share.colors.danger
        Mark.Cost->Share.colors.warning
        Mark.Magic,Mark.Time,Mark.Link->Share.colors.highlight
        else -> Color(0xffdddbe6)
    }
    val shape=MaterialTheme.shapes.medium
    val style=if (rail) modifier else modifier.background(Color(0xd5212029),shape)
        .background(ink.copy(alpha=if(fact.mark==Mark.Level) .18f else .045f),shape)
    Row(style.padding(horizontal=if(rail) 6.dp else 8.dp,vertical=if(rail) 7.dp else 9.dp),
        horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            if(rail || wide) SmallLabel(fact.label,if(rail) Color(0xffb7b4c3) else ink)
            else Text(fact.label.uppercase(),fontSize=9.sp,lineHeight=11.sp,fontWeight=FontWeight.Bold,
                letterSpacing=.2.sp,color=ink)
            val font=when {
                fact.strong && fact.value.length<=6 -> if(wide) 25 else 21
                !wide && !rail && fact.value.length>=12 -> 13
                fact.value.length>17 -> 13
                else -> if (rail) 14 else 15
            }
            Text(fact.value,fontWeight=FontWeight.ExtraBold,color=Color.White,fontSize=font.sp,
                lineHeight=(font+3).sp,letterSpacing=0.sp)
            if(fact.note.isNotBlank()) Text(fact.note,color=Color(0xffd0cdd8),fontSize=12.sp,lineHeight=15.sp)
        }
        if(wide || rail || (fact.value.length<12 && fact.label.length<=15 && fact.note.length<13)) Icon(painterResource(fact.mark.icon()),null,
            Modifier.size(if(wide) 21.dp else 17.dp),tint=ink.copy(alpha=.7f))
    }
}

@Composable
private fun CardData.Title(wide:Boolean) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
        Column(Modifier.weight(1f,fill=false).background(Color(0xc414121c),MaterialTheme.shapes.medium)
            .padding(horizontal=11.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            Display(item.name,if(wide) 28f else 22f,1.08f)
            item.nameEn?.takeIf { it.isNotBlank() && !it.contains('_') }?.let {
                Text(it,color=Color(0xffd8d6df),fontSize=13.sp,lineHeight=16.sp)
            }
        }
        Spacer(Modifier.width(8.dp))
        val books=item.contentSources.map { it.code.ifBlank { it.name } }.distinct().filter(String::isNotBlank)
        if(books.isNotEmpty()){
            val page=data.text("source_page").takeIf(String::isNotBlank)?.let { " · стр. $it" }.orEmpty()
            Text(books.joinToString(", ")+page,Modifier.widthIn(max=if (wide) 155.dp else 92.dp)
                .background(Color(0xcf201f27),MaterialTheme.shapes.small).padding(horizontal=8.dp,vertical=6.dp),
                fontSize=11.sp,lineHeight=14.sp,color=Color(0xffe2e0eb),fontWeight=FontWeight.SemiBold)
        }
    }
}

@Composable
internal fun AttributeStrip(scores:List<Pair<String,Int>>,wide:Boolean) {
    Column(Modifier.fillMaxWidth().background(Color(0xdd232129),MaterialTheme.shapes.medium).padding(vertical=10.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp)) {
        for(line in scores.chunked(if(wide) 6 else 3)) Row(Modifier.fillMaxWidth()) {
            for ((code,score) in line) Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) {
                val bonus=abilityModifier(score)
                SmallLabel(code,Color(0xffd4d0d6))
                Text(signed(bonus),fontSize=21.sp,lineHeight=24.sp,fontWeight=FontWeight.ExtraBold,
                    color=if (bonus<0) Color(0xffff9595) else Color.White)
                Text(score.toString(),fontSize=12.sp,lineHeight=15.sp,color=Color(0xffddd8df))
            }
        }
    }
}

@Composable
private fun LowerFacts(facts:List<Fact>,wide:Boolean) {
    if(facts.isEmpty()) return
    val grouped=wide || facts.size==2 && facts.all { it.mark in setOf(Mark.Weight,Mark.Cost) }
    if (grouped) {
        for (row in facts.chunked(3)) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            for (fact in row) FactTile(fact,Modifier.weight(1f),wide)
        }
    } else Column(Modifier.fillMaxWidth().background(Color(0xdf232129),MaterialTheme.shapes.medium)
        .padding(horizontal=8.dp,vertical=4.dp)) {
        for ((i,fact) in facts.withIndex()) {
            if(i!=0) HorizontalDivider(color=Color.White.copy(alpha=.12f))
            FactTile(fact,Modifier.fillMaxWidth(),rail=true)
        }
    }
}

@Composable
internal fun CardData.Cover(summary:CardSummary) {
    val image=item.coverImageUrl?.takeIf(String::isNotBlank) ?: type.coverImageUrl?.takeIf(String::isNotBlank)
    val symbol=item.iconImageUrl ?: type.iconImageUrl
    BoxWithConstraints(Modifier.fillMaxWidth().background(Share.colors.header)) {
        val wide=maxWidth>=508.dp
        val compact=summary.compact
        val min=when {
            image==null && symbol==null -> 0.dp
            compact -> (maxWidth*.39f).coerceIn(146.dp,270.dp)
            red -> (maxWidth*.64f).coerceIn(242.dp,375.dp)
            else -> (maxWidth*.93f).coerceIn(406.dp,540.dp)
        }
        Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(Share.colors.selection,Share.colors.header)))) {
            if (image!=null) HandbookArtwork(image,"",Modifier.matchParentSize())
            else if (symbol!=null) Artwork(symbol,item.name,Modifier.align(Alignment.Center).size(145.dp),handbook=true,fit=true)
        }
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            listOf(Color.Black.copy(alpha=.22f),Color.Transparent,Color.Black.copy(alpha=.35f)))))
        Column(Modifier.fillMaxWidth().heightIn(min=min).padding(if(wide) 20.dp else 14.dp),
            verticalArrangement=if(compact) Arrangement.Bottom else Arrangement.SpaceBetween) {
            Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Title(wide)
                if (!compact) {
                    if(summary.tags.isNotEmpty()) FlowRow(horizontalArrangement=Arrangement.spacedBy(5.dp),
                        verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        for(tag in summary.tags) DetailBadge(tag,Color(0xffe5e2ef),true)
                    }
                    val split=summary.left.isNotEmpty() || summary.right.isNotEmpty()
                    if(split) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                        for(facts in listOf(summary.left,summary.right)) Column(Modifier.width(
                            (this@BoxWithConstraints.maxWidth*if(wide) .285f else .344f).coerceAtMost(220.dp)),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                            for(fact in facts) FactTile(fact,Modifier.fillMaxWidth(),wide)
                        }
                    }
                }
            }
            if (!compact) Column(Modifier.padding(top=10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                if (summary.attributes.isNotEmpty()) AttributeStrip(summary.attributes,wide)
                if (spell!=null) SpellParameters(spell,wide)
                LowerFacts(summary.bottom,wide)
            }
        }
    }
}
