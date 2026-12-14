package ru.dndshare.client.maps

import kotlin.math.*

/** Only orientation matters to orthographic framing. Keep the handle close to the target, as in Vue. */
fun SceneView.editorCamera(): SceneView =
    runCatching { copy(position = target + eye * (width / 4f).coerceIn(1f, 6f)) }.getOrDefault(this)

fun SceneView.translated(dx: Float, dz: Float): SceneView? {
    val move = Vertex(dx,0f,dz)
    return runCatching { copy(position=position+move,target=target+move) }.getOrNull()
}

private fun SceneView.adjust(position: Vertex,target: Vertex): SceneView? {
    val delta = position-target
    if (delta.dot(delta)<=.0001f) return null
    val vertical = hypot(delta.x,delta.z)<.01f
    val axis = if (vertical) Vertex(0f,0f,-1f) else Vertex(0f,1f,0f)
    return runCatching { copy(position=position,target=target,up=axis) }.getOrNull()
}

fun SceneView.lookingAt(x:Float,z:Float): SceneView? =
    adjust(position,Vertex(x,target.y,z))

fun SceneView.adjusted(height:Float,span:Float): SceneView? {
    if (span !in .25f..2000f) return null
    val view = if (height==position.y) this else adjust(position.copy(y=height),target)
    return view?.copy(width=span)
}

/** The four corners of the visible rectangle on the camera's focus plane, in perimeter order. */
fun SceneView.frame(): List<Vertex> {
    val horizontal=right*(width*.5f)
    val vertical=down*(width*.5f/aspect)
    return listOf(target-horizontal-vertical,target+horizontal-vertical,
        target+horizontal+vertical,target-horizontal+vertical)
}

fun MapCamera.onPlane(x:Float,y:Float,elevation:Float):Vertex? {
    if (side<=0 || !side.isFinite()) return null
    val origin = world(x,y,0f)
    val delta = world(x,y,1f)-origin
    if (abs(delta.y)<.00001f) return null
    return origin+delta*((elevation-origin.y)/delta.y)
}

fun SceneView.orbitBy(degrees:Float,tilt:Float):SceneView? {
    val azimuth = if (hypot(eye.x,eye.z)>.0001f) atan2(eye.x,eye.z) else atan2(-up.x,-up.z)
    val yaw=azimuth+degrees*PI.toFloat()/180f
    val pitch=(asin(eye.y.coerceIn(-1f,1f))*180f/PI.toFloat()+tilt).coerceIn(5f,90f)*PI.toFloat()/180f
    val axis=Vertex(sin(yaw)*cos(pitch),sin(pitch),cos(yaw)*cos(pitch))
    val north=Vertex(-sin(yaw)*sin(pitch),cos(pitch),-cos(yaw)*sin(pitch))
    val delta=position-target
    return runCatching { copy(position=target+axis*sqrt(delta.dot(delta)),up=north) }.getOrNull()
}

/** Interpolate complete orthonormal bases, so opposite shots do not collapse into a zero vector. */
private data class Rotation(val w:Float,val x:Float,val y:Float,val z:Float) {
    private operator fun times(t:Float) = Rotation(w*t,x*t,y*t,z*t)
    private operator fun plus(b:Rotation) = Rotation(w+b.w,x+b.x,y+b.y,z+b.z)
    private fun dot(b:Rotation)=w*b.w+x*b.x+y*b.y+z*b.z
    private fun normalized() = this*(1f/sqrt(dot(this)))
    fun between(to:Rotation,t:Float):Rotation {
        val dest = if (dot(to)<0f) to*(-1f) else to
        val cosine=dot(dest).coerceIn(0f,1f)
        if (cosine>.9995f) return (this*(1f-t)+dest*t).normalized()
        val a=acos(cosine)
        return (this*(sin((1f-t)*a)/sin(a))+dest*(sin(t*a)/sin(a))).normalized()
    }
    fun apply(v:Vertex):Vertex {
        val vector=Vertex(x,y,z)
        val d=vector.cross(v)*2f
        return v+d*w+vector.cross(d)
    }
    companion object {
        fun from(view:SceneView):Rotation {
            val a=view.right
            val b=view.down*(-1f)
            val c=view.eye
            val trace=a.x+b.y+c.z
            return when {
                trace>0 -> Rotation(1f+trace,b.z-c.y,c.x-a.z,a.y-b.x)
                a.x>b.y && a.x>c.z -> Rotation(b.z-c.y,1f+a.x-b.y-c.z,b.x+a.y,c.x+a.z)
                b.y>c.z -> Rotation(c.x-a.z,b.x+a.y,1f-a.x+b.y-c.z,c.y+b.z)
                else -> Rotation(a.y-b.x,c.x+a.z,c.y+b.z,1f-a.x-b.y+c.z)
            }.normalized()
        }
    }
}

class CameraTransition(private val from:SceneView,private val to:SceneView) {
    private val start=Rotation.from(from)
    private val end=Rotation.from(to)

    fun at(fraction:Float):SceneView {
        if (fraction<=0f) return from
        if (fraction>=1f) return to
        val t=fraction*fraction*(3f-2f*fraction)
        val orientation=start.between(end,t)
        val eye=orientation.apply(Vertex(0f,0f,1f)).unit()
        val up=orientation.apply(Vertex(0f,1f,0f)).unit()
        val target=from.target*(1f-t)+to.target*t
        val width=exp(ln(from.width)*(1f-t)+ln(to.width)*t).coerceIn(.25f,2000f)
        val aspect=(from.aspect*(1f-t)+to.aspect*t).coerceIn(.25f,4f)
        return runCatching { SceneView(target+eye*(width/4f).coerceIn(1f,6f),target,up,width,aspect) }
            .getOrElse { if (fraction<.5f) from else to }
    }
}
