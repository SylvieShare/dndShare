package ru.dndshare.preview.catalogue

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.dndshare.client.character.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

/** A practice roll has no character, session, persistence or delivery queue. */
internal fun practiceD20(mode: String, faces: List<Int>, attack: Boolean = false): SheetRollResult {
    val title = when {
        attack -> "Учебная атака коротким луком"
        mode == "advantage" -> "Учебная проверка с преимуществом"
        mode == "disadvantage" -> "Учебная проверка с помехой"
        else -> "Учебная проверка Скрытности"
    }
    val request = SheetRollRequest(title,kind=if (attack) "attack" else "skill_check",bonus=5)
    return resolvePreparedD20(PreparedD20Roll(request,mode,request.bonus,emptyList(),0,emptyList()),faces)
}

internal class BowExample(natural: Int) {
    val attack = practiceD20("normal",listOf(natural),attack=true)
    val armor = 14
    val critical = natural == 20
    val hit = natural != 1 && (critical || attack.total >= armor)
    val formula = if (critical) "2d6+3" else "1d6+3"

    fun damage(dice: List<Int>): DiceResult {
        require(hit && dice.size == if (critical) 2 else 1)
        val faces = dice.iterator()
        return rollDice(formula) { faces.next() }
    }
}

private fun NoticeCenter.practice(result: SheetRollResult, attack: Boolean = false) {
    post(AppNotice(result.title,"",result.total.toString(),parts=result.displayParts(),
        outcome=if (attack) sheetOutcome(result,20) else null))
}

@Composable
private fun PracticeDice(roll: SheetRollResult, size: Int) {
    val kept = roll.rolls.indexOf(roll.selected)
    Row(horizontalArrangement=Arrangement.spacedBy(3.dp)) {
        roll.rolls.forEachIndexed { index,face ->
            SystemDie(20,size.dp,face,modifier=Modifier.alpha(if (index==kept) 1f else .32f))
        }
    }
}

@Composable
internal fun CheckExample() {
    val notices = LocalNotices.current
    var mode by rememberSaveable { mutableIntStateOf(1) }
    var first by rememberSaveable { mutableIntStateOf(12) }
    var second by rememberSaveable { mutableIntStateOf(17) }
    val key = listOf("disadvantage","normal","advantage")[mode]
    val roll = remember(mode,first,second) {
        practiceD20(key,if (mode==1) listOf(first) else listOf(first,second))
    }
    Kicker("Проверка Скрытности · Лира")
    ScrollTabs(listOf("Помеха","Обычно","Преимущество"),mode) {
        if (mode!=it) {
            mode=it
            first=12
            second=if (it==0) 7 else 17
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val tight=maxWidth<390.dp
        val die=if (tight) 36 else 54
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,
            verticalAlignment=Alignment.CenterVertically) {
            PracticeDice(roll,die)
            FormulaOperator("+",tight)
            DiceExpression("3",compact=tight)
            FormulaOperator("+",tight)
            DiceExpression("2",compact=tight)
            FormulaOperator("=",tight)
            Text(roll.total.toString(),color=Share.colors.highlight,fontWeight=FontWeight.Bold,
                fontSize=if (tight) 24.sp else 32.sp)
        }
    }
    ShareHint("Ловкость 16 даёт +3, владение навыком добавляет +2.")
    if (mode!=1) Text("Берём " + (if (mode==0) "меньший" else "больший") +
        " результат (" + roll.selected + "). Кубики не складываются.")
    ShareButton({
        val faces = rollDice(if(mode==1) "1d20" else "2d20").dice
        first=faces.first()
        second=faces.last()
        notices.practice(practiceD20(key,faces))
    }) { Text("Бросить пример") }
}

@Composable
internal fun AttackExample() {
    val notices=LocalNotices.current
    var natural by rememberSaveable { mutableIntStateOf(10) }
    var damage by rememberSaveable { mutableStateOf<IntArray?>(null) }
    val bow=remember(natural) { BowExample(natural) }
    val hit=bow.hit
    val result=damage?.let { bow.damage(it.toList()) }
    Kicker("Короткий лук Лиры · КД цели " + bow.armor)
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        PracticeDice(bow.attack,46)
        FormulaOperator("+")
        DiceExpression("5")
        ReadingArrow()
        Column(Modifier.weight(1f)) {
            ShareHeading(bow.attack.total.toString() + (if (hit) " ≥ " else " < ") + bow.armor)
            Text(when {
                bow.critical -> "Критическое попадание"
                hit -> "Попадание"
                else -> "Промах"
            },color=if(hit) Share.colors.success else Share.colors.warning)
        }
    }
    Row(Modifier.fillMaxWidth().alpha(if(hit) 1f else .5f),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        if (result==null) DiceExpression(bow.formula) else {
            for (face in result.dice) SystemDie(6,37.dp,face)
            FormulaOperator("+")
            DiceExpression("3")
            FormulaOperator("=")
            ShareHeading(result.total.toString())
        }
        ShareHint(if(hit) "Урон" else "Урона нет")
    }
    ShareHint(when {
        bow.critical -> "Натуральная 20. Удваиваем кости урона, а бонус прибавляем один раз."
        hit -> "Итог достиг КД цели. Теперь можно бросить урон."
        else -> "Итог ниже КД цели. Урон не бросается."
    })
    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        ShareButton({
            natural=rollDice("1d20").total
            damage=null
            notices.practice(BowExample(natural).attack,attack=true)
        }) { Text("Бросить атаку") }
        ShareSecondaryButton({
            val rolled=rollDice(bow.formula)
            damage=rolled.dice.toIntArray()
            notices.post(AppNotice("Учебный урон короткого лука","",rolled.total.toString(),parts=rolled.parts))
        },enabled=hit) { Text("Бросить урон") }
    }
}
