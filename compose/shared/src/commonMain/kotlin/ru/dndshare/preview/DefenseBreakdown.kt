package ru.dndshare.preview

import androidx.compose.runtime.Composable
import ru.dndshare.client.character.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.sylvieshare.ui.*

/** Keep the same armor components in the character editor and the GM's readout. */
@Composable
internal fun ArmorBreakdown(derived:DndDerivedValues) {
    val armor=derived.armor
    val details=derived.armorDetails
    ShareTile(Modifier.fillMaxWidth(),color=Share.colors.raised,padding=PaddingValues(10.dp),gap=4.dp) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                ShareTitle(armor.baseName)
                if (details.formula.isNotBlank()) ShareHint(details.formula)
            }
            Text(armor.baseValue.toString(),color=Share.colors.highlight)
        }
    }
    armor.shield?.let { ShareValueRow(it.name,signed(armor.shieldValue),filled=true) }
    if (details.shieldHint.isNotBlank()) ShareHint(details.shieldHint)
    for (note in details.conflicts) ShareHint(note)
    for (warning in details.warnings) Text(warning,color=Share.colors.danger)
    for ((name,value) in armor.features) ShareValueRow(name,signed(value))
    if (armor.minimum>0) ShareValueRow("Минимум",armor.minimum.toString())
}
