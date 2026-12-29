package ru.dndshare.preview

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.sylvieshare.ui.*

private object BagHintPosition:PopupPositionProvider {
    override fun calculatePosition(anchorBounds:IntRect,windowSize:IntSize,layoutDirection:LayoutDirection,popupContentSize:IntSize):IntOffset {
        val x=(anchorBounds.center.x-popupContentSize.width/2).coerceIn(0,(windowSize.width-popupContentSize.width).coerceAtLeast(0))
        val y=if (anchorBounds.top>=popupContentSize.height+8) anchorBounds.top-popupContentSize.height-8 else anchorBounds.bottom+8
        return IntOffset(x,y.coerceIn(0,(windowSize.height-popupContentSize.height).coerceAtLeast(0)))
    }
}

@Composable
internal fun InventoryHint(title:String,entry:JsonObject,item:CatalogueItem?) {
    var visible by remember(entry) { mutableStateOf(false) }
    LaunchedEffect(entry) { delay(480);visible=true }
    if (!visible) return
    val details=entry["override"].objectValue().text("desc").ifBlank { item?.data?.text("desc").orEmpty() }
    val economy=inventoryItemEconomy(item,entry)
    val price=inventoryPrice(economy.cost,item?.data?.text("price").orEmpty())
    val summary=listOfNotNull(price.takeIf { it.isNotBlank() },economy.weight?.let { it.toString().removeSuffix(".0")+" фн." }).joinToString(" · ")
    Popup(popupPositionProvider=BagHintPosition) {
        ShareTile(Modifier.widthIn(max=290.dp),color=Share.colors.raised,padding=PaddingValues(12.dp),gap=6.dp) {
            ShareTitle(title)
            if (details.isNotBlank()) Text(plain(details),maxLines=5,overflow=TextOverflow.Ellipsis)
            if (summary.isNotBlank()) ShareHint(summary)
        }
    }
}
