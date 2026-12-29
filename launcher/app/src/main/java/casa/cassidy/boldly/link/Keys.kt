package casa.cassidy.boldly.link

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// Boldly's own Nostr key for its link with Claude. Made on the phone, never
// shown, sent or logged: only its public half leaves. It is kept in
// noBackupFilesDir/link.key, sealed with an AES-GCM key that lives in the
// Android Keystore, so the file alone is useless off this phone. Unlinking
// deletes both, and the next link makes a fresh key.
internal object Keys {
    private const val ALIAS = "boldly-link"

    private fun file(context: Context) = File(context.noBackupFilesDir, "link.key")

    @Synchronized
    fun secret(context: Context): ByteArray {
        val f = file(context)
        if (f.exists()) runCatching { return open(f.readBytes()) }
        val secret = Schnorr.secret()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, wrapper()) }
        val tmp = File(f.parentFile, ".link.key.tmp")
        tmp.writeBytes(cipher.iv + cipher.doFinal(secret))
        tmp.renameTo(f)
        return secret
    }

    fun forget(context: Context) {
        file(context).delete()
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS) }
    }

    private fun open(sealed: ByteArray): ByteArray {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key = (store.getEntry(ALIAS, null) as KeyStore.SecretKeyEntry).secretKey
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed, 0, 12)) }
        return cipher.doFinal(sealed, 12, sealed.size - 12)
    }

    private fun wrapper(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
        }.generateKey()
    }
}
