package ru.dndshare.preview.maps

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.maps.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

private val categoryArt=mapOf(
    "floor" to Res.drawable.map_category_floor,"wall" to Res.drawable.map_category_wall_straight,
    "water" to Res.drawable.map_category_water,"railway" to Res.drawable.map_category_railway,
    "stairs" to Res.drawable.map_category_stairs,"frame" to Res.drawable.map_category_frame,
    "bridge" to Res.drawable.map_category_bridge,"passage" to Res.drawable.map_category_passage,
    "column" to Res.drawable.map_category_column,"object" to Res.drawable.map_category_prop
)

@Composable
internal fun ColumnScope.ModelList(
    models:List<TileModel>,objects:Boolean?,chosen:String?,unlocked:Boolean,select:(TileModel)->Unit,
    drag:ShelfDrag?=null,drop:((TileModel,GridCell)->Unit)?=null,
) {
    val visible=remember(models,objects) { models.filter { !it.hidden && (objects==null || (it.tileType=="object")==objects) } }
    val packs=remember(visible) { visible.associate { it.pack to it.collectionName.ifBlank { it.pack } }
        .filterKeys(String::isNotBlank).toList().sortedBy { it.second } }
    var filter by remember(objects) { mutableStateOf(ModelFilter()) }
    var filtering by remember { mutableStateOf(false) }
    val pack=filter.pack.takeIf { key -> packs.any { it.first==key } }.orEmpty()
    val categories=remember(visible,pack) {
        val present=visible.filter { pack.isEmpty() || it.pack==pack }.map { it.family }.distinct()
        tileCategories.keys.filter { it in present } + present.filterNot { it in tileCategories }
    }
    val selected=visible.firstOrNull { it.id==chosen }
    LaunchedEffect(selected) {
        if (selected!=null && !filter.matches(selected)) {
            filter=filter.copy(pack=selected.pack,category=selected.family,
                lights=filter.lights?.takeIf { it==(selected.lightCount>0) },
                decor=filter.decor?.takeIf { it==selected.hasDecor },search="")
        }
    }
    val category=filter.category.takeIf { it in categories } ?:
        if (objects==false && filter.search.isBlank()) selected?.family?.takeIf { it in categories } ?: categories.firstOrNull().orEmpty() else ""
    val active=filter.copy(pack=pack,category=category)
    val sections=remember(visible,active) { modelSections(visible,active) }
    val scroll=rememberLazyGridState()
    LaunchedEffect(active) { scroll.scrollToItem(0) }
    SearchField(filter.search,"Название, набор или код") { filter=filter.copy(search=it) }
    LazyVerticalGrid(GridCells.Adaptive(105.dp),Modifier.fillMaxWidth().weight(1f,fill=false),state=scroll,
        horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        item(span={ GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if (packs.size>1) ChooseRow("Набор",listOf("" to "Все")+packs,listOf(pack)) {
                    filter=filter.copy(pack=it,category="")
                }
                val count=listOfNotNull(filter.decor,filter.lights).size
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text(tileCategories[category] ?: category.ifBlank { "Все модели" },Modifier.weight(1f),
                        fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                    ShareTextButton({ filtering=true }) { Text(if(count>0) "Фильтры · "+count else "Фильтры") }
                }
                if(categories.size>1) {
                    val bar=rememberScrollState()
                    Row(Modifier.fillMaxWidth().horizontalScroll(bar),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                        if (objects!=false) ShareChip(category.isEmpty(),{filter=filter.copy(category="")}) { Text("Все") }
                        for (key in categories) {
                            val label=tileCategories[key] ?: key
                            val art=categoryArt[key]
                            ShareTile(Modifier.size(52.dp).semantics { contentDescription=label },selected=category==key,
                                onClick={filter=filter.copy(category=key)},padding=PaddingValues(4.dp)) {
                                if (art!=null) Image(painterResource(art),null,Modifier.fillMaxSize())
                                else Text(label.take(3))
                            }
                        }
                    }
                }
            }
        }
        if (sections.isEmpty()) item(span={ GridItemSpan(maxLineSpan) }) {
            Column {
                ShareHint(if (visible.isEmpty()) "Нет доступных моделей." else "Ничего не найдено.")
                if (visible.isNotEmpty()) ShareTextButton({ filter=ModelFilter() }) { Text("Сбросить фильтры") }
            }
        }
        for (section in sections) {
            if (section.title.isNotBlank()) item(span={ GridItemSpan(maxLineSpan) }) {
                val model=section.models.first()
                Column(Modifier.padding(top=6.dp)) {
                    Text(section.title,fontWeight=FontWeight.Bold)
                    if (pack.isEmpty() && packs.size>1 && model.collectionName.isNotBlank()) ShareHint(model.collectionName)
                }
            }
            if (section.shape.isNotBlank()) item(span={ GridItemSpan(maxLineSpan) }) { ShareHint(section.shape) }
            items(section.models,key={it.id}) { row ->
                ShareTile(Modifier.fillMaxWidth().dragModel(row,if(unlocked) drag else null,drop),
                    selected=row.id==chosen,enabled=unlocked,onClick={select(row)},color=Share.colors.raised,
                    padding=PaddingValues(6.dp),gap=3.dp) {
                    Box(Modifier.fillMaxWidth().height(80.dp),contentAlignment=Alignment.Center) {
                        val art=categoryArt[row.family]
                        if (row.previewUrl.isNullOrBlank() && art!=null) Image(painterResource(art),row.name,Modifier.size(66.dp))
                        else Artwork(row.previewUrl,row.name,Modifier.fillMaxSize(),fit=true)
                        if (row.lightCount>0) Row(Modifier.align(Alignment.TopEnd)
                            .background(Share.colors.popup,MaterialTheme.shapes.small).padding(3.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            Icon(painterResource(Res.drawable.lucide_lightbulb),"Освещение",Modifier.size(14.dp),tint=Share.colors.highlight)
                            Text(row.lightCount.toString(),fontSize=12.sp)
                        }
                    }
                    Text(row.name,fontWeight=FontWeight.Bold,fontSize=13.sp,lineHeight=16.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                    if (objects==null && row.definitionId.isNotBlank()) ShareHint(row.definitionId)
                    val tags=listOfNotNull(if (row.width>1 || row.height>1) row.width.toString()+" × "+row.height else null,
                        row.supportSlots?.size?.takeIf { it>0 }?.let { "Пазов "+it })
                    if (tags.isNotEmpty()) ShareHint(tags.joinToString(" · "))
                }
            }
        }
    }
    if (filtering) PaletteFilters(filter,{ filter=it },{ filtering=false })
}

@Composable
private fun PaletteFilters(filter:ModelFilter,apply:(ModelFilter)->Unit,close:()->Unit) {
    var draft by remember { mutableStateOf(filter) }
    FormDialog(onDismissRequest=close,title={ ShareHeading("Фильтры моделей") },scrollable=true,text={
        Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            @Composable fun field(label:String,current:Boolean?,yes:String,no:String,set:(Boolean?)->Unit) {
                ShareTitle(label)
                FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    for ((key,name) in listOf(null to "Любое",false to no,true to yes))
                        ShareChip(current==key,{ set(key) }) { Text(name) }
                }
            }
            field("Наполнение",draft.decor,"С предметами","Свободные") { draft=draft.copy(decor=it) }
            field("Освещение",draft.lights,"Есть свет","Без света") { draft=draft.copy(lights=it) }
            ShareTextButton({ draft=draft.copy(lights=null,decor=null) }) { Text("Сбросить") }
        }
    },confirmButton={ ShareButton({ apply(draft);close() }) { Text("Применить") } },
        dismissButton={ ShareTextButton(close) { Text("Отмена") } })
}
