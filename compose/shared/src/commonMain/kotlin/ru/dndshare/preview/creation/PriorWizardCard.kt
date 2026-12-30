package ru.dndshare.preview.creation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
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
    convert:(String)->T?,summary:(T)->String,facts:(T)->Map<String,String>,
    editions:Map<String,Long> = emptyMap(),otherEdition:((String)->Unit)?=null,
    install:(T)->Unit,
) {
    val space=LocalSpace.current
    val source=space.priorWizards
    val pending by checkpoint.pendingCreation.collectAsState()
    if (pending!=null) return
    val offer=rememberRequest(checkpoint,source,kind,editions,retainOnFailure=false) {
        var version:String?=null
        val candidate=checkpoint.offers(source,kind,editions) { raw ->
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
    var choosing by remember(checkpoint,kind) { mutableStateOf(false) }
    if (offer.failure!=null || offer.value?.first?.sourceUnavailable==true) {
        ShareHint("Не удалось прочитать черновик. Данные не изменены.")
        ShareTextButton(offer::retry,enabled=!offer.loading) { Text("Проверить снова") }
    }
    offer.value?.first?.unclaimed?.let { fingerprint ->
        ShareHint("Срок прежнего входа истёк. На устройстве есть черновик без подтверждённого автора. Продолжайте, только если он ваш.")
        ShareSecondaryButton({
            source.confirmOrigin(kind,fingerprint)
            offer.retry()
        },Modifier.fillMaxWidth(),enabled=!action.busy && !offer.loading) {
            Text("Это мой черновик")
        }
    }
    if (otherEdition!=null) offer.value?.second?.let { version ->
        ShareSecondaryButton({otherEdition(version)},Modifier.fillMaxWidth(),enabled=!action.busy) {
            Text("К черновику редакции $version")
        }
    }
    val rows=offer.value?.first?.rows.orEmpty()
    val compact=kind==PriorWizardKind.CompactDnd
    fun label(row:WizardOffer<T>)=when {
        row.fromBackup -> "Другой черновик на устройстве"
        row.fromArchive -> "Защищённая копия"
        else -> "Черновик прежнего сайта"
    }
    if (rows.isNotEmpty()) {
        val title=rows.singleOrNull()?.let(::label) ?: "Черновики · "+rows.size
        ShareSecondaryButton({
            if (rows.size==1) selected=rows.single() else choosing=true
        },Modifier.fillMaxWidth(),enabled=!action.busy && !offer.loading) {
            Text(if (compact) "$title · компактный" else title)
        }
    }
    val comparing=rows.isNotEmpty() && (choosing || selected!=null)
    val titles=if (comparing) rows.map { summary(it.value) } else emptyList()
    val notes=if (comparing) wizardDifferences(titles+summary(current),rows.map { facts(it.value) }+facts(current))
        else emptyList()
    if (choosing && comparing) ShareDialog(onDismissRequest={ choosing=false },
        title={ ShareHeading("Выберите черновик") },
        text={
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement=Arrangement.spacedBy(8.dp)) {
                for ((i,row) in rows.withIndex()) ShareTile(Modifier.fillMaxWidth(),enabled=!action.busy && !offer.loading,
                    onClick={ choosing=false;selected=row },padding=PaddingValues(12.dp)) {
                    Text(titles[i],fontWeight=FontWeight.SemiBold)
                    for (detail in notes.getOrNull(i).orEmpty()) Text(detail,fontSize=13.sp,lineHeight=18.sp,
                        maxLines=2,overflow=TextOverflow.Ellipsis,color=Share.colors.secondary)
                    ShareHint(if (row.fromBackup) "На устройстве" else "Прежний сайт")
                }
            }
        },
        confirmButton={ ShareTextButton({ choosing=false }) { Text("Закрыть") } })
    selected?.let { row ->
        ShareDialog(onDismissRequest={selected=null},title={ShareHeading("Открыть черновик?")},
            text={
                Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Text(summary(row.value))
                    for (detail in notes.getOrNull(rows.indexOf(row)).orEmpty()) Text(detail,fontSize=14.sp)
                    ShareHint(space.user?.let { "Профиль · "+it.login } ?: "Гостевой режим")
                    if (checkpoint.hasSavedDraft && current!=row.value)
                        Text("Сохраним текущий черновик на устройстве. К нему можно вернуться из этого окна.")
                    else Text("Откроем черновик для редактирования. Персонаж появится в списке только после завершения создания.")
                    if (row.fromArchive) ShareHint("После открытия защищённая копия будет удалена при следующей проверке профиля.")
                    else if (!row.fromBackup) ShareHint("Запись прежнего сайта не изменится.")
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
