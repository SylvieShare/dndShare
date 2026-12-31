package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

/** A single action slot per session, including events outside the recent SSE window. */
@Composable
internal fun ChronicleEvents(view:SessionView,rows:List<JsonObject>) {
    val space=LocalSpace.current
    val repo=space.sequences
    val id=view.session.uuid
    val pending=rememberRequest(repo,id) { listOfNotNull(repo.pending(view)) }
    val task=rememberAction()
    val replies=remember(repo,id) { mutableStateMapOf<Long,SpellSequence>() }
    val waiting=pending.value?.singleOrNull()
    fun run(job:suspend ()->SpellSequence) {
        task.run {
            try {
                val result=job()
                replies[result.id]=result.newer(replies[result.id])
            } catch (e:Problem) {
                if (e.status in listOf(400,409)) {
                    val events=space.sessions.events(id)["events"].arrayValue()
                    for (event in events) {
                        val updated=SpellSequence.read(event.objectValue()) ?: continue
                        replies[updated.id]=updated.newer(replies[updated.id])
                    }
                }
                throw e
            } finally { pending.retry() }
        }
    }
    if (waiting!=null) ShareSecondaryButton({ run { repo.retry(view,waiting) } },
        enabled=!task.busy && !pending.loading) { Text("Проверить шаг заклинания · №"+waiting.eventId) }
    if (pending.failure!=null) ShareTextButton(pending::retry) { Text("Проверить очередь хроники") }
    Feedback(task)
    val enabled=waiting==null && !pending.loading && pending.failure==null && !task.busy
    val ordinary=space.chronicle
    val durable=rememberRequest(ordinary,id) { listOfNotNull(ordinary.pending(view)) }
    val actions=rememberAction()
    val updates=remember(ordinary,id) { mutableStateMapOf<String,Pair<JsonObject?,JsonObject>>() }
    fun perform(job:suspend ()->JsonObject) {
        actions.run {
            try {
                val result=job()
                val eventId=result.text("id")
                updates[eventId]=rows.firstOrNull { it.text("id")==eventId } to result
            } finally { durable.retry() }
        }
    }
    val receipt=durable.value?.singleOrNull()
    if (receipt!=null) ShareSecondaryButton({ perform { ordinary.retry(view,receipt) } },
        enabled=!actions.busy && !durable.loading) { Text("Проверить результат · №"+receipt.eventId) }
    if (durable.failure!=null) ShareTextButton(durable::retry) { Text("Проверить действия мастера") }
    Feedback(actions)
    val ready=enabled && !actions.busy && receipt==null && !durable.loading && durable.failure==null
    var filter by remember(id,view.myRole,view.myCharUuid) { mutableStateOf(ChronicleFilter()) }
    val merged=rows.map { original -> updates[original.text("id")]?.takeIf { it.first==original }?.second ?: original }
    val index=remember(merged,view.myRole,view.myCharUuid) { ChronicleIndex(merged,view) }
    val lines=remember(index,filter) { index.lines(filter) }
    val state=rememberLazyListState()
    val keys=remember(lines) { lines.map { it.entry.id } }
    var expired by remember(filter) { mutableStateOf(false) }
    val atTop by remember(state) { derivedStateOf { !state.canScrollBackward } }
    KeepFeedPosition(state,keys,filter) { expired=true }
    val requested=linkArgument(LocalNav.current.current,"event")?.toLongOrNull()
    var located by remember(id,requested) { mutableStateOf(false) }
    LaunchedEffect(requested,keys) {
        if (requested!=null && !located) {
            val position=keys.indexOf(requested)
            if (position>=0) {
                state.requestScrollToItem(position)
                located=true
            }
        }
    }
    LaunchedEffect(atTop) { if (atTop) expired=false }
    val scope=rememberCoroutineScope()
    val transfers=remember(id) { mutableStateMapOf<Long,JsonObject>() }
    val tasks=remember(id) { mutableMapOf<Long,Action>() }
    val issues=LocalIssues.current
    LaunchedEffect(index) {
        val retained=index.rows.mapTo(mutableSetOf()) { it.id }
        tasks.keys.retainAll(retained)
        transfers.keys.retainAll(retained)
        replies.keys.retainAll(retained)
        updates.keys.retainAll(retained.map { it.toString() }.toSet())
    }
    Column(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=8.dp)) {
        ChronicleControls(index,filter,lines.size,if (atTop) null else ({ state.requestScrollToItem(0) })) {
            filter=it
            state.requestScrollToItem(0)
        }
        if (expired) ShareHint("Прежняя запись вышла за пределы последних 200 событий.")
        if (lines.isEmpty()) ShareHint(if (filter.size==0) "Событий пока нет." else "Нет событий с такими фильтрами.")
    }
    LazyColumn(Modifier.fillMaxSize(),state=state,contentPadding=PaddingValues(16.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp)) {
        items(lines,key={it.entry.id}) { line ->
            val event=line.entry.event
            val live=remember(event) { SpellSequence.read(event) }
            val cast=live?.newer(replies[live.id])
            Column(verticalArrangement=Arrangement.spacedBy(5.dp)) {
                if (line.startActor) ChronicleActor(line.entry)
                if (line.startEntity) line.entry.entity?.let { ChronicleSource(it,view.session.sourceVersionId) }
                ChronicleRow(view,line.entry,transfers,tasks.getOrPut(line.entry.id) { Action(scope,issues) }) {
                    if (cast!=null) key(cast.id,cast.revision) {
                        CastPanel(view,cast,repo,ready,::run)
                    } else EventActions(view,event,ready,::perform)
                }
            }
        }
    }
}

