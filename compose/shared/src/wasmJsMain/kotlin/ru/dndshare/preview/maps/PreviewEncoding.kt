@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)
package ru.dndshare.preview.maps

import kotlin.io.encoding.Base64
import ru.dndshare.client.maps.DepthFrame

@JsFun("""(input,w,h)=>{
    const canvas=document.createElement('canvas')
    canvas.width=w
    canvas.height=h
    const raw=atob(input), bytes=new Uint8ClampedArray(raw.length)
    for(let i=0;i<raw.length;i++)bytes[i]=raw.charCodeAt(i)
    canvas.getContext('2d').putImageData(new ImageData(bytes,w,h),0,0)
    return canvas.toDataURL('image/webp',0.86)
}""")
private external fun webp(input:String,w:Int,h:Int):String

internal actual fun DepthFrame.previewBytes():ByteArray {
    val encoded=webp(Base64.encode(rgba()),width,height)
    check(encoded.startsWith("data:image/webp;base64,"))
    return Base64.decode(encoded.substringAfter(','))
}
