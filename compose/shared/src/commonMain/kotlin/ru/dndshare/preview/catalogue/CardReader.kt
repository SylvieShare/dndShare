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

internal class CardReader(
    val card:CardData,val names:Map<Long,CatalogueItem>,val loading:Boolean,
    val rows:List<EntryField>,val open:(CatalogueItem)->Unit,val openWord:(Long,Long)->Unit,
)

@Composable
internal fun EntryCard(repo:Catalogue,local:Library?,item:CatalogueItem,type:ItemType,
                       open:(CatalogueItem)->Unit,preview:Boolean=false) {
    val nav=LocalNav.current
    val rows=remember(item,type) { describeEntry(type.fields,item.data) }
    val refs=remember(rows,item) {
        buildSet {
            rows.mapNotNullTo(this) { it.item }
            if(item.typeId==5L) addAll(spellPresentation(item.data).classes)
            for (key in relationFields.keys) item.data[key].parts().mapNotNullTo(this) { it.referenceId() }
            for (key in listOf("armor_base","weapon_base")) {
                val source=item.data[key].objectValue()
                source["base_item_id"].referenceId()?.let(::add)
                source["allowed_base_item_ids"].parts().mapNotNullTo(this) { it.referenceId() }
            }
            remove(item.id)
        }.filter { it>0 }.toSet()
    }
    val dicts=remember(rows,item) {
        buildSet {
            rows.mapNotNullTo(this) { it.suggest?.first }
            when (item.typeId) {
                5L -> if (item.data["schoolId"].referenceId()!=null) add(7L)
                6L -> addAll(listOf(18L,19L,21L))
                1L -> addAll(listOf(4L,12L,14L,17L))
            }
        }
    }
    val related=rememberRequest(repo,item.id,refs,local) {
        val known=local?.entries.orEmpty().filterKeys { it in refs }
        if(local!=null || refs.isEmpty()) known else repo.itemsByIds(refs)
    }
    val dictionaries=rememberRequest(repo,dicts,local) {
        local?.metadata?.suggests ?: repo.suggestions(dicts)
    }
    val card=remember(item,type,dictionaries.value) { CardData(item,type,dictionaries.value.orEmpty()) }
    val link=LocalReferenceLink.current
    val reader=CardReader(card,related.value.orEmpty(),related.loading || dictionaries.loading,rows,
        { if (it.id!=item.id && !it.hidden) {
            if (link!=null) link("/handbook/item/"+it.id) else if (!preview) open(it)
        } },
        { kind,id ->
            val route="/handbook/dictionary/$kind/$id"
            if (link!=null) link(route) else if (!preview) nav.go(route)
        })
    val summary=remember(card) { card.spell?.let { card.spellSummary(it) } ?: card.summary() }
    card.Cover(summary)
    Column(Modifier.fillMaxWidth().padding(horizontal=if(LocalWindow.current==ShareWindow.Phone) 14.dp else 20.dp)
        .padding(bottom=24.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        val versions=item.compatibility.filter { it.status=="native" || it.status=="compatible" }
            .mapNotNull { it.version }.distinct()
        val own=item.userId!=null && item.userId==LocalSpace.current.user?.id
        if(versions.isNotEmpty() || own) FlowRow(Modifier.padding(top=10.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            if(versions.isNotEmpty()) ShareHint("Правила · "+versions.joinToString(" · "))
            if(own) DetailBadge("Ваша запись")
        }
        val version=LocalEdition.current?.sourceVersionId
        item.compatibility.find { it.sourceVersionId==version }?.let { entry ->
            entry.note?.takeIf(String::isNotBlank)?.let { ShareHint(it) }
            if(!preview) entry.replacedByItemId?.takeIf { it>0 && it!=item.id }?.let { id ->
                ShareTextButton({ nav.go("/handbook/item/$id?sourceVersionId=$version") }) { Text("Открыть замену") }
            }
        }
        if (related.failure!=null || dictionaries.failure!=null) {
            ShareTextButton({ related.retry();dictionaries.retry() }) { Text("Обновить связанные данные") }
        }
        if(reader.loading && (refs.isNotEmpty() || dicts.isNotEmpty())) ShareSkeleton(Modifier.fillMaxWidth().height(20.dp))
        val origin=remember(item) { RichRollOrigin(item) }
        CompositionLocalProvider(LocalRichRollOrigin provides origin) { reader.Body(summary,repo,local,preview) }
    }
}

@Composable
internal fun DetailHeading(title:String,mark:Mark=Mark.Book) {
    val tint=if(mark==Mark.Action) Share.colors.danger else Share.colors.highlight
    Row(Modifier.fillMaxWidth().padding(top=8.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Icon(painterResource(mark.icon()),null,Modifier.background(tint.copy(alpha=.14f),MaterialTheme.shapes.small)
            .padding(6.dp).size(16.dp),tint=tint)
        Text(title.uppercase(),Modifier.weight(1f,fill=false),fontWeight=FontWeight.ExtraBold,fontSize=13.sp,lineHeight=18.sp,
            letterSpacing=.8.sp,color=Share.colors.text)
        Box(Modifier.weight(.35f).height(1.dp).background(Brush.horizontalGradient(listOf(tint.copy(alpha=.65f),Color.Transparent))))
    }
}

@Composable
internal fun Prose(text:String) {
    val style=MaterialTheme.typography.displayLarge.copy(fontSize=19.sp,lineHeight=25.sp,letterSpacing=0.sp,color=Share.colors.text)
    CompositionLocalProvider(LocalReadingStyle provides style) { RichDescription(text) }
}

@Composable
internal fun NamedBlock(title:String,mark:Mark=Mark.Book,body:@Composable ColumnScope.()->Unit) {
    val tint=if(mark==Mark.Action) Share.colors.danger else Share.colors.highlight
    ShareTile(Modifier.fillMaxWidth(),padding=PaddingValues(13.dp),gap=8.dp) {
        if (title.isNotBlank()) Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Box(Modifier.width(3.dp).height(17.dp).background(tint,MaterialTheme.shapes.small))
            Text(title,fontWeight=FontWeight.Bold,color=Share.colors.text)
        }
        body()
    }
}

@Composable
internal fun CardReader.FieldRows(entries:List<EntryField>) {
    for(row in entries) {
        if(row.section) {
            Text(row.title,Modifier.padding(top=6.dp),color=Share.colors.highlight,fontWeight=FontWeight.SemiBold)
            continue
        }
        if(row.rich || row.text.length>95) {
            SmallLabel(row.title)
            Prose(row.text)
            continue
        }
        val linked=row.item?.let { names[it] }?.takeUnless { it.hidden }
        val term=row.suggest
        val label=when {
            linked!=null -> linked.name
            term!=null -> card.word(term.first,term.second).ifBlank { row.text }
            card.red -> redDisplay(row.text)
            else -> row.text
        }
        val go:(()->Unit)?=when {
            linked!=null -> ({ open(linked) })
            term!=null -> ({openWord(term.first,term.second)})
            else -> null
        }
        Row(Modifier.fillMaxWidth().then(if(go!=null) Modifier.clickable(onClick=go) else Modifier)
            .padding(start=(row.depth-1).coerceIn(0,3).times(9).dp,top=5.dp,bottom=5.dp),
            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Text(row.title,Modifier.weight(.46f),color=Share.colors.secondary,fontSize=14.sp,lineHeight=19.sp)
            Text(plain(label),Modifier.weight(.54f),color=if(go!=null) Share.colors.highlight else Share.colors.text,
                fontSize=14.sp,lineHeight=19.sp,fontWeight=FontWeight.SemiBold)
        }
    }
}
