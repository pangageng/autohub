package id.autohub.app.adb

import android.content.Context
import android.os.Build
import android.sun.misc.BASE64Encoder
import android.sun.security.provider.X509Factory
import android.sun.security.x509.AlgorithmId
import android.sun.security.x509.CertificateAlgorithmId
import android.sun.security.x509.CertificateExtensions
import android.sun.security.x509.CertificateIssuerName
import android.sun.security.x509.CertificateSerialNumber
import android.sun.security.x509.CertificateSubjectName
import android.sun.security.x509.CertificateValidity
import android.sun.security.x509.CertificateVersion
import android.sun.security.x509.CertificateX509Key
import android.sun.security.x509.KeyIdentifier
import android.sun.security.x509.PrivateKeyUsageExtension
import android.sun.security.x509.SubjectKeyIdentifierExtension
import android.sun.security.x509.X500Name
import android.sun.security.x509.X509CertImpl
import android.sun.security.x509.X509CertInfo
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import java.io.File
import java.io.FileOutputStream
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.Random
import java.util.concurrent.TimeUnit

/** Koneksi ADB ke ponsel sendiri lewat Wireless debugging. */
class AdbManager private constructor(context: Context) : AbsAdbConnectionManager() {

    private val privateKey: PrivateKey
    private val certificate: Certificate

    init {
        api = Build.VERSION.SDK_INT
        setTimeout(15, TimeUnit.SECONDS)
        val keyFile = File(context.filesDir, "adb_private.key")
        val certFile = File(context.filesDir, "adb_cert.pem")
        if (keyFile.exists() && certFile.exists()) {
            privateKey = KeyFactory.getInstance("RSA")
                .generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
            certificate = certFile.inputStream().use {
                CertificateFactory.getInstance("X.509").generateCertificate(it)
            }
        } else {
            val gen = KeyPairGenerator.getInstance("RSA")
            gen.initialize(2048, SecureRandom())
            val pair = gen.generateKeyPair()
            privateKey = pair.private
            certificate = makeCertificate(pair.public, pair.private)
            keyFile.writeBytes(privateKey.encoded)
            FileOutputStream(certFile).use { os ->
                os.write(X509Factory.BEGIN_CERT.toByteArray())
                os.write('\n'.code)
                BASE64Encoder().encode(certificate.encoded, os)
                os.write('\n'.code)
                os.write(X509Factory.END_CERT.toByteArray())
            }
        }
    }

    private fun makeCertificate(publicKey: java.security.PublicKey, key: PrivateKey): Certificate {
        val algorithm = "SHA512withRSA"
        val notBefore = Date()
        val notAfter = Date(System.currentTimeMillis() + 10L * 365 * 86400000L)
        val ext = CertificateExtensions()
        ext.set("SubjectKeyIdentifier", SubjectKeyIdentifierExtension(KeyIdentifier(publicKey).identifier))
        ext.set("PrivateKeyUsage", PrivateKeyUsageExtension(notBefore, notAfter))
        val name = X500Name("CN=AutoHub")
        val info = X509CertInfo()
        info.set("version", CertificateVersion(2))
        info.set("serialNumber", CertificateSerialNumber(Random().nextInt() and Int.MAX_VALUE))
        info.set("algorithmID", CertificateAlgorithmId(AlgorithmId.get(algorithm)))
        info.set("subject", CertificateSubjectName(name))
        info.set("key", CertificateX509Key(publicKey))
        info.set("validity", CertificateValidity(notBefore, notAfter))
        info.set("issuer", CertificateIssuerName(name))
        info.set("extensions", ext)
        val cert = X509CertImpl(info)
        cert.sign(key, algorithm)
        return cert
    }

    override fun getPrivateKey(): PrivateKey = privateKey
    override fun getCertificate(): Certificate = certificate
    override fun getDeviceName(): String = "AutoHub"

    /** Jalankan perintah shell, kembalikan keluarannya. */
    @Synchronized
    fun shell(command: String): String {
        openStream("shell:$command").use { stream ->
            val out = StringBuilder()
            val input = stream.openInputStream()
            val buf = ByteArray(8192)
            while (true) {
                val n = try { input.read(buf) } catch (e: java.io.IOException) { -1 }
                if (n < 0) break
                out.append(String(buf, 0, n))
            }
            return out.toString().trim()
        }
    }

    companion object {
        @Volatile private var instance: AdbManager? = null

        fun get(context: Context): AdbManager =
            instance ?: synchronized(this) {
                instance ?: AdbManager(context.applicationContext).also { instance = it }
            }

        /** Sambung ke Wireless debugging (port dicari otomatis lewat mDNS). */
        fun connect(context: Context): AdbManager {
            val m = get(context)
            if (!m.isConnected) {
                val ok = m.autoConnect(context.applicationContext, 10_000)
                if (!ok) throw IllegalStateException("Wireless debugging belum aktif atau belum dipasangkan")
            }
            // Sambungan berhasil berarti kunci AutoHub masih diterima HP: catat sebagai sudah dipasangkan
            if (!PairingStore.isPaired(context)) PairingStore.setPaired(context, true)
            return m
        }
    }
}
