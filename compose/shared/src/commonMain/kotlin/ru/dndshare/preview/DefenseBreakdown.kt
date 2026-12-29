package ru.dndshare.preview

import androidx.compose.runtime.Composable
import ru.dndshare.client.character.*
import ru.sylvieshare.ui.ShareValueRow

/** Keep the same armor components in the character editor and the GM's readout. */
@Composable
internal fun ArmorBreakdown(armor:ArmorReadout) {
    ShareValueRow(armor.baseName,armor.baseValue.toString(),filled=true)
    armor.shield?.let { ShareValueRow(it.name,signed(armor.shieldValue),filled=true) }
    for ((name,value) in armor.features) ShareValueRow(name,signed(value))
    if (armor.minimum>0) ShareValueRow("Минимум",armor.minimum.toString())
}
