package ru.dndshare.preview.maps

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.maps.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun LibraryQuery(
    query:String,search:(String)->Unit,choices:List<String>,tags:List<String>,toggle:(String)->Unit,
    grid:Boolean,switch:(Boolean)->Unit,
) {
    var entered by remember { mutableStateOf("") }
    var focusing by remember { mutableStateOf(false) }
    val focus=LocalFocusManager.current
    val options=remember(choices,entered) { choices.filter { it.contains(entered.trim(),true) } }
    @Composable fun field() {
        ShareField(query,search,Modifier.widthIn(max=300.dp).fillMaxWidth(),singleLine=true,
            placeholder={ Text("Название или тег…",fontSize=14.sp) },
            trailingIcon=if (query.isBlank()) null else ({ ShareIconButton({ search("") }) {
                Icon(painterResource(Res.drawable.lucide_x),"Сбросить поиск",Modifier.size(16.dp))
            } }))
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val inline=maxWidth>=662.dp
        Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            if (!inline) field()
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                if (inline) { field();Spacer(Modifier.width(4.dp)) }
                Box(Modifier.weight(1f)) {
                    ShareField(entered,{ entered=it },Modifier.widthIn(max=if (inline) 240.dp else 184.dp).fillMaxWidth()
                    .onFocusChanged { focusing=it.isFocused },singleLine=true,enabled=choices.isNotEmpty(),
                    placeholder={ Text(if (choices.isEmpty()) "Нет тегов" else "Найти тег…",fontSize=14.sp) },
                    trailingIcon=if (entered.isBlank()) null else ({ ShareIconButton({ entered="" }) {
                        Icon(painterResource(Res.drawable.lucide_x),"Очистить тег",Modifier.size(16.dp))
                    } }))
                }
                for ((type,icon) in listOf(true to Res.drawable.lucide_layout_grid,false to Res.drawable.lucide_list)) {
                    ShareIconButton({ focus.clearFocus();switch(type) },
                        Modifier.background(Share.colors.raised,MaterialTheme.shapes.small)) {
                        Icon(painterResource(icon),if (type) "Плитка" else "Список",Modifier.size(18.dp),
                            tint=if (grid==type) Share.colors.highlight else Share.colors.muted)
                    }
                }
            }
        }
    }
    if (focusing || entered.isNotBlank()) {
        if (options.isEmpty()) ShareHint("Теги не найдены")
        else LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            items(options,key={ it }) { tag ->
                ShareChip(tag in tags,{ toggle(tag);entered="";focus.clearFocus() }) { Text(tag) }
            }
        }
    } else if (tags.isNotEmpty()) {
        LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            items(tags,key={ it }) { tag -> ShareChip(true,{ toggle(tag) }) { Text("$tag ×") } }
        }
    }
}

@Composable
internal fun MapMissing(group:MapGroup,filter:Boolean,reset:()->Unit) {
    val (title,details)=when {
        filter -> "Ничего не найдено" to "Попробуйте изменить поиск и теги."
        group==MapGroup.Mine -> "Своих карт пока нет" to "Создайте карту или сделайте личную копию карты из подписок."
        group==MapGroup.Following -> "Пока нет подписок" to "Откройте каталог и подпишитесь на карты для своих сессий."
        else -> "Каталог пока пуст" to "Опубликуйте свою карту, чтобы другие могли бесплатно ей пользоваться."
    }
    Column(Modifier.fillMaxWidth().padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Icon(painterResource(Res.drawable.lucide_map),null,Modifier.size(40.dp),tint=Share.colors.muted)
        ShareTitle(title,style=MaterialTheme.typography.titleMedium)
        ShareHint(details)
        if (filter) ShareTextButton(reset) { Text("Сбросить фильтры") }
    }
}

@Composable
private fun MapImagePreview(row:MapSummary,modifier:Modifier,manual:(()->Unit)?) {
    Box(modifier.clip(MaterialTheme.shapes.medium).background(Share.colors.header),contentAlignment=Alignment.Center) {
        val url=row.previewUrl
        if (!url.isNullOrBlank()) Artwork(url,row.name,Modifier.fillMaxSize())
        else if (manual==null) Icon(painterResource(Res.drawable.lucide_map),"Без превью",Modifier.size(38.dp),tint=Share.colors.muted)
        if (manual!=null) {
            val position=if (row.previewStale) Alignment.BottomCenter else Alignment.Center
            ShareTextButton(manual,Modifier.align(position).background(Share.colors.popup,MaterialTheme.shapes.small)) {
                Text(if (row.previewStale) "Обновить превью" else "Создать превью")
            }
        } else if (row.previewStale) Text("Прежний снимок",Modifier.align(Alignment.BottomCenter)
            .background(Share.colors.popup,MaterialTheme.shapes.small).padding(5.dp),fontSize=11.sp)
    }
}

@Composable
internal fun MapTileDetails(row:MapSummary,grid:Boolean,dirty:Boolean,tags:List<String>,toggle:(String)->Unit,manual:(()->Unit)?) {
    if (grid) MapImagePreview(row,Modifier.fillMaxWidth().height(190.dp),manual)
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        if (!grid) MapImagePreview(row,Modifier.size(108.dp,112.dp),manual)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
            FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Text(row.name,style=MaterialTheme.typography.displayLarge.copy(fontSize=18.sp,lineHeight=22.sp),
                    maxLines=3,overflow=TextOverflow.Ellipsis)
                Text(when {
                    dirty -> "Черновик на устройстве"
                    row.publishedAt==null -> "Черновик"
                    else -> "Опубликована"
                },color=Share.colors.secondary,fontSize=10.sp,lineHeight=22.sp)
            }
            if (row.author.isNotBlank()) Text(row.author,color=Share.colors.secondary,fontSize=12.sp,lineHeight=17.sp)
            Text("${row.width.toInt()} × ${row.height.toInt()} · Плитки ${row.tileCount}"+
                (if (row.objectCount>0) " · Объекты ${row.objectCount}" else ""),fontSize=12.sp,lineHeight=17.sp,
                color=Share.colors.secondary)
            if (row.tags.isNotEmpty()) FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),
                verticalArrangement=Arrangement.spacedBy(4.dp)) {
                for (tag in row.tags) {
                    val active=tags.any { it.equals(tag,true) }
                    Text(tag,Modifier.clip(MaterialTheme.shapes.small)
                        .background(if (active) Share.colors.selection else Share.colors.background)
                        .clickable(onClickLabel="Фильтр по тегу") { toggle(tag) }
                        .padding(horizontal=7.dp,vertical=4.dp),fontSize=11.sp,lineHeight=14.sp,color=Share.colors.secondary)
                }
            }
        }
    }
}
