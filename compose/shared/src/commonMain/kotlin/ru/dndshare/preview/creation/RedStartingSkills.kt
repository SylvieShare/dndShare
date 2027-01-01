package ru.dndshare.preview.creation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

/** Rank and purchase quantity share direct numeric entry, a stepper and bounds.
 * An empty input is temporary. Never remove a line just because the user cleared it to type. */
@Composable
internal fun WizardNumber(label:String,value:Int,range:IntRange,change:(Int)->Unit) {
    var blank by remember(value) { mutableStateOf(false) }
    fun set(next:Int) {
        blank=false
        if(next in range && next!=value) change(next)
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically) {
        Text(label)
        Row(verticalAlignment = Alignment.CenterVertically) {
            ShareTextButton({set(value-1)},Modifier.semantics { contentDescription="$label −1" },
                enabled=value>range.first) { Text("−") }
            ShareField(if(blank) "" else value.toString(),{ input ->
                if(input.isEmpty())blank=true else input.toIntOrNull()?.let(::set)
            },Modifier.width(if(range.last>99) 94.dp else 62.dp)
                .onFocusChanged { if(!it.hasFocus)blank=false }
                .semantics { contentDescription=label },singleLine=true,
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
            ShareTextButton({set(value+1)},Modifier.semantics { contentDescription="$label +1" },
                enabled=value<range.last) { Text("+") }
        }
    }
}

@Composable
internal fun RedStartingRank(core:RedCore,key:String,score:Int,rank:Int,minimum:Int,spent:Int,
                            fixed:Boolean,change:(Int)->Unit) {
    val stat=core.byKey[key]?.text("statKey").orEmpty()
    val remaining=(core.skillBudget-spent).coerceAtLeast(0)
    val limit=(rank+remaining/core.skillPrice(key)).coerceIn(minimum,core.maxSkill)
    if(!fixed) WizardNumber("Ранг",rank,minimum..limit,change)
    ShareValueRow("$stat $score + ранг $rank","База "+(score+rank))
    if(fixed)ShareSegmentMeter(Share.colors.highlight,rank,core.maxSkill)
    else Box(Modifier.fillMaxWidth().height(36.dp),contentAlignment=Alignment.Center) {
        ShareSegmentMeter(Share.colors.highlight,rank,core.maxSkill)
        Row(Modifier.fillMaxSize().selectableGroup()) {
            for(n in 1..core.maxSkill){
                val next=if(n==rank && rank>minimum) n-1 else n
                Box(Modifier.weight(1f).fillMaxHeight().semantics { contentDescription="Ранг $n" }
                    .selectable(n==rank,enabled=next in minimum..limit,role=Role.RadioButton) { change(next) })
            }
        }
    }
}

@Composable
internal fun RedSpecializations(core:RedCore,draft:RedDraft,scores:Map<String,Int>,spent:Int,change:(RedDraft)->Unit) {
    if(draft.method=="streetrat")return
    val options=remember(core,draft.method,draft.role){core.specialtyOptions(draft)}
    if(options.isEmpty())return
    var adding by rememberSaveable(draft.method,draft.role) { mutableStateOf(false) }
    var selected by rememberSaveable(draft.method,draft.role) { mutableStateOf("language") }
    var name by rememberSaveable(draft.method,draft.role) { mutableStateOf("") }
    fun score(key:String)=scores[core.byKey[key]?.text("statKey")] ?: 0
    ShareSection("Родной язык и специализации") {
        ShareTile(Modifier.fillMaxWidth(),color=Share.colors.raised,gap=4.dp) {
            Text("Язык · "+draft.language)
            ShareHint("Первые $nativeLanguageGrant ранга бесплатно")
            RedStartingRank(core,"language",score("language"),draft.nativeRank,nativeLanguageGrant,spent,false) {
                change(draft.copy(nativeRank=it))
            }
        }
        for (extra in draft.extraSkills) key(extra.uid) {
            val ref=core.byKey[extra.key]
            val cost=core.skillPrice(extra.key)
            ShareTile(Modifier.fillMaxWidth(),color=Share.colors.raised,gap=4.dp) {
                Text((ref?.text("name") ?: extra.key)+if(cost>1)" · ×$cost" else "")
                ShareLabeledField(extra.name,{ value ->
                    change(draft.copy(extraSkills=draft.extraSkills.map { if(it.uid==extra.uid)it.copy(name=value) else it }))
                },"Специализация")
                RedStartingRank(core,extra.key,score(extra.key),extra.rank,0,spent,false) { value ->
                    change(draft.copy(extraSkills=draft.extraSkills.map { if(it.uid==extra.uid)it.copy(rank=value) else it }))
                }
                ShareTextButton({change(draft.copy(extraSkills=draft.extraSkills.filterNot { it.uid==extra.uid }))}) {
                    Text("Убрать специализацию")
                }
            }
        }
        if(!adding) ShareSecondaryButton({ adding=true },Modifier.fillMaxWidth()) { Text("Добавить специализацию") }
        else {
            val skill=options.firstOrNull { it.text("key")==selected } ?: options.first()
            val code=skill.text("key")
            ChooseRow("Навык",options.map { it.text("key") to it.text("name") },listOf(code)) { selected=it }
            ShareLabeledField(name,{name=it},"Название специализации")
            val proposed=remember(draft,code,name) {
                if(name.isBlank())null else try { core.addSpecialization(draft,code,name) }
                catch (_:IllegalArgumentException){ null }
            }
            if(name.isNotBlank() && proposed==null)ShareHint("Проверьте название и уже добавленные специализации.")
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
                ShareTextButton({adding=false;name=""}) { Text("Отмена") }
                ShareButton({change(requireNotNull(proposed));name="";adding=false},enabled=proposed!=null) { Text("Добавить") }
            }
        }
    }
}
