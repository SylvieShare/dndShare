package ru.dndshare.preview.catalogue

import ru.dndshare.preview.*

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.graphics.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.resources.*
import org.jetbrains.compose.resources.painterResource
import ru.sylvieshare.ui.*

@Composable
internal fun DictionaryIcon(row:Suggest?,type:SuggestType?,modifier:Modifier) {
    val name=row?.value ?: type?.name.orEmpty()
    val color=colorFromHex(row?.color ?: type?.color.orEmpty(),Share.colors.highlight)
    val image=row?.iconImageUrl?.takeIf(String::isNotBlank)
    val svg=row?.svg?.takeIf(String::isNotBlank)
    val fallback=type?.iconImageUrl?.takeIf(String::isNotBlank)
    if (image!=null) Artwork(image,name,modifier,handbook=true,fit=true)
    else DisplayGlyph(svg ?: if (fallback==null) type?.svg.orEmpty() else "",name,color,modifier) {
        if(fallback!=null) Artwork(fallback,name,modifier,handbook=true,fit=true)
        else Box(modifier.background(color.copy(alpha=.12f),MaterialTheme.shapes.small),contentAlignment=Alignment.Center) {
            Text(name.take(1).uppercase(),fontWeight=FontWeight.Bold,color=color)
        }
    }
}

@Composable
internal fun DictionaryRow(row:Suggest,selected:Boolean=false,select:(()->Unit)?=null,
                           type:SuggestType?=null,description:Boolean=true,actions:(@Composable ()->Unit)?=null) {
    ShareTile(Modifier.fillMaxWidth(),selected=selected,onClick=select,
        color=if(select==null) Share.colors.surface else Share.colors.raised) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val accent=colorFromHex(row.color ?: type?.color.orEmpty(),Share.colors.highlight)
            DictionaryIcon(row,type,Modifier.size(36.dp))
            Column(Modifier.weight(1f).padding(start=10.dp)) {
                Text(row.value,fontWeight=FontWeight.Bold)
                row.code?.takeIf { it.isNotBlank() && it!=row.value }?.let { SmallLabel(it,accent) }
            }
            if (select!=null && selected) Icon(painterResource(Res.drawable.lucide_circle_check),
                "Выбрано",Modifier.size(20.dp),tint=Share.colors.highlight)
            actions?.invoke()
        }
        if (description && !row.desc.isNullOrBlank()) RichDescription(row.desc.orEmpty())
    }
}

@Composable
internal fun DictionaryPicker(scope:FormScope,type:Long,label:String,keys:List<String>,close:()->Unit,
                              choose:(Suggest)->Unit) {
    val words=rememberRequest(scope.catalogue,type,scope.library) {
        scope.library?.metadata?.suggests?.get(type.toString()) ?:
            scope.catalogue.handbookDictionary(scope.game.sourceId,type)
    }
    var query by rememberSaveable { mutableStateOf("") }
    FormDialog(close,title={ ShareHeading(label) },confirmButton={ ShareTextButton(close) { Text("Закрыть") } },
        text={
            Column(Modifier.fillMaxWidth().height(420.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                SearchField(query,"Название или код") { query=it }
                Loaded(words) { all ->
                    val rows=remember(all,query,keys) {
                        all.filter { it.matchesSearch(query) }.sortedByDescending { it.id.toString() in keys }
                    }
                    if (rows.isEmpty()) ShareHint("Ничего не найдено")
                    LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        items(rows,key={it.id}) { row ->
                            ReferenceReader(scope.catalogue,scope.index,scope.library) {
                                DictionaryRow(row,row.id.toString() in keys,select={choose(row)},
                                    type=scope.index?.dictionaries?.find { it.id==type })
                            }
                        }
                    }
                }
            }
        })
}
