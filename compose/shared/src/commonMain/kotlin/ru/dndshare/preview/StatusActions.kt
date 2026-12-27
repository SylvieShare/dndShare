package ru.dndshare.preview

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.sylvieshare.ui.*

@Composable
internal fun StatusActions(
    mechanic: StatusMechanic, enabled: Boolean, prompt: (String,Int,Boolean) -> Unit,
    setDifficulty: (Int) -> Unit, damage: (String) -> Unit,
) {
    mechanic.repeat?.let { save ->
        val condition = save.text("condition")
        var accepted by remember(mechanic.uid,mechanic.params) { mutableStateOf(false) }
        if (condition.isNotBlank()) {
            ShareHint(condition)
            Row(verticalAlignment=Alignment.CenterVertically) {
                ShareCheckbox(accepted,{accepted=it})
                Text("Условия выполнены")
            }
        }
        val dc = mechanic.repeatDC
        var difficultyChanged = false
        if (save["dc"].number()<=0) {
            var input by remember(mechanic.uid,dc) { mutableStateOf(dc?.toString().orEmpty()) }
            ShareLabeledField(input,{ input=it.filter(Char::isDigit).take(3) },"Сложность спасброска")
            difficultyChanged = input.toIntOrNull()!=dc || input.isNotEmpty() && dc == null
            if (difficultyChanged) ShareTextButton({
                setDifficulty(input.toInt())
            },enabled=enabled && input.toIntOrNull() in 1..100) { Text("Задать сложность") }
        }
        val ability = save["ability"].number()
        if (dc!=null && ability in 1..6)
            ShareSecondaryButton({ prompt("repeat",ability,accepted) },enabled=enabled && !difficultyChanged && (condition.isBlank() || accepted)) {
                Text("Повторный спасбросок · Сл $dc")
            }
    }
    mechanic.ongoing?.let { rule ->
        if (mechanic.damagePhase && mechanic.count>0) {
            val formula = mechanic.count.toString()+rule.text("dice")
            ShareSecondaryButton({
                damage(formula)
            },enabled=enabled) { Text("Бросить и применить урон · $formula") }
        } else if (mechanic.phase in setOf("initial_save","turn_save")) {
            val ability=rule["save_ability"].number()
            ShareSecondaryButton({ prompt("save",ability,false) },enabled=enabled && ability in 1..6 &&
                rule["save_dc"].number() in 1..100) { Text("Спасбросок · Сл "+rule.text("save_dc")) }
        }
    }
}
