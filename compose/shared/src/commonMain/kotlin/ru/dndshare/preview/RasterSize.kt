package ru.dndshare.preview

/** Read dimensions before allocating a platform bitmap. Embedded textures
 * must also match the MIME type declared by the containing model. */
internal fun rasterSize(data: ByteArray, mime: String?=null): Pair<Int,Int>? {
    if (data.size<30) return null
    fun b(i: Int) = data[i].toInt() and 255
    fun be(i: Int) = (b(i) shl 8) or b(i+1)
    fun le(i: Int) = b(i) or (b(i+1) shl 8)
    fun le24(i: Int) = le(i) or (b(i+2) shl 16)
    if ((mime==null || mime=="image/png") && b(0)==137 && data.decodeToString(1,4)=="PNG" &&
        be(4)==0x0d0a && be(6)==0x1a0a &&
        data.decodeToString(12,16)=="IHDR" && be(16)==0 && be(20)==0)
        return be(18) to be(22)
    if ((mime==null || mime=="image/webp") && data.decodeToString(0,4)=="RIFF" && data.decodeToString(8,12)=="WEBP")
        return when (data.decodeToString(12,16)) {
            "VP8X" -> le24(24)+1 to le24(27)+1
            "VP8L" -> ((le(21) and 16383)+1) to (((le24(22) ushr 6) and 16383)+1)
            "VP8 " -> (le(26) and 16383) to (le(28) and 16383)
            else -> null
        }
    if ((mime==null || mime=="image/jpeg") && be(0)==0xffd8) {
        var i=2
        while (i+9<data.size && b(i)==255) {
            val marker = b(i+1)
            if (marker==255) { i++;continue }
            if (marker==0xda || marker==0xd9) break
            if (marker in 0xc0..0xc3) return be(i+7) to be(i+5)
            val length=be(i+2)
            if (length<2) return null
            i+=length+2
        }
    }
    return null
}
