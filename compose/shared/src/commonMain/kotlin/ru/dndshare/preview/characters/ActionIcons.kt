package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.text
import ru.dndshare.resources.*
import ru.sylvieshare.ui.Share

@Composable
internal fun actionTiming(kind: String) = when (kind) {
    "action" -> Res.drawable.lucide_swords to Share.colors.highlight
    "bonus_action" -> Res.drawable.lucide_zap to Share.colors.info
    "reaction" -> Res.drawable.lucide_rotate_ccw to Share.colors.warning
    "free" -> Res.drawable.lucide_wind to Share.colors.success
    "special" -> Res.drawable.lucide_sparkles to Share.colors.highlight
    else -> Res.drawable.lucide_clock_3 to Share.colors.secondary
}

internal fun restIcon(kind: String) = when (kind) {
    "short" -> Res.drawable.lucide_coffee
    "long" -> Res.drawable.lucide_moon
    "dawn" -> Res.drawable.lucide_sunrise
    else -> error("Неизвестный тип отдыха")
}

private data class RecoveryMark(val kind: String, val label: String, val amount: String = "")

private fun recoveryMarks(rule: JsonObject, policy: PoolRecovery?, level: Int): List<RecoveryMark> = buildList {
    fun flag(key: String) = rule[key] == JsonPrimitive(true)
    val short = policy?.fullShort ?: (flag("short_rest") || flag("rollback_short_rest"))
    val partial = rule["short_rest_recovery"].number()
    if (short) add(RecoveryMark("short", "Короткий отдых"))
    else if (partial > 0 && level >= rule["short_rest_recovery_level"].number()) {
        add(RecoveryMark("short", "Короткий отдых", "+$partial"))
    }
    // A long rest also restores short-rest pools. Show the moon only for an explicit long-rest rule.
    if (flag("long_rest") || flag("rollback_long_rest") || (!short && policy?.fullLong == true)) {
        add(RecoveryMark("long", "Длинный отдых"))
    }
    val dawn = rule["dawn_recovery"].objectValue()
    when (dawn.text("mode")) {
        "roll" -> add(RecoveryMark("dawn", "Рассвет", "+" + dawn.text("formula")))
        "full" -> add(RecoveryMark("dawn", "Рассвет"))
    }
}

@Composable
internal fun RecoveryIcons(derived: DndDerivedValues, pools: List<ResourceControl>, fallback: JsonObject? = null) {
    val marks = if (pools.isEmpty() && fallback != null) {
        recoveryMarks(fallback, null, ownerLevel(fallback, derived.sheet))
    } else pools.flatMap { pool ->
        recoveryMarks(pool.rule, derived.metrics.rest.pools[pool.key], pool.ownerLevel)
    }.distinct()
    for (mark in marks) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Icon(painterResource(restIcon(mark.kind)), mark.label, Modifier.size(16.dp), Share.colors.secondary)
            if (mark.amount.isNotBlank()) Text(mark.amount, fontSize = 12.sp, color = Share.colors.secondary)
        }
    }
}
