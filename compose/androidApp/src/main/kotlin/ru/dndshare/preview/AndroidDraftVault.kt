package ru.dndshare.preview

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.dndshare.data.DraftVault

internal class AndroidDraftVault(private val store: AndroidStorage) : DraftVault {
    override suspend fun keys(prefix: String) = withContext(Dispatchers.IO) {
        store.readableDatabase.rawQuery("SELECT k FROM parts WHERE n=0 AND substr(k,1,length(?))=?", arrayOf(prefix,prefix)).use { rows ->
            buildList { while (rows.moveToNext()) add(rows.getString(0)) }
        }
    }

    override suspend fun protect(label: String, data: String) = withContext(Dispatchers.IO) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key)
        cipher.updateAAD(label.encodeToByteArray())
        Base64.encodeToString(cipher.iv + cipher.doFinal(data.encodeToByteArray()),Base64.NO_WRAP)
    }

    override suspend fun recover(label: String, data: String) = withContext(Dispatchers.IO) {
        val bytes = Base64.decode(data,Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,bytes,0,12))
        cipher.updateAAD(label.encodeToByteArray())
        cipher.doFinal(bytes,12,bytes.size-12).decodeToString()
    }

    private companion object {
        const val alias = "dndshare-preview-drafts-v1"
        val key: SecretKey by lazy {
            val keys=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (keys.getKey(alias,null) as? SecretKey) ?: KeyGenerator.getInstance("AES","AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            }.generateKey()
        }
    }
}
