package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.RedHit
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun RedNpcCalculator(desk:EncounterSession,row:JsonObject,hp:HealthPools,enabled:Boolean,heal:(Int)->Unit) {
    var hit by remember(row.text("uid")) { mutableStateOf(RedHit()) }
    var expanded by remember(row.text("uid")) { mutableStateOf(false) }
    val fields=row["override"].objectValue()
    val armor=fields["redArmor"].objectValue()
    val sp=armor[hit.location].number().coerceAtLeast(0)
    val modeled=fields["redStats"].objectValue().isNotEmpty()
    if (modeled) {
        val summary=buildList {
            add(if (hit.location=="body") "Тело" else "Голова ×2")
            if (hit.critical) add("Критический")
            if (hit.nonlethal) add("Оглушение")
        }.joinToString(" · ")
        ShareValueRow(summary,"${hit.protection(sp)} SP",filled=true,onClick={expanded=!expanded},trailing={
            Icon(painterResource(Res.drawable.lucide_chevron_right),
                if (expanded) "Свернуть параметры" else "Параметры урона",Modifier.size(18.dp).rotate(if (expanded) -90f else 90f))
        })
        if (expanded) RedHitControls(hit,sp,2) { hit=it }
        else ShareHint("До брони · SP тела ${armor["body"].number()} · головы ${armor["head"].number()}")
    } else ShareHint("У существа нет характеристик RED. Расчёт урона доступен на сервере.")
    SheetCalculator(enabled,100000L) { value,clear ->
        val amount=value?.toInt()?.takeIf { it>0 }
        val preview=if (modeled && amount!=null) hit.preview(amount,hp.current,sp) else null
        val healing=hp.project(HealthOperation.Heal,amount ?: 0)
        CalculatorAction("Урон",Share.colors.danger,preview?.let {
            "→ ${it.remaining} HP · ${(sp-it.wear).coerceAtLeast(0)} SP"
        },enabled && amount!=null) {
            desk.damageNpc(row,requireNotNull(amount),if (modeled) hit.packet() else null)
            clear()
        }
        CalculatorAction("Лечение",Share.colors.success,healing?.let { "→ ${it.current} HP" },enabled && healing!=null) {
            heal(requireNotNull(amount))
            clear()
        }
    }
}
