package casa.cassidy.boldly.term

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec

/**
 * The phone's SSH key: ECDSA P-256 made inside Android's keystore. The
 * private half never leaves it; Go asks it to sign through Native.sign.
 */
object Ident {
    private const val ALIAS = "boldly-term-ssh"
    private val store get() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun ensure() {
        if (store.containsAlias(ALIAS)) return
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
            initialize(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build())
            generateKeyPair()
        }
    }

    /** The key as one authorized_keys line, to put on the computer. */
    fun line(): String {
        ensure()
        val pub = store.getCertificate(ALIAS).publicKey as ECPublicKey
        fun fixed(b: java.math.BigInteger) = b.toByteArray().let { if (it.size > 32) it.copyOfRange(it.size - 32, it.size) else ByteArray(32 - it.size) + it }
        val q = byteArrayOf(4) + fixed(pub.w.affineX) + fixed(pub.w.affineY)
        val blob = ByteArrayOutputStream().also { o ->
            DataOutputStream(o).apply {
                for (part in listOf("ecdsa-sha2-nistp256".toByteArray(), "nistp256".toByteArray(), q)) { writeInt(part.size); write(part) }
            }
        }.toByteArray()
        return "ecdsa-sha2-nistp256 " + Base64.encodeToString(blob, Base64.NO_WRAP) + " boldly-phone"
    }

    /** DER ECDSA over SHA-256, done by the keystore. */
    fun sign(data: ByteArray): ByteArray {
        ensure()
        val key = (store.getEntry(ALIAS, null) as KeyStore.PrivateKeyEntry).privateKey
        return Signature.getInstance("SHA256withECDSA").run { initSign(key); update(data); sign() }
    }
}
