package ru.dndshare.preview

import androidx.compose.runtime.Composable
import ru.dndshare.client.red.*
import ru.sylvieshare.ui.*

@Composable
internal fun RedRolePoints(allocation:RedAllocation,editable:Boolean,enabled:Boolean,change:(String,Int)->Unit) {
    if (allocation.costs.isEmpty()) return
    ShareHint("Осталось очков · ${allocation.remaining} из ${allocation.budget}")
    for ((key,cost) in allocation.costs) {
        val label=redRoleLabels.getValue(key)+if (cost>1) " · ×$cost" else ""
        val value=allocation.value(key)
        if (editable) ShareCounter(label,value,allocation.range(key),enabled=enabled) { change(key,it) }
        else ShareValueRow(label,value.toString())
        if (editable && key=="pharmaceuticals" && allocation.recipes.isNotEmpty() && allocation.recipes.size>=value)
            ShareHint(if (allocation.creating) "При снижении ранга уберётся последний выбранный рецепт."
                else "Чтобы снизить ранг, сначала уберите рецепт.")
    }
}
