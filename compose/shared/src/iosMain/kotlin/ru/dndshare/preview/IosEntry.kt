package ru.dndshare.preview

import androidx.compose.ui.window.ComposeUIViewController
import kotlin.coroutines.resume
import kotlin.io.encoding.Base64
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import platform.UIKit.UIViewController
import ru.dndshare.data.*

interface IosReply { fun finish(status: Int, body: String) }
interface IosStream { fun stop() }
interface IosHost {
    fun subscribe(path: String, listener: IosReply): IosStream
    fun request(path: String, method: String, body: String?, result: IosReply)
    fun storage(operation: String, key: String, expected: String?, value: String?, result: IosReply)
    fun play(url: String?)
}

private suspend fun awaitResult(start: (IosReply) -> Unit): Response = suspendCancellableCoroutine { continuation ->
    start(object : IosReply {
        override fun finish(status: Int, body: String) {
            if (continuation.isActive) continuation.resume(Response(status, body))
        }
    })
}

private class AppleStorage(val host: IosHost) : LocalStore {
    private suspend fun access(op: String, key: String, old: String? = null, value: String? = null) =
        awaitResult { host.storage(op, key, old, value, it) }.also { check(it.status != 0) }
    override suspend fun read(key: String) = access("get", key).takeIf { it.status == 200 }?.body
    override suspend fun replace(key: String, expected: String?, value: String?) =
        access("set", key, expected, value).status == 200
    override suspend fun clear(prefix: String) { access("clear", prefix) }
}

fun dndViewController(host: IosHost): UIViewController {
    val transport = Transport { path, method, body ->
        awaitResult { host.request(path, method, body, it) }
    }
    val media = object : Media {
        override suspend fun image(address: String): ByteArray {
            val response = awaitResult { host.request(address, "IMAGE", null, it) }
            check(response.status == 200)
            return Base64.decode(response.body)
        }
        override fun play(url: String) = host.play(url)
        override fun stop() = host.play(null)
    }
    val events = EventStream { path ->
        callbackFlow {
            val stream = host.subscribe(path, object : IosReply {
                override fun finish(status: Int, body: String) {
                    if (status != 200 || !trySend(body).isSuccess) close()
                }
            })
            awaitClose { stream.stop() }
        }
    }
    val client = Client(transport, AppleStorage(host), events)
    val navigation = Navigation()
    return ComposeUIViewController { DndApp(client, media, navigation) }
}
