package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun RedSkillEditor(actor: RedPlay,editor: SheetEditor,ref: JsonObject,initial: JsonObject?,close: () -> Unit) {
    val key = ref.text("key")
    val uid = initial?.text("uid")?.takeIf { it.isNotBlank() }
    val special = ref.text("specializationKind").isNotBlank()
    var name by remember { mutableStateOf(initial?.text("specialization").orEmpty()) }
    var rank by remember { mutableIntStateOf(initial?.get("rank").number()) }
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    var buy by remember { mutableStateOf(false) }
    val current = if (adding) null else uid
    val purchase = if (initial!=null && current!=null && initial["rank"].number() in 0..9) actor.cost(initial,false) else null
    val duplicate = actor.skills.any {
        it.text("key")==key && it.text("uid")!=current && it.text("specialization").equals(name.trim(),true)
    }
    ShareDialog(onDismissRequest=close,title={ ShareHeading(ref.text("name")) },
        text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if (special) {
                    if (uid!=null && !adding) ShareTextButton({ adding=true;name="";rank=0 }) { Text("Новая специализация") }
                    ShareLabeledField(name,{ name=it.take(100) },"Специализация")
                    if (duplicate) ShareHint("Такая специализация уже есть.")
                }
                Counter("Ранг",rank,0..10) { rank=it }
                ShareHint("Исправление ранга вручную не расходует IP.")
                if (purchase!=null && initial!=null && current!=null) {
                    HorizontalDivider(color=Share.colors.border)
                    ShareHint("Доступно · " + actor.ip + " IP")
                    ShareSecondaryButton({
                        if (buy) editor.checked(close) { actor.advance(current,false) } else buy=true
                    },enabled=editor.enabled && actor.ip>=purchase && rank==initial["rank"].number() &&
                        name==initial.text("specialization")) {
                        Text((if (buy) "Подтвердить" else "Повысить ранг") + " · $purchase IP")
                    }
                }
                if (current!=null) ShareTextButton({
                    if (removing) editor.checked(close) { actor.forget(current) } else removing=true
                },enabled=editor.enabled) { Text(if(removing) "Подтвердить удаление" else "Убрать навык",color=Share.colors.danger) }
            }
        },
        confirmButton={ ShareButton({ editor.checked(close) { actor.skill(key,current,rank,name) } },
            enabled=editor.enabled && !duplicate && (!special || name.isNotBlank())) { Text("Сохранить") } },
        dismissButton={ ShareTextButton(close,enabled=editor.enabled) { Text("Назад") } })
}

@Composable
internal fun RedProgress(actor:RedPlay,editor:SheetEditor,allowed:Boolean,roll:(JsonObject)->Unit) {
    var points by remember(actor.ip) { mutableStateOf(actor.ip.toString()) }
    val roles = actor.core.roles.associateBy { it.text("key") }
    val available = roles.filterKeys { key -> actor.roles.none { it.text("key")==key } }
    var purchase by remember { mutableStateOf<Pair<String,String>?>(null) }
    ShareTile(Modifier.fillMaxWidth()) {
        ShareHeading("Развитие")
        if (editor.owner) {
            ShareLabeledField(points,{ points=it.filter(Char::isDigit).take(9) },"Доступно IP")
            if (points.toIntOrNull()!=actor.ip) ShareButton({ editor.edit { actor.changeIp(points.toInt()) } },
                enabled=editor.enabled && points.toIntOrNull() in 0..100000000) { Text("Сохранить IP") }
        } else ShareValueRow("Доступно IP",actor.ip.toString())
        ShareValueRow("Потрачено IP",actor.progress["ipSpent"].number().toString())
        if (editor.enabled) {
            Counter("Репутация",actor.progress["reputation"].number(),0..10) {
                val updates = JsonObject(actor.progress+("reputation" to JsonPrimitive(it)))
                editor.set(listOf("progression"),updates)
            }
        } else ShareValueRow("Репутация",actor.progress["reputation"].number().toString())
        ShareHint("Повышение ранга навыков доступно во вкладке «Навыки».")
    }
    if (editor.owner && available.isNotEmpty()) {
        val unlocked = actor.roles.isEmpty() || actor.roles.last()["rank"].number()>=4
        if (!unlocked) ShareHint("Для новой роли нужен ранг 4 последней роли.")
        else ChooseRow("Новая роль · 60 IP",available.map { it.key to it.value.text("name") },emptyList()) {
            purchase="new" to it
        }
    }
    for (row in actor.roles) key(row.text("uid")) {
        val type = row.text("key")
        val role = roles[type]
        val rank = row["rank"].number()
        val uid = row.text("uid")
        val choices = row["choices"].objectValue()
        val costs = roleCosts(type)
        val pointsLeft = (if (type=="tech") rank*2 else rank) - costs.entries.sumOf { (key,cost) -> choices[key].number()*cost }
        ShareTile(Modifier.fillMaxWidth()) {
            ShareValueRow(role?.text("name") ?: type,"Ранг $rank",filled=true)
            role?.let { ShareHint(it.text("description")) }
            if (editor.owner && rank in 0..9) {
                val cost = actor.cost(row,true)
                ShareSecondaryButton({ purchase="advance" to uid },enabled=editor.enabled && actor.ip>=cost) {
                    Text("Повысить ранг · $cost IP")
                }
            }
            if (costs.isNotEmpty()) ShareHint("Свободных очков роли · $pointsLeft")
            for ((key,cost) in costs) {
                val value = choices[key].number()
                val cap = when { key=="fumbleRecovery" -> 1;type=="medtech" -> 5;else -> rank }
                val maximum = (value+pointsLeft/cost).coerceIn(0,cap)
                val label = redRoleLabels.getValue(key) + if (cost>1) " · ×$cost" else ""
                if (editor.enabled) Counter(label,value,0..maximum) { editor.edit { actor.assign(uid,key,it) } }
                else ShareValueRow(label,value.toString())
            }
            RoleTools(actor,editor,row,role,allowed,roll)
        }
    }
    if (actor.progress["transactions"].arrayValue().isNotEmpty()) {
        Kicker("История развития")
        for (entry in actor.progress["transactions"].arrayValue().asReversed().take(15)) {
            val row=entry.objectValue()
            ShareValueRow(roles[row.text("name")]?.text("name") ?: row.text("name"),row.text("cost")+" IP")
        }
    }
    purchase?.let { (kind,key) ->
        val fresh = kind=="new"
        val current = actor.roles.firstOrNull { it.text("uid")==key }
        val name = roles[if (fresh) key else current?.text("key")]?.text("name").orEmpty()
        val cost = if (fresh) 60 else current?.takeIf { it["rank"].number()<10 }?.let { actor.cost(it,true) }
        ShareDialog(onDismissRequest={ purchase=null },title={ ShareHeading(name) },
            text={ Text(if (cost==null || cost>actor.ip) "Недостаточно IP или ранг уже изменился."
                else "Будет потрачено $cost IP. Останется " + (actor.ip-cost) + " IP.") },
            confirmButton={ ShareButton({ editor.checked({ purchase=null }) {
                if (fresh) actor.startRole(key) else actor.advance(key,true)
            } },enabled=editor.enabled && cost!=null && actor.ip>=cost) { Text("Подтвердить") } },
            dismissButton={ ShareTextButton({ purchase=null }) { Text("Назад") } })
    }
}
