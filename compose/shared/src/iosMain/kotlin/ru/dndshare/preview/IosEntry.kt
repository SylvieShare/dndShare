package ru.dndshare.preview

import androidx.compose.ui.window.ComposeUIViewController
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import kotlin.coroutines.resume
import kotlin.io.encoding.Base64
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import platform.UIKit.UIViewController
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.MutableStateFlow
import ru.dndshare.data.*

interface IosReply { fun finish(status: Int, body: String) }
interface IosStream { fun stop() }
interface IosAudio {
    fun state(): String
    fun seconds(): Double
    fun length(): Double
    fun open(url: String, start: Double, volume: Float)
    fun volume(level: Float)
    fun pause()
    fun resumeAudio()
    fun seek(seconds: Double)
    fun releaseAudio()
}

private class AppleChannel(private val audio: IosAudio) : AudioChannel {
    override val phase get() = AudioPhase.valueOf(audio.state())
    override val position get() = audio.seconds()
    override val duration get() = audio.length()
    override fun open(url: String, start: Double, volume: Float) = audio.open(url,start,volume)
    override fun volume(level: Float) = audio.volume(level)
    override fun pause() = audio.pause()
    override fun resume() = audio.resumeAudio()
    override fun seek(seconds: Double) = audio.seek(seconds)
    override fun close() = audio.releaseAudio()
}

interface IosHost {
    fun calculateBook(input:String):String
    fun subscribe(path: String, listener: IosReply): IosStream
    fun request(path: String, method: String, body: String?, result: IosReply)
    fun storage(operation: String, key: String, expected: String?, value: String?, result: IosReply)
    fun audioChannel(): IosAudio
    fun localDate(): String
    fun localTimestamp(seconds: Double): String
    fun uploadFile(family:String,result:IosReply)
    fun printPage(title: String, document: String)
    fun pickPhoto(limit: Int, multiple:Boolean, result: IosReply)
    fun galleryPhoto(index:Int,result:IosReply)
    fun releaseGallery()
    fun saveImage(name:String,encoded:String,result:IosReply)
    fun decodeBasis(encoded: String,level: Int,width: Int,height: Int): String?
    fun postPhoto(encoded: String, path: String, icon: Boolean, decalName: String?, result: IosReply)
}

private suspend fun awaitResult(start: (IosReply) -> Unit): Response = suspendCancellableCoroutine { continuation ->
    start(object : IosReply {
        override fun finish(status: Int, body: String) {
            if (continuation.isActive) continuation.resume(Response(status, body))
        }
    })
}

// Each window has its own host. All windows use the same directory.
private val fileGate = Mutex()

private class AppleStorage(val host: IosHost) : LocalStore, DraftVault {
    override val draftVault get() = this
    override suspend fun keys(prefix:String) = fileGate.withLock {
        kotlinx.serialization.json.Json.decodeFromString<List<String>>(access("keys",prefix).body)
    }
    override suspend fun protect(label:String,data:String) = access("protect",label,value=data).body
    override suspend fun recover(label:String,data:String) = access("recover",label,value=data).body
    private suspend fun access(op: String, key: String, old: String? = null, value: String? = null) =
        awaitResult { host.storage(op, key, old, value, it) }.also { check(it.status != 0) }
    private suspend fun get(key: String) = access("get", key).takeIf { it.status == 200 }?.body
    override suspend fun read(key: String) = fileGate.withLock { get(key) }
    override suspend fun replace(key: String, expected: String?, value: String?) = fileGate.withLock {
        withContext(NonCancellable) { access("set", key, expected, value).status == 200 }
    }

    override suspend fun replacePair(first: LocalChange, second: LocalChange, checks: Map<String,String?>) = fileGate.withLock {
        require(first.key != second.key)
        for ((key,expected) in checks) if (get(key)!=expected) return@withLock false
        if (get(first.key) != first.expected || get(second.key) != second.expected) return@withLock false
        // Every file replacement is atomic. DocumentQueue orders writes so a crash
        // can only leave a stale marker, never a pending document without one.
        withContext(NonCancellable) {
            for ((key, old, value) in listOf(first, second)) if (old != value) {
                check(access("set", key, old, value).status == 200)
            }
            true
        }
    }
    override suspend fun clear(prefix: String, retention: DraftRetention?) = fileGate.withLock {
        if (retention != null && get("profile") != retention.profile) return@withLock
        withContext(NonCancellable) { access("clear", prefix); Unit }
    }
}

