package com.example.android.privilege

import android.content.Context
import android.util.Base64
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Manages a persistent RSA-2048 identity (private key, ADB binary public key, and self-signed
 * X.509 certificate) for official Android Wireless Debugging mutual-TLS & ADB AUTH handshakes.
 */
class AdbKeyManager(private val keyDir: File) {

    constructor(context: Context) : this(File(context.filesDir, "nyvora_adb_keys"))

    @Volatile
    private var cachedKeyPair: KeyPair? = null

    @Volatile
    private var cachedCertificate: X509Certificate? = null

    @Volatile
    var lastPeerCertFingerprint: String? = null
        private set

    @Synchronized
    fun getOrCreateKeyPair(): KeyPair {
        cachedKeyPair?.let { return it }
        if (!keyDir.exists()) {
            keyDir.mkdirs()
        }
        val privFile = File(keyDir, "adb_rsa.pkcs8")
        val pubFile = File(keyDir, "adb_rsa.x509")
        if (privFile.exists() && pubFile.exists()) {
            val loaded = runCatching {
                val kf = KeyFactory.getInstance("RSA")
                val priv = kf.generatePrivate(PKCS8EncodedKeySpec(privFile.readBytes()))
                val pub = kf.generatePublic(X509EncodedKeySpec(pubFile.readBytes()))
                KeyPair(pub, priv)
            }.getOrNull()
            if (loaded != null) {
                cachedKeyPair = loaded
                return loaded
            }
        }
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048, SecureRandom())
        val kp = kpg.generateKeyPair()
        privFile.writeBytes(kp.private.encoded)
        pubFile.writeBytes(kp.public.encoded)
        cachedKeyPair = kp
        return kp
    }

    @Synchronized
    fun getOrCreateCertificate(): X509Certificate {
        cachedCertificate?.let { return it }
        if (!keyDir.exists()) {
            keyDir.mkdirs()
        }
        val certFile = File(keyDir, "adb_cert.der")
        val kp = getOrCreateKeyPair()
        if (certFile.exists()) {
            val loaded = runCatching {
                val cf = CertificateFactory.getInstance("X.509")
                cf.generateCertificate(ByteArrayInputStream(certFile.readBytes())) as X509Certificate
            }.getOrNull()
            if (loaded != null && loaded.publicKey.encoded.contentEquals(kp.public.encoded)) {
                cachedCertificate = loaded
                return loaded
            }
        }
        val certBytes = buildSelfSignedX509Der(kp, commonName = "ARMAN-JARVIS")
        certFile.writeBytes(certBytes)
        val cf = CertificateFactory.getInstance("X.509")
        val cert = cf.generateCertificate(ByteArrayInputStream(certBytes)) as X509Certificate
        cachedCertificate = cert
        return cert
    }

    fun getPublicKeyFingerprint(): String {
        val kp = getOrCreateKeyPair()
        val digest = MessageDigest.getInstance("SHA-256").digest(kp.public.encoded)
        return digest.take(8).joinToString(":") { "%02X".format(it) }
    }

    /**
     * Signs Android's 20-byte `AUTH_TOKEN` using RSA PKCS#1 v1.5 with the standard SHA-1
     * DigestInfo ASN.1 prefix expected by `adbd` (`RSA_verify(NID_sha1, token, 20, sig)`).
     */
    fun signAuthToken(token: ByteArray): ByteArray {
        val kp = getOrCreateKeyPair()
        val sha1DigestInfoPrefix = byteArrayOf(
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e,
            0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14
        )
        val paddedInput = sha1DigestInfoPrefix + token
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, kp.private)
        return cipher.doFinal(paddedInput)
    }

    /**
     * Encodes the RSA-2048 public key into Android's `RSAPublicKey` binary struct Base64 payload
     * terminated with `" nyvora@arman-jarvis\u0000"` for `AUTH_RSAPUBLICKEY`.
     */
    fun encodeAdbPublicKeyPayload(userLabel: String = "nyvora@arman-jarvis"): ByteArray {
        val pub = getOrCreateKeyPair().public as RSAPublicKey
        val keySizeWords = 64 // 2048 bits / 32 bits
        val modulus = pub.modulus
        val two32 = BigInteger.ONE.shiftLeft(32)
        val r = BigInteger.ONE.shiftLeft(2048)
        val rr = r.multiply(r).mod(modulus)
        val n0inv = modulus.mod(two32).modInverse(two32).negate().mod(two32).toLong().toInt()

        val buf = ByteBuffer.allocate(4 + 4 + keySizeWords * 4 + keySizeWords * 4 + 4)
            .order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(keySizeWords)
        buf.putInt(n0inv)

        var nTmp = modulus
        for (i in 0 until keySizeWords) {
            val divRem = nTmp.divideAndRemainder(two32)
            buf.putInt(divRem[1].toLong().toInt())
            nTmp = divRem[0]
        }

        var rrTmp = rr
        for (i in 0 until keySizeWords) {
            val divRem = rrTmp.divideAndRemainder(two32)
            buf.putInt(divRem[1].toLong().toInt())
            rrTmp = divRem[0]
        }

        buf.putInt(pub.publicExponent.toInt())
        val base64 = Base64.encodeToString(buf.array(), Base64.NO_WRAP)
        return "$base64 $userLabel\u0000".toByteArray(Charsets.UTF_8)
    }

    fun createMutualTlsContext(): SSLContext {
        val kp = getOrCreateKeyPair()
        val cert = getOrCreateCertificate()
        val password = "nyvora_adb".toCharArray()
        val ks = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setKeyEntry("adb", kp.private, password, arrayOf(cert))
        }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
            init(ks, password)
        }
        val trustManager = object : javax.net.ssl.X509ExtendedTrustManager() {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: java.net.Socket?) = Unit
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: javax.net.ssl.SSLEngine?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                recordPeerFingerprint(chain)
            }
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: java.net.Socket?) {
                recordPeerFingerprint(chain)
            }
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: javax.net.ssl.SSLEngine?) {
                recordPeerFingerprint(chain)
            }
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

            private fun recordPeerFingerprint(chain: Array<out X509Certificate>?) {
                val leaf = chain?.firstOrNull()
                if (leaf != null) {
                    val fp = MessageDigest.getInstance("SHA-256")
                        .digest(leaf.encoded)
                        .take(8)
                        .joinToString(":") { "%02X".format(it) }
                    lastPeerCertFingerprint = fp
                }
            }
        }
        return SSLContext.getInstance("TLS").apply {
            init(kmf.keyManagers, arrayOf<TrustManager>(trustManager), SecureRandom())
        }
    }

    private fun buildSelfSignedX509Der(kp: KeyPair, commonName: String): ByteArray {
        val serial = BigInteger(63, SecureRandom()).abs().let {
            if (it == BigInteger.ZERO) BigInteger.ONE else it
        }
        val sha256WithRsaAlgId = derSequence(
            derOid(byteArrayOf(0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 0x0D, 0x01, 0x01, 0x0B)),
            byteArrayOf(0x05, 0x00) // NULL
        )
        val cnAttr = derSet(
            derSequence(
                derOid(byteArrayOf(0x55, 0x04, 0x03)), // CN
                derUtf8String(commonName)
            )
        )
        val dnName = derSequence(cnAttr)
        val validity = derSequence(
            derUtcTime("240101000000Z"),
            derUtcTime("491231235959Z")
        )
        val tbs = derSequence(
            derExplicit(0, derInteger(BigInteger.valueOf(2))), // v3
            derInteger(serial),
            sha256WithRsaAlgId,
            dnName,
            validity,
            dnName,
            kp.public.encoded
        )
        val sig = Signature.getInstance("SHA256withRSA").apply {
            initSign(kp.private)
            update(tbs)
        }.sign()

        return derSequence(
            tbs,
            sha256WithRsaAlgId,
            derBitString(sig)
        )
    }

    private fun derLength(len: Int): ByteArray {
        return when {
            len < 128 -> byteArrayOf(len.toByte())
            len < 256 -> byteArrayOf(0x81.toByte(), len.toByte())
            len < 65536 -> byteArrayOf(0x82.toByte(), (len shr 8).toByte(), len.toByte())
            else -> byteArrayOf(
                0x83.toByte(),
                (len shr 16).toByte(),
                (len shr 8).toByte(),
                len.toByte()
            )
        }
    }

    private fun derTag(tag: Int, vararg chunks: ByteArray): ByteArray {
        val body = ByteArrayOutputStream()
        chunks.forEach { body.write(it) }
        val payload = body.toByteArray()
        val out = ByteArrayOutputStream()
        out.write(tag)
        out.write(derLength(payload.size))
        out.write(payload)
        return out.toByteArray()
    }

    private fun derSequence(vararg items: ByteArray): ByteArray = derTag(0x30, *items)
    private fun derSet(vararg items: ByteArray): ByteArray = derTag(0x31, *items)
    private fun derExplicit(tagNum: Int, inner: ByteArray): ByteArray = derTag(0xA0 or tagNum, inner)
    private fun derInteger(value: BigInteger): ByteArray = derTag(0x02, value.toByteArray())
    private fun derOid(oidBytes: ByteArray): ByteArray = derTag(0x06, oidBytes)
    private fun derUtf8String(value: String): ByteArray = derTag(0x0C, value.toByteArray(Charsets.UTF_8))
    private fun derUtcTime(value: String): ByteArray = derTag(0x17, value.toByteArray(Charsets.US_ASCII))
    private fun derBitString(bytes: ByteArray): ByteArray = derTag(0x03, byteArrayOf(0x00) + bytes)
}
