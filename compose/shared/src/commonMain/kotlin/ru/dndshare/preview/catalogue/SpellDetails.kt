package ru.dndshare.preview.catalogue

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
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

private val mainFields=setOf("description","desc","time","range","duration","concentration",
    "ritual","components","classes","schoolId","lvl","level")

@Composable
internal fun SpellDetails(repo:Catalogue,item:CatalogueItem,category:ItemType,local:Library?,edit:(()->Unit)?) {
    val data=item.data
    val info=remember(data) { spellPresentation(data) }
    val schema=category.fields as? JsonArray
    val school=data["schoolId"].referenceId()
    val field=schema?.filterIsInstance<JsonObject>()?.firstOrNull { it.text("key")=="schoolId" }
    val type=listOf("suggest_id","suggest_type_id","suggestTypeId").firstNotNullOfOrNull { field?.get(it).referenceId() }
    val schools=rememberRequest(repo,type,school,local) {
        if (type==null || school==null) null else
            (local?.metadata?.suggests?.get(type.toString()) ?: repo.dictionary(type)).firstOrNull { it.id==school }?.value
    }
    val classes=rememberRequest(repo,info.classes,local) {
        val known=local?.entries.orEmpty().filterKeys { it in info.classes }
        val missing=info.classes.toSet()-known.keys
        known+repo.itemsByIds(missing)
    }
    val nav=LocalNav.current
    val colors=Share.colors
    val image=item.coverImageUrl
    val phone=LocalWindow.current==ShareWindow.Phone
    Box(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
        .background(Brush.linearGradient(listOf(colors.selection,colors.header,colors.surface)))) {
        if (image!=null) {
            Artwork(image,item.name,Modifier.matchParentSize())
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(colors.header.copy(alpha=.74f),
                colors.header.copy(alpha=.36f),colors.header.copy(alpha=.94f)))))
        }
        Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Column(Modifier.weight(1f,fill=false).background(colors.header.copy(alpha=.78f),MaterialTheme.shapes.medium)
                    .padding(horizontal=10.dp,vertical=7.dp)) {
                    if (image==null && item.iconImageUrl!=null) Artwork(requireNotNull(item.iconImageUrl),item.name,Modifier.size(40.dp))
                    Display(item.name,if(phone)21f else 23f)
                    item.nameEn?.takeIf(String::isNotBlank)?.let { ShareHint(it) }
                }
                if (item.userId!=null && item.userId==LocalSpace.current.user?.id)
                    Text("Ваше",color=colors.highlight,fontSize=10.sp)
                if (item.contentSources.isNotEmpty()) Text(item.contentSources.joinToString(" · ") { it.code.ifBlank { it.name } },
                    Modifier.widthIn(max=if(phone)56.dp else 90.dp)
                        .border(1.dp,colors.border,MaterialTheme.shapes.small).padding(horizontal=6.dp,vertical=4.dp),
                    fontSize=11.sp,maxLines=2,color=colors.secondary)
                if (edit!=null) ShareIconButton(edit) {
                    Icon(painterResource(Res.drawable.lucide_pencil),"Изменить заклинание",Modifier.size(18.dp))
                }
            }
            Row(Modifier.fillMaxWidth().heightIn(min=if(image==null && !phone) 84.dp else 110.dp),
                horizontalArrangement=Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f,fill=false).background(colors.header.copy(alpha=.77f),MaterialTheme.shapes.small)
                    .padding(horizontal=10.dp,vertical=7.dp)) {
                    if (info.level.isNotBlank()) Text(info.level,fontWeight=FontWeight.Bold,fontSize=13.sp,lineHeight=16.sp)
                    schools.value?.let { ShareHint(it) }
                    for (trait in info.traits) ShareHint(trait)
                }
                if (info.components.isNotBlank()) Column(Modifier.align(Alignment.Bottom),horizontalAlignment=Alignment.End) {
                    Kicker("Компоненты")
                    Text(info.components,fontSize=14.sp,fontWeight=FontWeight.Bold)
                }
            }
            val facts=info.parameters.filterNot { it.first=="Компоненты" }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val pair=maxWidth<550.dp
                val lines=if (pair && facts.size==3) listOf(facts.take(1),facts.drop(1)) else listOf(facts)
                Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    for (group in lines) Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        for ((title,value) in group) Row(Modifier.weight(1f)
                            .background(colors.surface.copy(alpha=.94f),MaterialTheme.shapes.medium).padding(10.dp),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                            val time=title=="Время"
                            val tint=if (time) colors.highlight else colors.text
                            Column(Modifier.weight(1f)) {
                                Text(title.uppercase(),fontSize=9.sp,lineHeight=12.sp,fontWeight=FontWeight.Bold,
                                    letterSpacing=.6.sp,color=colors.secondary)
                                Text(if(time) value.uppercase() else value,fontWeight=FontWeight.Bold,
                                    fontSize=14.sp,lineHeight=18.sp,color=tint)
                            }
                            val icon=when(title) {
                                "Дистанция" -> Res.drawable.lucide_scan
                                "Время" -> Res.drawable.lucide_sparkles
                                else -> Res.drawable.lucide_clock_3
                            }
                            Icon(painterResource(icon),null,Modifier.size(18.dp),tint=if(time)tint else colors.muted)
                        }
                    }
                }
            }
        }
    }
    if (classes.failure!=null || schools.failure!=null) ShareTextButton({ classes.retry();schools.retry() }) {
        Text("Обновить классы и школу")
    }
    if (info.traits.isNotEmpty()) FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        for (trait in info.traits) {
            val tint=if (trait=="Концентрация") colors.success else colors.highlight
            Text(trait.uppercase(),Modifier.background(tint.copy(alpha=.12f),MaterialTheme.shapes.small)
                .padding(horizontal=8.dp,vertical=4.dp),fontSize=10.sp,lineHeight=13.sp,letterSpacing=.65.sp,
                color=tint,fontWeight=FontWeight.Bold)
        }
    }
    if (info.classes.isNotEmpty()) {
        FlowRow {
            Box(Modifier.heightIn(min=48.dp),contentAlignment=Alignment.CenterStart) { Kicker("Доступно классам") }
            for (id in info.classes) {
                val linked=classes.value?.get(id)
                if (linked!=null && !linked.hidden) ShareTextButton({ nav.go("/handbook/item/"+id) }) { Text(linked.name) }
            }
        }
    }
    if (info.condition.isNotBlank()) ShareValueRow("Особенность времени применения",info.condition)
    if (info.material.isNotBlank()) ShareValueRow("Материальный компонент",info.material)
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
        Icon(painterResource(Res.drawable.lucide_scroll_text),null,Modifier.size(20.dp),tint=colors.highlight)
        Text("ОПИСАНИЕ ЗАКЛИНАНИЯ",fontWeight=FontWeight.ExtraBold,fontSize=13.sp,letterSpacing=.9.sp)
        HorizontalDivider(Modifier.weight(1f),color=colors.border)
    }
    if (info.description.isNotBlank()) {
        val style=MaterialTheme.typography.displayLarge.copy(fontSize=19.sp,lineHeight=25.sp,letterSpacing=0.sp,
            textAlign=androidx.compose.ui.text.style.TextAlign.Justify)
        CompositionLocalProvider(LocalReadingStyle provides style) { RichDescription(info.description) }
    } else ShareHint("Описание отсутствует")
    if (schema!=null && schema.isNotEmpty()) {
        val rest=JsonArray(schema.filterNot { it.objectValue().text("key") in mainFields })
        if (rest.isNotEmpty()) EntryDetails(repo,local,item,rest)
    } else for (key in listOf("higher_levels","special","notes")) {
        val extra=data.text(key)
        if (extra.isNotBlank()) RichDescription(extra)
    }
}
