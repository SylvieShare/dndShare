package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.statTitles
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

/** Only an explicit click may share this local result, and only with the
 * selected party. The request keeps the cast active at the instant of rolling. */
internal fun formulaCard(request:SheetRollRequest,roll:SheetRollResult,held:JsonObject?=null):ResultCard {
    val event=spellConcentrationData(request,request.eventData,held)
    return ResultCard(roll,null,formula=request.copy(eventData=event),actionId=Uuid.random().toString())
}

internal class FormulaSharing(
    val actor:String,private val repo:FormulaEvents,val action:Action,private val notices:NoticeCenter,
) {
    var waiting by mutableStateOf<PendingFormula?>(null)
        private set
    var loading by mutableStateOf(true)
        private set
    // Older result cards remain reachable through the notification stack.
    private val receipts=mutableStateMapOf<String,String>()
    fun receipt(id:String)=receipts[id]
    suspend fun refresh() {
        try { waiting=repo.pending(actor) }
        finally { loading=false }
    }
    fun share(card:ResultCard,session:CharacterSession) {
        if (shared(card) || action.busy || loading || waiting!=null) return
        action.run {
            try {
                repo.publish(actor,session,requireNotNull(card.formula),card.roll,card.actionId)
                receipts[card.actionId]=session.name
            } finally { refresh() }
        }
    }
    fun announce(item:SaveAnnouncement,session:CharacterSession) {
        if (receipt(item.id)!=null || action.busy || loading || waiting!=null) return
        action.run {
            try {
                repo.announce(actor,session,item.notice,item.id)
                receipts[item.id]=session.name
            } finally { refresh() }
        }
    }
    fun retry(expected:PendingFormula) {
        if (waiting!=expected || action.busy) return
        action.run {
            try {
                repo.retry(actor,expected)
                receipts[expected.actionId]=expected.session.name
                notices.post(AppNotice("Запись подтверждена · "+expected.session.name,
                    listOf(expected.title,expected.total).filter { it.isNotBlank() }.joinToString(" · ")))
            } catch (failure:Problem) {
                // A terminal rejection removes the retry panel and its inline feedback.
                // The original request may still have reached the master before access changed.
                refresh()
                if (waiting==expected) throw failure
                val title=when (failure.status) {
                    403 -> "Нет доступа к хронике"
                    404 -> "Хроника недоступна"
                    else -> "Не удалось подтвердить запись"
                }
                notices.post(AppNotice(title+" · "+expected.session.name,
                    expected.title+". Уточните у мастера, есть ли запись в хронике.",duration=9000))
                return@run
            }
            refresh()
        }
    }
    fun shared(card:ResultCard)=receipt(card.actionId)!=null
}

@Composable
internal fun rememberFormulaSharing(id:String,owner:Boolean):FormulaSharing? {
    if (!owner) return null
    val space=LocalSpace.current
    val action=rememberAction()
    val notices=LocalNotices.current
    val state=remember(space,id,action,notices) { FormulaSharing(id,space.formulaEvents,action,notices) }
    LaunchedEffect(state) {
        try { state.refresh() } catch (e:Exception) { action.error=e.explanation() }
    }
    return state
}

@Composable
internal fun PendingFormulaNotice(state:FormulaSharing) {
    val event=state.waiting ?: return
    Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        ShareHint("Нет подтверждения записи в хронике · "+event.session.name)
        Text(listOf(event.title,event.total).filter { it.isNotBlank() }.joinToString(" · "))
        ShareSecondaryButton({ state.retry(event) },enabled=!state.action.busy) { Text("Проверить отправку") }
        Feedback(state.action)
    }
}

