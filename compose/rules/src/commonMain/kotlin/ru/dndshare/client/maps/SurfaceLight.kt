package ru.dndshare.client.maps

import kotlin.math.*

/** The display and imported base-colour pixels are sRGB. Light, surface
 * factors and highlights are combined in linear RGB. No allocations or
 * exponentials are needed in the pixel loop. */
internal object ModelColour {
    private val toLinear=FloatArray(256) {
        val x=it/255f
        if (x<=.04045f) x/12.92f else ((x+.055f)/1.055f).pow(2.4f)
    }
    private val display=IntArray(4097) {
        val x=it/4096f
        (255f*(if (x<=.0031308f) 12.92f*x else 1.055f*x.pow(1f/2.4f)-.055f)).roundToInt()
    }
    fun channel(rgb:Int,shift:Int)=toLinear[(rgb ushr shift) and 255]
    fun encode(linear:Float)=display[(linear.coerceIn(0f,1f)*4096).roundToInt()]

    // ACES fitted display transform, using the matrices and curve in the
    // web client's Three.js ShaderChunk/tonemapping_pars_fragment.glsl.js.
    // MIT notice bundled in files/licenses/three.txt. Exposure is 1.
    private fun curve(input:Float):Float {
        val x=input/.6f
        return (x*(x+.0245786f)-.000090537f)/(x*(.983729f*x+.432951f)+.238081f)
    }

    fun display(r:Float,g:Float,b:Float):Int {
        val x=curve(.59719f*r+.35458f*g+.04823f*b)
        val y=curve(.076f*r+.90834f*g+.01566f*b)
        val z=curve(.0284f*r+.13383f*g+.83777f*b)
        val red=encode(1.60475f*x-.53108f*y-.07367f*z)
        val green=encode(-.10208f*x+1.10813f*y-.00605f*z)
        val blue=encode(-.00327f*x-.07276f*y+1.07602f*z)
        return (red shl 16) or (green shl 8) or blue
    }
}

private const val INV_PI=.318309886f
private val fillDirection=Vertex(20f,12f,25f).unit()
val defaultSunDirection=Vertex(-20f,40f,-25f).unit()

/** Map lighting presets, shared by every surface in a frame. */
class MapSunlight(val sun:Vertex,val eye:Vertex,custom:Boolean) {
    private val off=custom && sun.dot(sun)<.00001f
    internal val diffuse=if (!custom) 2f else if (off) .28f else .6f
    internal val sky=if (custom) 0xcbd5ee else 0xffffff
    internal val ground=if (custom) 0x695641 else 0x625141
    internal val strength=if (!custom) 3f else if (off) 0f else 2.8f
    internal val fill=if (!custom) .6f else if (off) 0f else .18f
    internal val fillColour=if (custom) 0xbdcfff else 0xe0e8ff
    internal val sunHalf=Vertex(sun.x+eye.x,sun.y+eye.y,sun.z+eye.z).unit()
    internal val fillHalf=Vertex(fillDirection.x+eye.x,fillDirection.y+eye.y,fillDirection.z+eye.z).unit()
}

/** Evaluate two GGX lobes once per face. The normal texture controls the
 * diffuse sun term per fragment. This avoids evaluating a BRDF twice per
 * pixel while keeping highlights responsive to camera movement. */
class SurfaceLight(
    private val env:MapSunlight,private val normal:Vertex,base:Int,material:SurfaceMaterial?,
) {
    private val albedoR=ModelColour.channel(base,16)
    private val albedoG=ModelColour.channel(base,8)
    private val albedoB=ModelColour.channel(base,0)
    private val metal=material?.metallic ?: 0f
    private val gloss=(material?.roughness ?: 1f).coerceIn(.0525f,1f).let { it*it*it*it }
    private val emission=material?.emissive
    private val diffuse=(1f-metal)*INV_PI
    private val skyMix=((normal.y+1f)*.5f).coerceIn(0f,1f)
    private val cosEye=normal.dot(env.eye).coerceIn(0f,1f)
    private val cosSun=normal.dot(env.sun).coerceIn(0f,1f)
    private val cosFill=normal.dot(fillDirection).coerceIn(0f,1f)
    private val solar=specular(cosSun,env.sunHalf)*env.strength
    private val bounce=specular(cosFill,env.fillHalf)*env.fill
    private val reflectedSun=fresnel(env.sunHalf)
    private val reflectedFill=fresnel(env.fillHalf)

    private fun fresnel(half:Vertex):Float {
        val x=1f-half.dot(env.eye).coerceIn(0f,1f)
        return x*x*x*x*x
    }

    private fun specular(cosLight:Float,half:Vertex):Float {
        if (cosLight==0f || cosEye==0f) return 0f
        val h=normal.dot(half).coerceIn(0f,1f)
        val d=h*h*(gloss-1f)+1f
        val distribution=INV_PI*gloss/(d*d)
        val projected=cosLight*sqrt(gloss+(1f-gloss)*cosEye*cosEye)+
            cosEye*sqrt(gloss+(1f-gloss)*cosLight*cosLight)
        return .5f*cosLight*distribution/projected.coerceAtLeast(.000001f)
    }

    private fun ambient(shift:Int):Float {
        val floor=ModelColour.channel(env.ground,shift)
        val sky=ModelColour.channel(env.sky,shift)
        return (floor+(sky-floor)*skyMix)*env.diffuse
    }
    private val skyR=ambient(16)
    private val skyG=ambient(8)
    private val skyB=ambient(0)

    private fun radiance(albedo:Float,shift:Int,hemi:Float,light:Float):Float {
        val f0=.04f*(1f-metal)+metal*albedo
        val sun=ModelColour.channel(0xfff2df,shift)
        val fill=ModelColour.channel(env.fillColour,shift)
        val base=diffuse*albedo*(hemi+light*sun+cosFill*env.fill*fill)
        return base+solar*sun*(f0+(1f-f0)*reflectedSun)+bounce*fill*(f0+(1f-f0)*reflectedFill)
    }

    fun colour(pixel:Int=-1,sunCosine:Float=cosSun):Int {
        val light=sunCosine.coerceIn(0f,1f)*env.strength
        return ModelColour.display(
            radiance(albedoR*ModelColour.channel(pixel,16),16,skyR,light)+(emission?.x ?: 0f),
            radiance(albedoG*ModelColour.channel(pixel,8),8,skyG,light)+(emission?.y ?: 0f),
            radiance(albedoB*ModelColour.channel(pixel,0),0,skyB,light)+(emission?.z ?: 0f))
    }
}
