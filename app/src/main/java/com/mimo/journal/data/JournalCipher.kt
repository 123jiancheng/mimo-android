package com.mimo.journal.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal interface JournalCipher {
    fun encrypt(text: String, binding: String): String
    fun decrypt(value: String, binding: String): String
    fun removeKey()
}

internal class KeystoreJournalCipher : JournalCipher {
    private val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private val alias = "mimo-journal-v1"

    @Synchronized
    private fun key(create: Boolean): SecretKey {
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        check(create) { "Journal key is unavailable" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
            generateKey()
        }
    }

    override fun encrypt(text: String, binding: String): String {
        val operation = Cipher.getInstance("AES/GCM/NoPadding")
        operation.init(Cipher.ENCRYPT_MODE, key(create = true))
        operation.updateAAD(binding.toByteArray())
        return Base64.encodeToString(operation.iv + operation.doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    override fun decrypt(value: String, binding: String): String {
        val bytes = Base64.decode(value, Base64.NO_WRAP)
        val operation = Cipher.getInstance("AES/GCM/NoPadding")
        operation.init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(128, bytes, 0, 12))
        operation.updateAAD(binding.toByteArray())
        return operation.doFinal(bytes, 12, bytes.size - 12).decodeToString()
    }

    @Synchronized
    override fun removeKey() = store.deleteEntry(alias)
}
