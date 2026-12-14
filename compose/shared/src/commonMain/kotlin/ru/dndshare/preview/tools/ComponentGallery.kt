package ru.dndshare.preview.tools

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

/** Interactive examples for reviewers. All changes remain in the open gallery. */
@Composable
internal fun ComponentGallery() {
    val colors = Share.colors
    var dialog by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf(true) }
    var selected by remember { mutableIntStateOf(0) }
    var name by remember { mutableStateOf("Лиссара") }
    var amount by remember { mutableIntStateOf(60) }
    var description by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth(),verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ShareHeading("UI-кит")
        Kicker("Палитра")
        FlowRow(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            for ((label,tint) in listOf("Акцент" to colors.accent,"Выделение" to colors.highlight,
                "Информация" to colors.info,"Успех" to colors.success,"Предупреждение" to colors.warning,
                "Ошибка" to colors.danger,"Панель" to colors.surface,"Поле" to colors.raised))
                Column {
                    Box(Modifier.size(96.dp,42.dp).background(tint,MaterialTheme.shapes.small))
                    ShareHint(label)
                }
        }
        Kicker("Кнопки и состояния")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            ShareButton({ dialog=true }) { Text("Открыть диалог") }
            ShareSecondaryButton({ checked=!checked }) { Text("Переключить") }
            ShareButton({ checked=false },destructive=true,enabled=checked) { Text("Отключить") }
            ShareButton({},busy=true) { Text("Сохранение") }
        }
        ShareTile(Modifier.fillMaxWidth()) {
            Kicker("Ввод")
            ShareLabeledField(name,{ name=it },"Имя")
            DescriptionField(description,"Описание") { description=it }
            Row(verticalAlignment = Alignment.CenterVertically) {
                ShareCheckbox(checked,{ checked=it })
                Text("Доступно",Modifier.weight(1f))
                ShareSwitch(checked,{ checked=it })
            }
            ScrollTabs(listOf("Один","Два","Три"),selected) { selected=it }
            Counter("Доля",amount,0..100) { amount=it }
            Slider(amount.toFloat(),{amount=it.toInt()},valueRange=0f..100f)
            ShareDonutChart(listOf(ShareSegment(amount.toDouble(),colors.accent), ShareSegment(100.0-amount,colors.info)),
                "Доля $amount процентов",Modifier.size(164.dp)) { Text("$amount %") }
        }
        if (dialog) ShareDialog(onDismissRequest={ dialog=false },title={ ShareHeading("Пример диалога") },
            text={ Text(name.ifBlank { "Имя не указано" }) },
            confirmButton={ ShareButton({ dialog=false }) { Text("Закрыть") } })
    }
}