@Composable
internal fun ShareFormula(
    state:FormulaSharing,card:ResultCard,sessions:List<CharacterSession>,session:CharacterSession?,select:(String)->Unit,
) {
    LaunchedEffect(card.actionId) { if (state.waiting==null) state.action.error=null }
    when {
        state.shared(card) -> ShareHint("Записано в хронику · "+state.receipt(card.actionId).orEmpty())
        state.waiting!=null -> PendingFormulaNotice(state)
        session==null && sessions.isNotEmpty() -> {
            ShareHint("Прежняя сессия недоступна. Выберите хронику для отправки.")
            ChooseRow("Сессия",sessions.map { it.uuid to it.name },emptyList(),select)
        }
        session!=null -> {
            if (sessions.size>1) ChooseRow("Сессия",sessions.map { it.uuid to it.name },
                listOf(session.uuid),select)
            ShareHint("Бросок на устройстве. После отправки результат появится в хронике «"+session.name+"».")
            ShareSecondaryButton({ state.share(card,session) },enabled=!state.loading && !state.action.busy) {
                Text("Отправить в хронику")
            }
            Feedback(state.action)
        }
    }
}

internal class SaveAnnouncement(val notice:SpellSaveNotice,val id:String=Uuid.random().toString())

@Composable
internal fun SpellSaveDialog(
    item:SaveAnnouncement,sharing:FormulaSharing,sessions:Request<List<CharacterSession>>,
    session:CharacterSession?,select:(String)->Unit,close:()->Unit,
) {
    val event=item.notice
    val action=sharing.action
    val ready=sharing.receipt(item.id)!=null
    LaunchedEffect(item) { if (!action.busy) action.error=null }
    ShareDialog(onDismissRequest={ if (!action.busy) close() },
        title={ ShareHeading(event.title) },
        text={ Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(statTitles.getOrNull(event.ability-1).orEmpty()+" · Сл "+event.dc)
            event.save.text("condition").takeIf { it.isNotBlank() }?.let { Text(it) }
            when {
                ready -> ShareHint("Запрос передан в хронику · "+sharing.receipt(item.id).orEmpty())
                sharing.waiting!=null -> PendingFormulaNotice(sharing)
                else -> {
                    ShareHint("Мастер увидит запрос в хронике. Заклинание не израсходует ячейку.")
                    Loaded(sessions) { choices ->
                        if (choices.isEmpty()) ShareHint("Нет доступной партии.")
                        else if (choices.size==1 && session!=null) Text(choices.first().name)
                        else ChooseRow("Сессия",choices.map { it.uuid to it.name },listOfNotNull(session?.uuid),select)
                    }
                    Feedback(action)
                }
            }
        } },
        confirmButton={
            if (ready || session==null || sharing.waiting!=null)
                ShareTextButton(close,enabled=!action.busy) { Text("Закрыть") }
            else ShareButton({ sharing.announce(item,session) },enabled=!sharing.loading && !sessions.loading,
                busy=action.busy) { Text("Объявить") }
        },
        dismissButton={ if (!ready && session!=null && sharing.waiting==null)
            ShareTextButton(close,enabled=!action.busy) { Text("Отмена") } })
}


/** The description renderer knows neither the active character nor the party.
 * Only the owning sheet can supply the action that opens chronicle controls. */
internal class SheetDescriptionRolls(
    private val rolls:RollPanelState,private val derived:DndDerivedValues,
    private val sharing:FormulaSharing,private val sessions:Request<List<CharacterSession>>,
    private val linkedSession:String?,
):DescriptionRollHandler {
    override fun roll(request:SheetRollRequest,overlay:DescriptionOverlay?) {
        val card=formulaCard(request,rollSheet(request,derived))
        if (overlay==null) rolls.result=card
        else overlay.show(card.roll) { dismiss ->
            val options=sessions.value.orEmpty()
            val selected=options.selectedSession(rolls.chosen ?: linkedSession)
            fun close() { if (!sharing.action.busy) dismiss() }
            ShareDialog(onDismissRequest=::close,title={ ShareHeading(card.roll.title) },text={
                Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    RollDetailsFields(card)
                    ShareFormula(sharing,card,options,selected) { rolls.chosen=it }
                }
            },confirmButton={ ShareButton(::close,enabled=!sharing.action.busy) { Text("Готово") } })
        }
    }
}