private class ApplePhotos(val host: IosHost) : PhotoPicker, PhotoUpload {
    override suspend fun pickSvg():String? {
        val result=awaitResult { host.uploadFile("svg",it) }
        return when(result.status) {
            204 -> null
            413 -> throw Problem(413,"Выберите SVG до 512 КБ.")
            200 -> result.body
            else -> throw Problem(400,"Не удалось открыть SVG.")
        }
    }

    override suspend fun pick(limit: Int): ByteArray? {
        val result = awaitResult { host.pickPhoto(limit,false,it) }
        return when (result.status) {
            204 -> null
            413 -> throw Problem(413, "Файл слишком большой.")
            200 -> Base64.decode(result.body)
            else -> throw Problem(400, "Не удалось открыть изображение.")
        }
    }

    override suspend fun selectGallery(consume:suspend (PhotoInput)->Unit) {
        try {
            val result=awaitResult { host.pickPhoto(32*1024*1024,true,it) }
            if (result.status==204) return
            if (result.status!=200) throw Problem(400,"Не удалось выбрать изображения.")
            val names=kotlinx.serialization.json.Json.decodeFromString<List<String>>(result.body)
            for ((i,name) in names.withIndex()) consume(PhotoInput(name) {
                val image=awaitResult { host.galleryPhoto(i,it) }
                when(image.status) {
                    413 -> throw Problem(413,"Файл слишком большой.")
                    200 -> Base64.decode(image.body)
                    else -> throw Problem(400,"Не удалось открыть изображение.")
                }
            })
        } finally { host.releaseGallery() }
    }

    override suspend fun saveImage(file:PhotoExport) {
        val result=awaitResult { host.saveImage(file.name,Base64.encode(file.bytes),it) }
        if (result.status !in 200..299) throw Problem(400,"Не удалось сохранить фотографию.")
    }

    override fun encode(image: ImageBitmap): ByteArray {
        val bitmap = Image.makeFromBitmap(image.asSkiaBitmap())
        try {
            val encoded = requireNotNull(bitmap.encodeToData(EncodedImageFormat.PNG))
            try { return encoded.bytes } finally { encoded.close() }
        } finally { bitmap.close() }
    }

    override suspend fun post(png: ByteArray, target: PhotoDestination) = awaitResult {
        host.postPhoto(Base64.encode(png), target.path, target.creationIcon, target.decalName, it)
    }
}

fun previewNavigation() = Navigation()

fun dndViewController(host: IosHost, navigation: Navigation, versionName: String): UIViewController {
    val transport = Transport { path, method, body ->
        awaitResult { host.request(path, method, body, it) }
    }
    val media = object : Media {
        override suspend fun basis(bytes: ByteArray,level: Int,width: Int,height: Int) =
            host.decodeBasis(Base64.encode(bytes),level,width,height)?.let { Base64.decode(it) }
        override suspend fun image(address: String): ByteArray {
            val response = awaitResult { host.request(address, "IMAGE", null, it) }
            check(response.status == 200)
            return Base64.decode(response.body)
        }
        override fun channel() = AppleChannel(host.audioChannel())
        override fun today() = host.localDate()
        override fun localTimestamp(seconds: Double) = host.localTimestamp(seconds)
    }
    val visible=MutableStateFlow(true)
    val foregroundStart=androidx.compose.runtime.mutableIntStateOf(0)
    val events = object : ForegroundEventStream {
        override val foreground=visible
        override fun open(path:String)=callbackFlow<String> {
            val stream = host.subscribe(path, object : IosReply {
                override fun finish(status: Int, body: String) {
                    if (status != 200 || !trySend(body).isSuccess) close()
                }
            })
            awaitClose { stream.stop() }
        }
    }
    val photos = ApplePhotos(host)
    val uploads = UploadPicker { kind -> awaitResult { host.uploadFile(kind.family,it) } }
    val client = Client(transport, AppleStorage(host), events, photos)
    val engine=ru.dndshare.client.character.SheetEngine { host.calculateBook(it) }
    return ComposeUIViewController {
        val foreground=visible.collectAsState()
        DisposableEffect(host) {
            val center=NSNotificationCenter.defaultCenter
            val enter=center.addObserverForName(UIApplicationWillEnterForegroundNotification,null,NSOperationQueue.mainQueue) {
                foregroundStart.intValue++
                visible.value=true
            }
            val leave=center.addObserverForName(UIApplicationDidEnterBackgroundNotification,null,NSOperationQueue.mainQueue) {
                visible.value=false
            }
            onDispose { center.removeObserver(enter);center.removeObserver(leave) }
        }
        DndApp(client,media,navigation,engine,versionName=versionName,photos=photos,uploads=uploads,platform="ios",
            foreground=foreground.value,foregroundStart=foregroundStart.intValue,printer=SheetPrinter(host::printPage))
    }
}
