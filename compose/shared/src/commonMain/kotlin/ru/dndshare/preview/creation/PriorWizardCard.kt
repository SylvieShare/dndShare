package ru.dndshare.preview.creation

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

/** Shared transfer control. Preview is local; accepting never creates a character. */
@Composable
internal fun <T> PriorWizardCard(
    checkpoint:WizardCheckpoint<T>,kind:PriorWizardKind,current:T,action:Action,
    convert:(String)->T?,summary:(T)->String,
    editions:Map<String,Long> = emptyMap(),otherEdition:((String)->Unit)?=null,
    install:(T)->Unit,
) {
    val space=LocalSpace.current
    val source=space.priorWizards
    val offer=rememberRequest(checkpoint,source,kind,editions,retainOnFailure=false) {
        var version:String?=null
        val candidate=checkpoint.offer(source,kind,editions) { raw ->
            val converted=convert(raw)
            if (converted==null && otherEdition!=null) {
                val value=ru.dndshare.client.model.WireJson.parseToJsonElement(raw).jsonObject
                version=value["version"]?.jsonPrimitive?.content ?: "2014"
            }
            converted
        }
        candidate to version
    }
    var selected by remember(checkpoint) { mutableStateOf<WizardOffer<T>?>(null) }
    if (offer.failure!=null) {
        ShareHint("Не удалось прочитать черновик. Исходная запись сохранена.")
        ShareTextButton(offer::retry,enabled=!offer.loading) { Text("Проверить снова") }
    }
    if (otherEdition!=null) offer.value?.second?.let { version ->
        ShareSecondaryButton({otherEdition(version)},Modifier.fillMaxWidth(),enabled=!action.busy) {
            Text("К черновику редакции $version")
        }
    }
    offer.value?.first?.let { row ->
        ShareSecondaryButton({selected=row},Modifier.fillMaxWidth(),enabled=!action.busy && !offer.loading) {
            val title=if (row.fromBackup) "Другой черновик на устройстве" else "Черновик прежнего сайта"
            Text(if (kind==PriorWizardKind.CompactDnd) "$title · компактный" else title)
        }
    }
    selected?.let { row ->
        ShareDialog(onDismissRequest={selected=null},title={ShareHeading("Открыть черновик?")},
            text={
                Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Text(summary(row.value))
                    ShareHint(space.user?.let { "Профиль · "+it.login } ?: "Гостевой режим")
                    Text("Текущий сохранённый черновик останется на устройстве. К нему можно вернуться из этого же окна.")
                    if (!row.fromBackup) ShareHint("Запись прежнего сайта не изменится.")
                }
            },
            dismissButton={ShareTextButton({selected=null}) { Text("Отмена") }},
            confirmButton={ShareButton({
                selected=null
                action.run {
                    try { install(checkpoint.accept(source,row,current)) }
                    finally { offer.retry() }
                }
            },enabled=!action.busy) { Text("Открыть") }})
    }
}
