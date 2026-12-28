package ru.dndshare.preview

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.sylvieshare.ui.*

private val denominations = listOf("мм", "см", "зм", "эм", "пм")
private val metals = listOf(Color(0xffe59870), Color(0xffc7cfdf), Color(0xffffca59), Color(0xff9ad5b9), Color(0xffa4caff))

internal data class Coin(val id: String, val title: String, val image: String?, val color: Color, val amount: Long?)

@Composable
internal fun CoinLabel(coin: Coin, selected: Boolean = false, choose: (() -> Unit)? = null) {
    val modifier = if (choose == null) Modifier else Modifier.clip(MaterialTheme.shapes.small)
        .background(if (selected) coin.color.copy(alpha = .17f) else Share.colors.raised)
        .clickable(role = Role.RadioButton, onClick = choose).heightIn(min = 45.dp).padding(horizontal = 8.dp)
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        if (!coin.image.isNullOrBlank()) Artwork(coin.image, coin.title, Modifier.size(24.dp), handbook = true, fit = true)
        else Box(Modifier.size(18.dp).background(coin.color, CircleShape)
            .padding(3.dp).border(1.dp, Color.Black.copy(alpha = .3f), CircleShape))
        Column {
            Text(coin.amount?.toString() ?: "?", fontWeight = FontWeight.Bold, color = coin.color, fontSize = 15.sp)
            if (choose != null || coin.image.isNullOrBlank()) Text(coin.title, fontSize = 11.sp,
                lineHeight = 14.sp, color = Share.colors.secondary)
        }
    }
}

internal fun walletCoin(id: String, word: Suggest?, amounts: JsonObject): Coin {
    val index = (id.toIntOrNull() ?: 0) - 1
    return Coin(id, word?.value ?: denominations.getOrNull(index) ?: "№$id", word?.iconImageUrl,
        colorFromHex(word?.color.orEmpty(), metals.getOrNull(index) ?: Color.LightGray),
        runCatching { walletAmount(amounts, id) }.getOrNull())
}

@Composable
internal fun CoinPicker(coins: List<Coin>, selected: String, choose: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (unit in coins) CoinLabel(unit, unit.id == selected) { choose(unit.id) }
    }
}
