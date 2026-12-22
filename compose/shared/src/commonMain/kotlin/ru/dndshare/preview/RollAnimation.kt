package ru.dndshare.preview

import androidx.compose.animation.core.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.text
import kotlin.math.PI
import kotlin.math.cos

// The web client uses these same absolute frame times. The receipt is never modified.
private val faceTimes = intArrayOf(40, 85, 145, 220, 310, 420, 560)
private val bounce = CubicBezierEasing(.22f, .78f, .2f, 1f)

internal data class RollFrame(val parts: List<JsonObject>, val total: String, val settled: Boolean)

internal fun d20Parts(faces: List<Int>, selected: Int?, bonus: Int): List<JsonObject> = buildList {
    val kept = selected?.let { faces.indexOf(it) } ?: -1
    add(buildJsonObject {
        put("kind", "dice")
        put("sides", 20)
        put("rolls", JsonArray(faces.map(::JsonPrimitive)))
        if (kept >= 0) put("dropped", JsonArray(faces.indices.filter { it != kept }.map(::JsonPrimitive)))
    })
    if (bonus != 0) add(buildJsonObject {
        put("kind", "flat")
        put("sign", if (bonus < 0) "-" else "+")
        put("value", kotlin.math.abs(bonus))
    })
}

internal fun SheetRollResult.displayParts(): List<JsonObject> =
    if (parts.isNotEmpty() || rolls.isEmpty()) parts else d20Parts(rolls, selected, bonus)

internal fun sheetOutcome(roll: SheetRollResult, threshold: Int): String? {
    val natural = roll.selected ?: return null
    return when {
        natural >= threshold.coerceIn(2, 20) -> "Крит"
        natural == 1 && roll.adjustments.isEmpty() -> "Провал"
        else -> null
    }
}

private fun spinningFace(actual: Int, sides: Int, step: Int, slot: Int): Int {
    if (sides <= 1) return actual
    if (step == 6) return if (actual > 1) actual - 1 else 2
    // Cycle over legal faces except the final one, independently of the game RNG.
    val stride = when (sides) {
        4, 6 -> 2
        8, 10, 12 -> 5
        else -> 7
    }
    val next = 1 + (slot * 13 + step * stride + actual * 7) % (sides - 1)
    return if (next >= actual) next + 1 else next
}

internal fun rollFrame(parts: List<JsonObject>, total: String, elapsed: Int, pending: Boolean): RollFrame {
    val step = if (pending) elapsed / 40 else faceTimes.count { elapsed >= it }
    if (!pending && (step == faceTimes.size || parts.none { it.text("kind") == "dice" }))
        return RollFrame(parts, total, true)
    var sum = 0L
    var product = 0L
    var slot = 0
    val preview = parts.take(16).map { part ->
        val dice = part.text("kind") == "dice"
        val dropped = part["dropped"].arrayValue().map { it.number() }
        val sides = part["sides"].number(20)
        val faces = part["rolls"].arrayValue().take(8).map { spinningFace(it.number(), sides, step, slot++) }
        val value = if (dice) faces.filterIndexed { i, _ -> i !in dropped }.sum() else part["value"].number()
        when (part.text("operator").ifBlank { part.text("sign") }) {
            "*", "×" -> product *= value
            else -> {
                sum += product
                product = if (part.text("sign") == "-") -value.toLong() else value.toLong()
            }
        }
        if (dice) JsonObject((part - "dropped" - "keptIndex") + ("rolls" to JsonArray(faces.map(::JsonPrimitive)))) else part
    }
    val shown = when {
        pending -> "…"
        elapsed >= 310 -> total
        parts.size > 16 || parts.any { it["rolls"].arrayValue().size > 8 } -> "…"
        else -> (sum + product).toString()
    }
    return RollFrame(preview, shown, false)
}

@Stable
internal class RollMotion {
    var millis by mutableIntStateOf(0)
    var waiting by mutableStateOf(false)
    val tick: Int get() = if (waiting) millis / 40 * 40 else faceTimes.lastOrNull { millis >= it } ?: 0
}

@Composable
internal fun rememberRollMotion(pending: Boolean): RollMotion {
    val motion = remember(pending) { RollMotion().also { it.waiting = pending } }
    LaunchedEffect(pending) {
        val scale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
        motion.waiting = pending
        if (scale <= 0f) {
            motion.millis = 560
            return@LaunchedEffect
        }
        val start = withFrameNanos { it }
        while (isActive && (pending || motion.millis < 560)) {
            withFrameNanos { now ->
                motion.millis = ((now - start) / 1_000_000f / scale).toInt().let { if (pending) it else it.coerceAtMost(560) }
            }
        }
    }
    return motion
}

private val poses = arrayOf(
    floatArrayOf(0f,0f,0f,.9f), floatArrayOf(.18f,-5f,-14f,1.06f),
    floatArrayOf(.38f,2f,11f,.96f), floatArrayOf(.58f,-3f,-8f,1.03f),
    floatArrayOf(.78f,1f,5f,.99f), floatArrayOf(1f,0f,0f,1f),
)

internal fun Modifier.rollTumble(motion: RollMotion?): Modifier = if (motion == null) this else graphicsLayer {
    val t = motion.millis / 560f
    if (motion.waiting) {
        val wave = (.5 - .5 * cos(t * 2 * PI)).toFloat()
        translationY = -4.dp.toPx() * wave
        rotationZ = -8f + 16f * wave
        scaleX = .96f + .07f * wave
        scaleY = scaleX
        alpha = .65f
    } else {
        val end = poses.indexOfFirst { it[0] >= t }.coerceAtLeast(1)
        val a = poses[end - 1]
        val b = poses[end]
        val fraction = bounce.transform(((t - a[0]) / (b[0] - a[0])).coerceIn(0f, 1f))
        translationY = (a[1] + fraction * (b[1] - a[1])).dp.toPx()
        rotationZ = a[2] + fraction * (b[2] - a[2])
        scaleX = a[3] + fraction * (b[3] - a[3])
        scaleY = scaleX
        alpha = .56f + .44f * t.coerceIn(0f, 1f)
    }
}