internal fun JsonObject.totalLabel():String {
    val all=get("parts").arrayValue().flatMap { part ->
        val row=part.objectValue()
        val rolls=row["rolls"].arrayValue().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        val kept=row["keptIndex"].number(-1)
        if (kept in rolls.indices && rolls.size>1) listOf(rolls.joinToString(" / ")+" (взят "+rolls[kept]+")")
        else rolls
    }
    return listOfNotNull(all.joinToString(" + ").takeIf { it.isNotBlank() }?.let { "Кости · $it" },
        text("total").takeIf { it.isNotBlank() }?.let { "Итог · $it" }).joinToString("   ")
}

@Composable
private fun CastPanel(
    view:SessionView,cast:SpellSequence,repo:SequenceCommands,enabled:Boolean,
    send:(suspend ()->SpellSequence)->Unit,
) {
    val master=repo.master(view,cast)
    val choice=cast.can(SequenceStep.Choose)
    val catalogue=LocalSpace.current.catalogue
    val types=rememberRequest(catalogue,choice) {
        if (choice) catalogue.dictionary(12).associateBy { it.id } else emptyMap()
    }
    var selecting by remember { mutableStateOf(false) }
    var impact by remember { mutableStateOf<Int?>(null) }
    var critical by remember { mutableStateOf(cast.critical) }
    var finish by remember { mutableStateOf(false) }
    HorizontalDivider(color=Share.colors.border)
    if (cast.count>1) ShareHint("Снаряд "+cast.projectile+" из "+cast.count)
    if (cast.limit!=null || cast.jumps>0) ShareHint("Перескоки · "+cast.jumps+(cast.limit?.let { " / $it" } ?: ""))
    for ((i,hit) in cast.hits.withIndex()) {
        val target=hit["target"].objectValue()
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(5.dp)) {
            Text(target.text("name").ifBlank { "Цель не выбрана" },fontWeight=FontWeight.Bold)
            (hit["attack"] as? JsonObject)?.let { ShareHint("Атака · "+it.totalLabel()) }
            if (hit.text("status")=="miss") Text("Промах")
            if (hit["critical"]==JsonPrimitive(true)) Text("Критическое попадание",color=Share.colors.highlight)
            (hit["result"] as? JsonObject)?.let { Text("Урон · "+it.totalLabel()) }
            val label=hit["damageType"].objectValue().text("label")
            if (label.isNotBlank()) Text(label,color=Share.colors.highlight)
            for (record in hit["impacts"].arrayValue().filterIsInstance<JsonObject>()) {
                ImpactCard(record)
            }
            if (master && cast.can(SequenceStep.Apply,i)) ShareSecondaryButton({ impact=i },enabled=enabled) {
                Text("Применить к цели")
            }
        }
    }
    if (choice) {
        SectionHeading("Тип урона",cast.choices.size)
        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            for (row in cast.choices) {
                val key=row["id"].referenceId() ?: continue
                val label=types.value?.get(key)?.value ?: "Тип №$key"
                ShareChip(false,{send { repo.submit(view,cast,SequenceStep.Choose,type=key) }},
                    enabled=enabled && (master || repo.author(cast))) { Text(row.text("value")+" · "+label) }
            }
        }
        if (types.failure!=null) ShareTextButton(types::retry) {Text("Загрузить названия типов")}
    }
    when {
        cast.finished -> ShareHint("Сотворение завершено")
        !master -> if (!choice) ShareHint("Цель и попадание подтверждает мастер.")
        else -> {
            if (cast.can(SequenceStep.Target)) ShareButton({ selecting=true },enabled=enabled) { Text("Выбрать цель") }
            if (cast.can(SequenceStep.Hit)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text("Критическое попадание",Modifier.weight(1f))
                    ShareSwitch(critical,{ critical=it },enabled=enabled)
                }
                ShareButton({send { repo.submit(view,cast,SequenceStep.Hit,critical=critical) }},enabled=enabled) {
                    Text("Попадание · бросить урон")
                }
                ShareSecondaryButton({send {repo.submit(view,cast,SequenceStep.Miss)}},enabled=enabled) { Text("Промах") }
            }
            if (cast.can(SequenceStep.Jump)) ShareSecondaryButton({send {repo.submit(view,cast,SequenceStep.Jump)}},
                enabled=enabled) { Text("Перескочить на…") }
            if (cast.can(SequenceStep.Projectile)) ShareSecondaryButton({send {repo.submit(view,cast,SequenceStep.Projectile)}},
                enabled=enabled) { Text("Следующий снаряд · "+(cast.projectile+1)+" / "+cast.count) }
            ShareTextButton({ finish=true },enabled=enabled) {Text("Завершить")}
        }
    }
    if (selecting && master) TargetPicker(view,cast,repo,enabled,{selecting=false}) { target,mode ->
        selecting=false
        send { repo.submit(view,cast,SequenceStep.Target,target=target,mode=mode) }
    }
    if (finish && master && !cast.finished) ShareDialog(onDismissRequest={finish=false},
        title={ShareHeading("Завершить сотворение?")},text={ShareHint("Новые цели и снаряды будут недоступны.")},
        confirmButton={ ShareButton({finish=false;send {repo.submit(view,cast,SequenceStep.Finish)}},enabled=enabled) {
            Text("Завершить")
        } },dismissButton={ShareTextButton({finish=false}) {Text("Отмена")}})
    impact?.takeIf { master && cast.can(SequenceStep.Apply,it) }?.let { i ->
        val hit=cast.hits[i]
        ShareDialog(onDismissRequest={impact=null},title={ShareHeading("Применить урон?")},text={
            Column {
                Text(hit["target"].objectValue().text("name"))
                Text(hit["result"].objectValue().totalLabel())
                ShareHint("Сервер учтёт защиты и временные хиты цели.")
            }
        },confirmButton={ShareButton({
            impact=null
            send { repo.submit(view,cast,SequenceStep.Apply,index=i) }
        },enabled=enabled) {Text("Применить")}},dismissButton={ShareTextButton({impact=null}) {Text("Отмена")}})
    }
}

