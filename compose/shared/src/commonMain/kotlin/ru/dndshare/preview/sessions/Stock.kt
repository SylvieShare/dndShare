package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import org.jetbrains.compose.resources.painterResource
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

private enum class StockPanel { Menu, Delete }

@Composable
internal fun Stock(
    view:SessionView,doc:JsonObject,participants:List<JsonObject>,enabled:Boolean,send:(suspend ()->Unit)->Unit,inPanel:Boolean,
) {
    val space=LocalSpace.current
    val repo=space.exchange
    val session=view.session.uuid
    val rows=remember(doc) { doc["entries"].arrayValue().filterIsInstance<JsonObject>().associateBy { it.text("id") } }
    val offers=remember(doc) { doc["transfers"].arrayValue().filterIsInstance<JsonObject>() }
    val ids=remember(rows,offers) {
        (rows.values+offers).flatMap { row ->
            val entry=row["entry"].objectValue()
            listOfNotNull(entry["magic_item_id"].referenceId(),entry["item_id"].referenceId())
        }.filter { it>0 }.toSet()
    }
    val sources=rememberRequest(space,ids) { space.catalogue.itemsByIds(ids) }
    val records=sources.value.orEmpty()
    val icons=rememberRequest(space) { space.catalogue.inventoryIcons() }.value.orEmpty()
    val art=remember(icons) { icons.filter { it.text("purpose")=="item" }.associateBy { it["id"].referenceId() } }
    val emptyCell=icons.firstOrNull { it.text("purpose")=="empty_cell" && it["itemTypeId"].number()==2 }?.text("imageUrl")
    val grid=remember(session,rows) { BagGridState() }
    val bySlot=remember(rows) { rows.values.associateBy { it["slot"].number() } }
    val positions=remember(rows) { JsonObject(rows.mapValues { JsonPrimitive(it.value["slot"].number()) }) }
    val entries=remember(rows) { rows.map { (id,row)->JsonObject(row["entry"].objectValue()+("uid" to JsonPrimitive(id))) } }
    var creating by remember(session) { mutableStateOf<Boolean?>(null) }
    var empty by remember(session) { mutableStateOf<CellAddress?>(null) }
    val context=sessionContext(view.session)
    var selected by remember(session,rows) { mutableStateOf<Moving?>(null) }
    var panel by remember(selected) { mutableStateOf(StockPanel.Menu) }
    var detail by remember(session) { mutableStateOf<JsonObject?>(null) }

    val drop:(Moving,CellAddress?)->Unit=drop@{ picked,to ->
        if (!enabled || to==null || picked.from==to) return@drop
        val target=bySlot[to.slot]?.text("id")
        send { repo.moveStock(view,picked.uid,picked.from.slot,to.slot,target) }
    }
    val heading:@Composable ()->Unit={
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
            if (grid.selected==null) ShareHeading("Инвентарь мастера") else {
                Text("Куда переместить «"+rows[grid.selected?.uid]?.text("name").orEmpty()+"»?",
                    Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis)
                ShareTextButton(grid::clear) { Text("Отмена") }
            }
        }
    }
    if (!inPanel) heading()
    if (empty!=null) ShareActionMenu({ empty=null },anchor=ShareMenuAnchor.Pointer) {
        if (context!=null) SheetCommand("Добавить из справочника",Res.drawable.lucide_book_open,enabled) {
            empty=null;creating=false
        }
        SheetCommand("Добавить своё",Res.drawable.lucide_pencil,enabled) { empty=null;creating=true }
    }
    creating?.let { manual -> key(session) {
        NewStock(view.session,manual,enabled,{ creating=null }) { draft ->
            send {
                repo.addStock(view,draft)
                creating=null
            }
        }
    } }
    if (sources.failure!=null) ShareTextButton(sources::retry) { Text("Загрузить данные предметов снова") }
    // The extra row always accepts additions. The server permits moves there only after a full row.
    val last=(bySlot.keys.maxOrNull() ?: 0)/4
    val limit=(last+1)*4+if (bySlot.keys.count { it/4==last }==4) 4 else 0
    Box(Modifier.widthIn(max=440.dp).fillMaxWidth()) {
        BagCells(session,entries,positions,grid,records,art,emptyCell,emptySet(),enabled,drop,
            { selected=it },{ empty=it },fixedColumns=4,slotLimit=limit,active=selected?.from ?: empty,
            hintsEnabled=creating==null && detail==null,
            label={ rows[it.text("uid")]?.text("name").orEmpty() })
    }

    if (inPanel && grid.selected!=null) heading()
    if (entries.isEmpty()) ShareHint("Нажмите свободную ячейку, чтобы добавить предмет.")
    selected?.let { picked ->
        val row=rows[picked.uid] ?: return@let
        val entry=row["entry"].objectValue()
        val title=row.text("name")
        val item=records[entry["magic_item_id"].referenceId() ?: entry["item_id"].referenceId()]
        val image=item?.iconImageUrl ?: art[entry["icon_preset_id"].referenceId()]?.text("imageUrl")
        when(panel) {
            StockPanel.Menu -> SheetMenu(title,image,Res.drawable.lucide_box,{ selected=null },
                "Количество · "+entry["count"].number(1),{ detail=row;selected=null }) {
                ShareSubmenu("Передать игроку",{ selected=null },icon={
                    Icon(painterResource(Res.drawable.lucide_users),null,Modifier.size(18.dp))
                }) { done ->
                    val players=participants.filter { it.text("charUuid").isNotBlank() }
                    if (players.isEmpty()) ShareMenuLabel("В сессии нет получателей.")
                    for (player in players) ShareActionItem(player.participantName(),enabled=enabled,icon={
                        Artwork(player.participantImage(),player.participantName(),Modifier.size(32.dp),fit=true,character=true)
                    }) {
                        done()
                        send { repo.offer(view,picked.uid,player.text("charUuid"),title) }
                    }
                }
                SheetCommand("Переместить в другую ячейку",Res.drawable.lucide_layout_grid,enabled) { selected=null;grid.selected=picked }
                ShareMenuDivider()
                SheetCommand("Удалить",Res.drawable.lucide_trash,enabled,danger=true,dismiss=false) { panel=StockPanel.Delete }
            }
            StockPanel.Delete -> ShareConfirmation("Удалить предмет?","Стопка «"+title+"» будет удалена.",
                "Удалить","Отмена",{ selected=null },enabled=enabled,destructive=true) {
                selected=null
                send { repo.deleteStock(view,picked.uid) }
            }
        }
    }
    if (offers.isNotEmpty()) ShareHeading("Передачи")
    for (row in offers) key(row.text("id")) {
        val event=row["eventId"].referenceId()
        val incoming=row["addressedToDm"]==JsonPrimitive(true)
        ShareTile(Modifier.fillMaxWidth()) {
            TransferSummary(row,null,participants)
            ShareTextButton({ detail=row }) { Text("Описание") }
            if (event!=null && row.text("status")=="pending") {
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    if (incoming) ShareButton({ send { repo.approve(view,event) } },enabled=enabled) { Text("Принять") }
                    ShareSecondaryButton({ send { repo.resolveApplication(view,event,null) } },enabled=enabled) {
                        Text(if (incoming) "Отклонить" else "Отозвать")
                    }
                }
            }
        }
    }
    detail?.let { row ->
        val entry=row["entry"].objectValue()
        val id=entry["magic_item_id"].referenceId() ?: entry["item_id"].referenceId()
        val description=entry["override"].objectValue().text("desc").ifBlank { records[id]?.data?.text("desc").orEmpty() }
        val nav=LocalNav.current
        FormDialog({ detail=null },scrollable=true,
            title={ ShareHeading(row.text("name").ifBlank { row.text("itemName") }) },
            text={ if (description.isBlank()) ShareHint("Нет описания.") else RichDescription(description) },
            confirmButton={ if (id!=null) ShareTextButton({ detail=null;nav.go(itemAddress(id,view.session.sourceVersionId)) }) {
                Text("В справочник")
            } },dismissButton={ ShareTextButton({ detail=null }) { Text("Закрыть") } })
    }
}
