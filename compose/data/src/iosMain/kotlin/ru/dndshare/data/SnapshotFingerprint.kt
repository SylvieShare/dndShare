@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, ExperimentalUnsignedTypes::class)

package ru.dndshare.data

import kotlinx.cinterop.*
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH

internal actual suspend fun snapshotFingerprint(document:String):String {
    val bytes=document.encodeToByteArray()
    val result=UByteArray(CC_SHA256_DIGEST_LENGTH)
    result.usePinned { output ->
        bytes.usePinned { input ->
            CC_SHA256(if (bytes.isEmpty()) null else input.addressOf(0),bytes.size.toUInt(),output.addressOf(0))
        }
    }
    return result.asByteArray().toHexString()
}