@Composable
private fun TargetPicker(
    view:SessionView,cast:SpellSequence,repo:SequenceCommands,enabled:Boolean,
    close:()->Unit,select:(JsonObject,String)->Unit,
) {
    val options=rememberRequest(view.session.uuid,cast.id,cast.revision) {repo.targets(view,cast)}
    var target by remember { mutableStateOf<String?>(null) }
    var mode by remember { mutableStateOf("normal") }
    val selected=options.value?.singleOrNull { sequenceTargetKey(it)==target }
    ShareDialog(onDismissRequest=close,title={ ShareHeading("Цель заклинания") },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(9.dp)) {
            if (cast.distance.isNotBlank()) ShareHint(cast.distance)
            if (cast.needsRoll) FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                for ((value,name) in listOf("normal" to "Обычно","advantage" to "Преимущество","disadvantage" to "Помеха"))
                    ShareChip(mode==value,{ mode=value }) { Text(name) }
            }
            Loaded(options) { rows ->
                val armor=rememberTargetArmor(view,rows)
                if (rows.isEmpty()) ShareHint("Нет доступных целей.")
                for (row in rows) {
                    val key=sequenceTargetKey(row) ?: continue
                    val used=key in cast.used
                    ImpactTarget(row,target==key,if (used) "Уже выбрана" else "",armor,
                        onClick=if (used) null else ({ target=key }))
                }
            }
        }
    },confirmButton={ShareButton({if(selected!=null)select(selected,mode)},
        enabled=selected!=null && enabled && !options.loading && target !in cast.used) {
        Text(if(cast.needsRoll)"Выбрать и бросить" else "Выбрать цель")
    }},dismissButton={ShareTextButton(close){ Text("Отмена") }})
}
