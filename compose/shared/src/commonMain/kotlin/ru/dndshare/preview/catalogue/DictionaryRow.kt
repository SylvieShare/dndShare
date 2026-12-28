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
internal fun DictionaryRow(row:Suggest,selected:Boolean=false,select:(()->Unit)?=null,edit:(()->Unit)?=null) {
    ShareTile(Modifier.fillMaxWidth(),selected=selected,onClick=select,
        color=if(select==null) Share.colors.surface else Share.colors.raised) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val accent=row.color?.removePrefix("#")?.takeIf { it.length==6 }?.toIntOrNull(16)
                ?.let { Color(it or 0xff000000.toInt()) } ?: Share.colors.highlight
            Box(Modifier.width(3.dp).height(32.dp).background(accent,MaterialTheme.shapes.small))
            if (!row.iconImageUrl.isNullOrBlank()) {
                Artwork(row.iconImageUrl,row.value,Modifier.padding(start=10.dp).size(34.dp),handbook=true,fit=true)
            }
            Column(Modifier.weight(1f).padding(start=10.dp)) {
                Text(row.value,fontWeight=FontWeight.Bold)
                row.code?.takeIf { it.isNotBlank() && it!=row.value }?.let { SmallLabel(it,accent) }
            }
            if (select!=null && selected) Icon(painterResource(Res.drawable.lucide_circle_check),
                "Выбрано",Modifier.size(20.dp),tint=Share.colors.highlight)
            if (edit!=null) ShareIconButton(edit) {
                Icon(painterResource(Res.drawable.lucide_pencil),"Изменить значение")
            }
        }
        if (!row.desc.isNullOrBlank()) RichDescription(row.desc.orEmpty())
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
                                DictionaryRow(row,row.id.toString() in keys,select={choose(row)})
                            }
                        }
                    }
                }
            }
        })
}
