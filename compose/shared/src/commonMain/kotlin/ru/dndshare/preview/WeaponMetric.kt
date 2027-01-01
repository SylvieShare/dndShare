package ru.dndshare.preview

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.sylvieshare.ui.Share

internal data class WeaponDamage(val count: Int, val sides: Int?, val type: String) {
    val formula get() = if (sides == null) count.toString() else "${count}к$sides"
}

internal fun JsonObject.damageMetric(label: String = ""): WeaponDamage? {
    if (isEmpty()) return null
    val die = text("dice_id").lowercase().removePrefix("d").removePrefix("к").toIntOrNull()
    return WeaponDamage(this["count"].number(1).coerceAtLeast(1), die?.takeIf { it > 1 }, label)
}

@Composable
internal fun WeaponMetric(damage: WeaponDamage) {
    Column(Modifier.widthIn(min = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            if (damage.sides == null || damage.count > 1)
                Text(damage.count.toString(), fontWeight = FontWeight.Bold, fontSize = 15.sp)
            if (damage.sides != null) SystemDie(damage.sides, 34.dp, animated = false)
        }
        Text("УРОН", color = Share.colors.secondary, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold)
    }
}
