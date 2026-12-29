package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal class ManualNpcDraft(
    val previous:JsonObject?,val scene:Boolean,val stats:Request<List<String>>?,
) {
    private val source=previous.objectValue()
    var name by mutableStateOf(source.text("name"))
    var description by mutableStateOf(source.text("description"))
    var armor by mutableStateOf(source.text("ac"))
    var head by mutableStateOf(source.text("headSP"))
    var hp by mutableStateOf(source.text("hp"))
    var maximum by mutableStateOf(if (scene) source.text("hpMax") else "10")
    val limit=if (scene) 9999 else 1_000_000
    val scores=mutableStateMapOf<String,String>()
    fun score(key:String)=scores[key] ?: source["redStats"].objectValue().text(key).ifBlank { "6" }
    private val current get()=hp.toIntOrNull() ?: 0
    private val cap get()=maximum.toIntOrNull() ?: current
    val valid get()=name.isNotBlank() && current<=cap && (scene || cap>0) &&
        (stats==null || stats.value?.let { keys -> keys.isNotEmpty() && keys.all { score(it).toIntOrNull() in 0..20 } }==true)

    fun values()=buildJsonObject {
        require(valid)
        put("name",name.trim());put("hp",current);put("hpMax",cap)
        if (armor.isNotEmpty() || stats!=null) put("ac",armor.toIntOrNull() ?: 0)
        put("description",description.trim())
        stats?.value?.let { keys ->
            put("headSP",head.toIntOrNull() ?: 0)
            put("redStats",JsonObject(source["redStats"].objectValue()+keys.associateWith { JsonPrimitive(score(it).toInt()) }))
        }
    }

    fun sceneEntry(count:Int):JsonObject {
        val fields=values()
        val entry=simpleCreature(name,fields["ac"].number(),current,cap,count,description,previous)
        return JsonObject(entry+fields)
    }
}

@Composable
internal fun rememberManualNpc(session:Campaign,previous:JsonObject?=null,scene:Boolean=false):ManualNpcDraft {
    val stats=if (session.systemName=="Cyberpunk") rememberRequest(session.uuid) { redCore().stats.map { it.text("key") } } else null
    return remember(session.uuid,previous,scene,stats) { ManualNpcDraft(previous,scene,stats) }
}

@Composable
private fun NumberField(label:String,value:String,max:Int,modifier:Modifier,change:(String)->Unit) {
    ShareField(value,{ input ->
        if (input.isEmpty() || input.all(Char::isDigit) && input.length<=max.toString().length && input.toIntOrNull() in 0..max)
            change(input)
    },modifier,singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),label={ Text(label) })
}

@Composable
internal fun ManualNpcFields(draft:ManualNpcDraft) = with(draft) {
    ShareField(name,{ name=it.take(if (scene) 200 else 160) },Modifier.fillMaxWidth(),singleLine=true,label={ Text("Имя") })
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        NumberField("Хиты",hp,limit,Modifier.weight(1f)) {
            hp=it
            if ((it.toIntOrNull() ?: 0)>(maximum.toIntOrNull() ?: 0)) maximum=it
        }
        NumberField("Максимум",maximum,limit,Modifier.weight(1f)) { maximum=it }
    }
    if ((hp.toIntOrNull() ?: 0)>(maximum.toIntOrNull() ?: limit)) ShareHint("Максимум ниже текущих хитов")
    if (stats==null) NumberField("Класс доспеха",armor,99,Modifier.fillMaxWidth()) { armor=it }
    else {
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            NumberField("SP тела",armor,99,Modifier.weight(1f)) { armor=it }
            NumberField("SP головы",head,30,Modifier.weight(1f)) { head=it }
        }
        Loaded(stats) { keys ->
            Kicker("Характеристики")
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columns=if (maxWidth>=420.dp) 5 else 3
                Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    for (group in keys.chunked(columns)) Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        for (key in group) NumberField(key,score(key),20,Modifier.weight(1f)) { scores[key]=it }
                        repeat(columns-group.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
    ShareField(description,{ description=it.take(2000) },Modifier.fillMaxWidth(),minLines=2,label={ Text("Описание") })
}

@Composable
internal fun ManualNpcDetails(row:JsonObject,close:()->Unit) {
    val fields=row["override"].objectValue()
    val stats=fields["redStats"] as? JsonObject
    FormDialog(onDismissRequest=close,scrollable=true,title={
        ShareHeading(fields.text("name").ifBlank { "Существо" })
    },text={
        Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            EncounterHealthBar(row,null)
            if (stats!=null) {
                val armor=fields["redArmor"].objectValue()
                ShareValueRow("SP тела",armor["body"].number().toString())
                ShareValueRow("SP головы",armor["head"].number().toString())
                val names=rememberRequest(Unit) { redCore().stats.associate { it.text("key") to it.text("name") } }
                for (key in stats.keys) ShareValueRow(names.value?.get(key) ?: key,stats.text(key))
            } else if (fields["ac"]!=null) ShareValueRow("Базовый класс доспеха",fields.text("ac"))
            if (fields.text("description").isNotBlank()) Text(fields.text("description"))
        }
    },confirmButton={ ShareTextButton(close) { Text("Закрыть") } })
}
