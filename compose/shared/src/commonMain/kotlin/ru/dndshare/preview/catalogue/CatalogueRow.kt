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

internal data class RowCaption(val badge:String="",val hint:String="",val tail:String="",val danger:Boolean=false)

internal fun CardData.caption():RowCaption {
    fun join(vararg values:String)=values.filter(String::isNotBlank).joinToString(" · ")
    val identity=data["identity"].objectValue()
    val combat=data["combat"].objectValue()
    val book=item.contentSources.firstOrNull()?.code.orEmpty()
    val extra=data["facts"].objectValue()
    return when {
        red->RowCaption("",join(redDisplay(extra.text("cyberCategory")),redDisplay(extra.text("quality")),book),
            extra.text("price").unit("€$"))
        kind==6L->RowCaption(combat.text("cr"),join(names("creature_type",19,identity),names("size",18,identity),
            identity.text("alignment")),combat.text("hp"),true)
        spell!=null->RowCaption(data.text("lvl"),join(word(7,data["schoolId"].referenceId()),
            spell.traits.joinToString(" · "),book))
        kind == 7L -> item.featSummary().let { RowCaption("", it.requirements, it.markers) }
        kind == 1L -> RowCaption("", join(weaponDamage().firstOrNull()?.type.orEmpty(),
            weaponLabels("tags", 14).joinToString(" · "), book), price())
        kind in equipmentTypes -> RowCaption("",join(option("category"),option("type"),
            data.text("weight").unit("фн."),book),price())
        kind in setOf(8L,9L,16L,17L,11L)->RowCaption("",data.text("short_description").ifBlank {
            join(data.text("feature"),data.text("size"),data.text("speed").unit("фт."),book)
        })
        kind==15L -> RowCaption("",join(item.statusSummary(), book))
        else->RowCaption("",join(data.text("level").unit("ур."),book))
    }
}

@Composable
internal fun CatalogueRow(item:CatalogueItem,type:ItemType?,selected:Boolean,
                          words:Map<String,List<Suggest>> = emptyMap(),enabled:Boolean=true,compact:Boolean=false,open:()->Unit) {
    val card = remember(item,type,words) { CardData(item,type ?: ItemType(item.typeId,""),words) }
    val info = remember(card) { card.caption() }
    val damage = remember(card) { if (card.kind == 1L && !card.red) card.weaponDamage().firstOrNull() else null }
    val edition = LocalEdition.current?.sourceVersionId
    val notice = when (item.compatibility.firstOrNull { it.sourceVersionId == edition }?.status) {
        "legacy" -> "Прежняя версия"
        "requires_adaptation" -> "Нужна адаптация"
        else -> null
    }
    val stacked=compact && info.danger
    val photo=item.iconImageUrl?.takeIf(String::isNotBlank) ?: type?.iconImageUrl ?: item.coverImageUrl
    ShareTile(Modifier.fillMaxWidth(),onClick=open,enabled=enabled,selected=selected,padding=PaddingValues(horizontal=10.dp,vertical=8.dp),
        color=if(selected) Share.colors.selection else Share.colors.surface) {
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(9.dp)) {
            if (!photo.isNullOrBlank()) Artwork(photo, item.name, Modifier.size(if (stacked) 32.dp else 46.dp), handbook = true, fit = photo != item.coverImageUrl)
            else if (damage == null) Icon(painterResource(if (item.typeId == 5L) Res.drawable.lucide_wand_sparkles else Res.drawable.lucide_book_open),
                null, Modifier.size(if (stacked) 24.dp else 32.dp), tint = Share.colors.muted)
            if (damage != null) WeaponMetric(damage)
            if(!stacked && info.badge.isNotEmpty()) Text(info.badge,color=if(info.danger)Share.colors.danger else Share.colors.highlight,
                fontSize=17.sp,fontWeight=FontWeight.Bold,maxLines=1)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                val alias = item.nameEn?.takeUnless { it.isBlank() || it == item.name }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ShareTitle(item.name,style=MaterialTheme.typography.displayLarge.copy(fontSize=18.sp,lineHeight=20.sp,
                        letterSpacing=0.sp))
                    if (damage != null && alias != null) Text(alias, Modifier.align(Alignment.CenterVertically),
                        color=Share.colors.muted,fontSize=12.sp,lineHeight=15.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                if (notice != null) Text(notice, color = Share.colors.warning, fontSize = 12.sp)
                val details=listOfNotNull(alias?.takeIf { damage == null },info.hint).filter(String::isNotBlank).joinToString(" · ")
                if(details.isNotBlank()) Text(details,color=Share.colors.secondary,fontSize=12.sp,lineHeight=15.sp,
                    maxLines=2,overflow=TextOverflow.Ellipsis)
                if (stacked && (info.badge.isNotEmpty() || info.tail.isNotBlank())) {
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        if (info.badge.isNotEmpty()) Text("УО "+info.badge,color=Share.colors.danger,
                            fontSize=13.sp,lineHeight=16.sp,fontWeight=FontWeight.Bold)
                        if (info.tail.isNotBlank()) Row(verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                            Icon(painterResource(Res.drawable.lucide_heart),"Хиты",Modifier.size(13.dp),tint=Share.colors.danger)
                            Text(info.tail,fontWeight=FontWeight.SemiBold,fontSize=13.sp,lineHeight=16.sp)
                        }
                    }
                }
            }
            if(!stacked && info.tail.isNotBlank()) {
                if (info.danger) Icon(painterResource(Res.drawable.lucide_heart),"Хиты",Modifier.size(13.dp),tint=Share.colors.danger)
                Text(info.tail,Modifier.widthIn(max=73.dp),fontWeight=FontWeight.SemiBold,fontSize=13.sp,lineHeight=16.sp,
                    maxLines=2,overflow=TextOverflow.Ellipsis,color=if (info.danger) Share.colors.text else Share.colors.warning)
            }
            Icon(painterResource(Res.drawable.lucide_chevron_right),null,Modifier.size(15.dp),tint=Share.colors.muted)
        }
    }
}

@Composable
private fun WeaponMetric(damage: WeaponDamage) {
    Column(Modifier.widthIn(min = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            if (damage.sides == null || damage.count > 1)
                Text(damage.count.toString(), fontWeight = FontWeight.Bold, fontSize = 15.sp)
            if (damage.sides != null) SystemDie(damage.sides, 34.dp, animated = false)
        }
        SmallLabel("Урон")
    }
}
