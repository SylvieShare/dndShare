package ru.dndshare.data

import java.security.MessageDigest

internal actual suspend fun snapshotFingerprint(document:String):String =
    MessageDigest.getInstance("SHA-256").digest(document.encodeToByteArray()).toHexString()
