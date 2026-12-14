package ru.dndshare.preview

internal object NativeBasis {
    private val ready by lazy {
        try {
            System.loadLibrary("dnd_basis")
            true
        } catch (_: UnsatisfiedLinkError) { false }
    }
    private external fun decode(bytes: ByteArray,level: Int,width: Int,height: Int): ByteArray?
    fun rgba(bytes: ByteArray,level: Int,width: Int,height: Int) =
        if (ready) decode(bytes,level,width,height) else null
}
