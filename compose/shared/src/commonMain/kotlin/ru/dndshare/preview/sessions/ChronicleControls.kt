package ru.dndshare.preview.sessions

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun ChronicleControls(index:ChronicleIndex,filter:ChronicleFilter,count:Int,latest:(()->Unit)?,change:(ChronicleFilter)->Unit) {
    var open by remember { mutableStateOf(false) }
    val actor=index.actors.firstOrNull { it.first==filter.actor }?.second ?: "Вне ленты"
    fun toggle(category:EventCategory) {
        change(filter.copy(categories=if (category in filter.categories) filter.categories-category else filter.categories+category))
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            ShareHeading("Хроника")
            ShareHint(if (filter.size==0) "Событий · $count" else "$count из "+index.rows.size)
        }
        if (latest!=null) ShareTextButton(latest) { Text("К новым") }
        Box {
            ShareTextButton({open=true}) {
                Text(if (filter.size==0) "Фильтры" else "Фильтры · "+filter.size)
            }
            if (open) ActionMenu({open=false},title={ShareHeading("Фильтры хроники")},
                dismissButton={ShareTextButton({change(ChronicleFilter())},enabled=filter.size>0) { Text("Сбросить") }},
                confirmButton={ShareButton({open=false}) { Text("Показать · $count") }}) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(8.dp),
                    verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Kicker("Автор события")
                    ScrollTabs(EventAuthor.entries.map { it.title },filter.author.ordinal) {
                        change(filter.copy(author=EventAuthor.entries[it]))
                    }
                    ChooseRow("Кто действует",listOf("" to "Все участники")+index.actors,listOf(filter.actor)) {
                        change(filter.copy(actor=it))
                    }
                    Kicker("Тип события")
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        for (category in EventCategory.entries) ShareChip(category in filter.categories,{toggle(category)}) {
                            Text(category.title)
                        }
                    }
                }
            }
        }
    }
    if (filter.size>0) Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        if (filter.author!=EventAuthor.All) ShareChip(true,{change(filter.copy(author=EventAuthor.All))}) {
            Text(filter.author.title+" ×")
        }
        if (filter.actor.isNotEmpty()) ShareChip(true,{change(filter.copy(actor=""))}) { Text("$actor ×") }
        for (category in filter.categories) ShareChip(true,{toggle(category)}) { Text(category.title+" ×") }
        ShareTextButton({change(ChronicleFilter())}) { Text("Сбросить") }
    }
}

@Composable
internal fun ChronicleActor(row:ChronicleEntry) {
    val event=row.event
    val name=row.label.ifBlank { if(row.master) "Мастер" else row.author.ifBlank { "Системные события" } }
    Row(Modifier.fillMaxWidth().padding(top=5.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Box {
            if (row.actor=="system") Icon(painterResource(if (row.master) Res.drawable.lucide_crown else Res.drawable.lucide_scroll_text),
                null,Modifier.size(34.dp),tint=Share.colors.highlight)
            else Artwork(event.text("actorImageUrl"),name,Modifier.size(36.dp),fit=true,character=row.actor.startsWith("character:"))
            val letter=row.marker.text("letter")
            if (letter.isNotBlank()) Marker(letter,colorFromHex(row.marker.text("color"),Share.colors.highlight),
                Modifier.align(Alignment.TopEnd),16)
        }
        Column(Modifier.weight(1f)) {
            ShareTitle(name,fontWeight=FontWeight.Bold,fontSize=17.sp)
            if (row.author.isNotBlank() && row.author!=name && row.marker.isEmpty())
                ShareHint(if (row.master) "Мастер · "+row.author else row.author)
        }
    }
}

@Composable
internal fun ChronicleSource(entity:ChronicleEntity,version:Long?) {
    val nav=LocalNav.current
    val reader=LocalReferenceLink.current
    val item=entity.itemId
    if (item!=null) {
        ShareTextButton({ val address=itemAddress(item,version); if(reader==null) nav.go(address) else reader(address) }) {
            Text(entity.name.ifBlank { "Запись справочника №$item" }+" ›")
        }
    } else Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        if(entity.key=="initiative") Image(painterResource(Res.drawable.metric_initiative),null,Modifier.size(24.dp))
        ShareTitle(entity.name,fontWeight=FontWeight.Bold)
    }
}
