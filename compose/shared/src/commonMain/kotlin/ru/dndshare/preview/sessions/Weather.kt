package ru.dndshare.preview.sessions

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlin.math.*
import kotlin.random.Random

private data class Particle(val x: Float,val y: Float,val radius: Float,val drift: Float,val speed: Float)

@Composable
internal fun Weather(effect: String) {
    if (effect !in setOf("rain","storm","fog","embers","snow")) return
    val particles = remember(effect) {
        val rng = Random(31)
        List(110) { Particle(rng.nextFloat(),rng.nextFloat(),.6f+rng.nextFloat()*1.7f,
            rng.nextFloat()-.5f,.64f+rng.nextFloat()*.6f) }
    }
    var t by remember(effect) { mutableFloatStateOf(0f) }
    LaunchedEffect(effect) {
        val motion = currentCoroutineContext()[MotionDurationScale]
        val start = withFrameNanos { it }
        while (isActive) {
            val scale = motion?.scaleFactor ?: 1f
            if (scale<=0f) {
                t=0f
                delay(500)
            } else {
                withFrameNanos { now -> t=(now-start)/1_000_000_000f/scale }
                delay(30)
            }
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        val time=t
        val w=size.width
        val h=size.height
        if (effect=="fog") {
            for (i in 0..4) {
                val center=Offset(w*(.14f*i+.14f+.24f*sin(time*.14f+i)),h*(.5f+.34f*cos(i*3f+time*.12f)))
                val radius=size.maxDimension*.58f
                drawCircle(Brush.radialGradient(listOf(Color(0x24e0e3ff),Color.Transparent),center,radius),radius,center)
            }
            return@Canvas
        }
        val rain=effect=="rain" || effect=="storm"
        val fire=effect=="embers"
        val wind=if (effect=="storm") -.2f else -.09f
        if (effect=="storm") drawRect(Color(0xff9ec6fa).copy(alpha=.05f+.08f*max(0f,sin(time*1.14f)).pow(8)))
        for (p in particles) {
            val phase=p.y+time*p.speed*(if (rain) .62f else .082f)
            val fraction=phase-floor(phase)
            val drift=if (rain) fraction*wind else p.drift*sin(time*.62f+p.x*28f)*.1f
            val x=(p.x+drift+1f)%1f*w
            val y=(if (fire) 1f-fraction else fraction)*h
            val radius=p.radius.dp.toPx()
            val position=Offset(x,y)
            if (rain) drawLine(Color(0x609cc2ea),position,position+Offset(wind*12f*radius,12f*radius),radius*.6f)
            else drawCircle((if (fire) Color(0xffffb749) else Color.White)
                .copy(alpha=(.72f*sin(PI.toFloat()*fraction)).coerceIn(0f,.72f)),radius,position)
        }
    }
}
