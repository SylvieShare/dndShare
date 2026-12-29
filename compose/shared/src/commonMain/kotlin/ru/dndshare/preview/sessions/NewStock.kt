package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun NewStock(session:Campaign,custom:Boolean,enabled:Boolean,close:()->Unit,accept:(StockDraft)->Unit) {
    val context=sessionContext(session)
    val manual=custom || context==null
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var count by remember { mutableIntStateOf(1) }
    var browsing by remember { mutableStateOf(!manual) }
    var record by remember { mutableStateOf<CatalogueItem?>(null) }
    var charges by remember(record?.id) { mutableStateOf(mapOf<String,String>()) }
    var configure by remember(record?.id) { mutableStateOf(false) }
    val item=record.takeUnless { manual }
    val magic=item?.takeIf { it.typeId==19L }
    if (configure && magic!=null && context!=null) {
        MagicInstanceForm(context,null,magic,null,enabled,{ configure=false }) {
            accept(StockDraft.catalogue(magic,configured=it))
        }
        return
    }
    val valid=if (manual) name.isNotBlank() else item!=null &&
        (magic!=null || runCatching { newItemParams(item,charges) }.isSuccess)
    FormDialog(onDismissRequest=close,title={ ShareHeading("В инвентарь мастера") },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            if (manual) {
                ShareLabeledField(name,{ name=it.take(160) },"Название")
                Counter("Количество",count,1..999) { count=it }
                DescriptionField(description,"Описание") { description=it }
            } else {
                ShareValueRow("Предмет",item?.name ?: "Выбрать",filled=true,onClick={ browsing=true })
                if (item!=null && magic==null) ChargeSetup(item,charges) { key,value -> charges=charges+(key to value) }
            }
        }
    },confirmButton={
        ShareButton({
            when {
                manual -> accept(StockDraft.custom(name,count,description))
                magic!=null -> configure=true
                item!=null -> accept(StockDraft.catalogue(item,charges))
            }
        },enabled=enabled && valid) { Text(if (magic!=null) "Далее" else "Добавить") }
    },dismissButton={ ShareTextButton(close) { Text("Отмена") } })
    if (browsing && context!=null) LocalCataloguePicker.current(CataloguePick(
        "Выбрать предмет",context,{ StockDraft.types },{ if (record==null) close() else browsing=false },
        initialType=record?.typeId,enabled=enabled,accept={ !it.hidden && it.typeId in StockDraft.types },
    ) { record=it;browsing=false })
}
