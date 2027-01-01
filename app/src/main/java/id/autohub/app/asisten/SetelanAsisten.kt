package id.autohub.app.asisten

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Setelan asisten. Kunci Gemini disandikan dengan Android Keystore, tidak pernah ditulis ke log atau laporan. */
object SetelanAsisten {
    private const val ALIAS = "asisten"
    private fun prefs(c: Context) = c.getSharedPreferences("asisten", Context.MODE_PRIVATE)

    /** Suara perintah mobil keluar dari "hp" atau "mobil". */
    fun lewat(c: Context) = prefs(c).getString("lewat", "hp")!!
    fun setLewat(c: Context, v: String) = prefs(c).edit().putString("lewat", v).apply()

    fun adaKunci(c: Context) = prefs(c).contains("kunci")

    fun kunci(c: Context): String? = try {
        prefs(c).getString("kunci", null)?.let { Base64.decode(it, Base64.NO_WRAP) }?.let { b ->
            val s = Cipher.getInstance("AES/GCM/NoPadding")
            s.init(Cipher.DECRYPT_MODE, rahasia(), GCMParameterSpec(128, b, 0, 12))
            String(s.doFinal(b, 12, b.size - 12))
        }
    } catch (_: Throwable) { null }

    /** false bila HP tidak bisa menyimpannya dengan aman. */
    fun simpanKunci(c: Context, k: String?): Boolean = try {
        if (k.isNullOrBlank()) prefs(c).edit().remove("kunci").apply()
        else {
            val s = Cipher.getInstance("AES/GCM/NoPadding")
            s.init(Cipher.ENCRYPT_MODE, rahasia())
            prefs(c).edit().putString("kunci", Base64.encodeToString(s.iv + s.doFinal(k.trim().toByteArray()), Base64.NO_WRAP)).apply()
        }
        true
    } catch (_: Throwable) { false }

    private fun rahasia(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
}
