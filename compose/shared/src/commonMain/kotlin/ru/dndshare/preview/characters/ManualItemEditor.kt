package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun ManualFields(value:ManualItem,update:(ManualItem)->Unit) {
    val repo=LocalSpace.current.catalogue
    val icons=rememberRequest(repo) { repo.inventoryIcons().filter { it.text("purpose")=="item" } }
    ShareLabeledField(value.name,{ update(value.copy(name=it.take(150))) },"Название")
    ShareField(value.description,{ update(value.copy(description=it)) },Modifier.fillMaxWidth(),label={ Text("Описание") })
    ShareLabeledField(value.weight,{ update(value.copy(weight=it)) },"Вес одного предмета, фн.")
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text("Расходуемый",Modifier.weight(1f))
        ShareSwitch(value.consumable,{update(value.copy(consumable=it))})
    }
    val rows=icons.value.orEmpty()
    val selected=rows.find { it["id"].referenceId()==value.icon }
    ShareHint("Значок · "+(selected?.text("name") ?: if (value.icon==null) "Без значка" else "№"+value.icon))
    if (icons.loading) ShareSkeleton(Modifier.fillMaxWidth().height(52.dp))
    if (icons.failure!=null) ShareTextButton(icons::retry) { Text("Загрузить значки снова") }
    if (rows.isNotEmpty() || value.icon!=null) {
        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            item { ShareChip(value.icon==null,{update(value.copy(icon=null))}) { Text("Без значка") } }
            items(rows.size) { i ->
                val row=rows[i]
                val id=row["id"].referenceId()
                ShareChip(id==value.icon,{update(value.copy(icon=id))}) {
                    Artwork(row.text("imageUrl"),row.text("name"),Modifier.size(42.dp))
                }
            }
        }
    }
}

@Composable
internal fun ManualItemEditor(editor:SheetEditor,entry:JsonObject,close:()->Unit) {
    val initial=remember(entry) { ManualItem.read(entry) }
    var value by remember { mutableStateOf(initial) }
    ShareDialog(onDismissRequest=close,title={ ShareHeading("Свой предмет") },text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            ManualFields(value) { value=it }
        }
    },confirmButton={
        ShareButton({ editor.checked(close) { editor.sheet.editManualItem(entry,value) } },
            enabled=editor.enabled && value.valid && value!=initial) { Text("Сохранить") }
    },dismissButton={ShareTextButton(close) { Text("Отмена") }})
}
