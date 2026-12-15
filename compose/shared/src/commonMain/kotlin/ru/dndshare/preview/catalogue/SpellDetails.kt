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

internal fun CardData.spellSummary(info:SpellPresentation):CardSummary {
    val school=data["schoolId"].referenceId()
    val schoolName=word(fields["schoolId"]?.dictionaryId() ?: 7,school).ifBlank { data.text("school") }
    val descriptor=(listOf(schoolName)+info.traits).filter(String::isNotBlank).joinToString("\n")
    return CardSummary(
        left=mutableFacts { fact("Заклинание",info.level.ifBlank { schoolName },Mark.Magic,descriptor) },
        covered=setOf("time","range","duration","concentration","ritual","components","classes","schoolId","lvl","level"),
    )
}

@Composable
internal fun SpellParameters(info:SpellPresentation,wide:Boolean) {
    if(info.components.isNotBlank()) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
        Column(Modifier.background(Color(0xc7201f27),MaterialTheme.shapes.medium).padding(10.dp),horizontalAlignment=Alignment.End) {
            SmallLabel("Компоненты")
            Text(info.components,color=Color.White,fontWeight=FontWeight.Bold)
        }
    }
    val facts=info.parameters.filterNot { it.first=="Компоненты" }
    val lines=if(!wide && facts.size==3) listOf(facts.take(1),facts.drop(1)) else listOf(facts)
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        for (group in lines) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            for ((title,value) in group) Row(Modifier.weight(1f)
                .background(Share.colors.surface.copy(alpha=.94f),MaterialTheme.shapes.medium).padding(10.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                val time=title=="Время"
                val tint=if(time) Share.colors.highlight else Share.colors.text
                Column(Modifier.weight(1f)) {
                    SmallLabel(title,if(time) tint else Share.colors.secondary)
                    Text(if(time) value.uppercase() else value,fontWeight=FontWeight.Bold,
                        fontSize=14.sp,lineHeight=18.sp,color=tint)
                }
                val icon=when(title) {
                    "Дистанция" -> Res.drawable.lucide_scan
                    "Время" -> Res.drawable.lucide_sparkles
                    else -> Res.drawable.lucide_clock_3
                }
                Icon(painterResource(icon),null,Modifier.size(18.dp),tint=if(time)tint else Share.colors.muted)
            }
        }
    }
}

@Composable
internal fun CardReader.SpellText(info:SpellPresentation) {
    if(info.traits.isNotEmpty()) FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        for (trait in info.traits) DetailBadge(trait,if(trait=="Концентрация") Share.colors.success else Share.colors.highlight)
    }
    if(info.classes.isNotEmpty()) FlowRow(verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Box(Modifier.heightIn(min=44.dp),contentAlignment=Alignment.CenterStart) { SmallLabel("Доступно классам") }
        for (id in info.classes) {
            val linked=names[id]?.takeUnless { it.hidden }
            if(linked!=null) ShareTextButton({open(linked)}) { Text(linked.name) }
            else if (!loading) ShareHint("Класс №$id")
        }
    }
    if(info.condition.isNotBlank()) ShareValueRow("Условие",info.condition)
    if(info.material.isNotBlank()) ShareValueRow("Материальный компонент",info.material)
    if(info.description.isNotBlank()) {
        DetailHeading("Описание заклинания",Mark.Book)
        Prose(info.description)
    }
}
