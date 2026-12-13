@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package ru.dndshare.preview

import kotlin.js.*
import kotlinx.coroutines.await
import ru.dndshare.data.*

@JsFun("""(url, start, volume) => {
    const a = new Audio()
    a.volume = volume
    a.preload = 'auto'
    a.src = url
    if(start>0) a.currentTime = start
    a.play().catch(()=>{ a.failed = true })
    return a
}""")
private external fun openAudio(url: String, start: Double, volume: Float): JsAny

@JsFun("""a => a.failed || a.error ? 'Failed' : a.ended ? 'Ended' :
    a.readyState < 2 ? 'Loading' : a.paused ? 'Paused' : 'Playing'""")
private external fun phaseOf(a: JsAny): String

@JsFun("""(a, key) => Number.isFinite(a[key]) ? a[key] : 0""")
private external fun numeric(a: JsAny, key: String): Double

@JsFun("""(a, command, value) => {
    if(command === 'close'){ a.pause(); a.removeAttribute('src'); a.load() }
    else if(command === 'pause') a.pause()
    else if(command === 'resume') a.play().catch(()=>{ a.failed=true })
    else a[command]=value
}""")
private external fun audioCommand(a: JsAny, command: String, value: Double)

internal class BrowserChannel : AudioChannel {
    private var player: JsAny? = null
    override val phase get() = player?.let { AudioPhase.valueOf(phaseOf(it)) } ?: AudioPhase.Idle
    override val position get() = player?.let { numeric(it,"currentTime") } ?: 0.0
    override val duration get() = player?.let { numeric(it,"duration") } ?: 0.0

    override fun open(url: String, start: Double, volume: Float) {
        close()
        player = openAudio(url,start,volume)
    }
    private fun send(name: String, value: Double = 0.0) { player?.let { audioCommand(it,name,value) } }
    override fun volume(level: Float) = send("volume",level.toDouble())
    override fun pause() = send("pause")
    override fun resume() = send("resume")
    override fun seek(seconds: Double) = send("currentTime",seconds)
    override fun close() { send("close"); player = null }
}

@JsFun("""() => new Promise(resolve => {
    const input = document.createElement('input')
    input.type='file'
    input.accept='audio/*'
    input.oncancel=()=>resolve('204')
    input.onchange=async()=>{
        const file=input.files[0]
        if(!file) return resolve('204')
        if(!file.type.startsWith('audio/')) return resolve('400')
        if(file.size>50*1024*1024) return resolve('413')
        try {
            const form=new FormData()
            form.append('file',file)
            const response=await fetch('/api/music/tracks',{method:'POST',body:form,credentials:'same-origin',
                cache:'no-store',redirect:'error',signal:AbortSignal.timeout(180000)})
            resolve(String(response.status))
        } catch { resolve('0') }
    }
    input.click()
})""")
private external fun uploadAudio(): Promise<JsString>

internal object BrowserTracks : TrackPicker {
    override suspend fun upload() = uploadAudio().await<JsString>().toString().toInt()
}
