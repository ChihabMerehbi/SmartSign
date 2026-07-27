package com.android.securesigningportal

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.*
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import javax.security.auth.x500.X500Principal

sealed class CryptoError(message: String) : Exception(message) {
    class KeyGenerationFailed(msg: String)   : CryptoError("Key generation failed: $msg")
    class CsrBuildingFailed(msg: String)     : CryptoError("CSR build failed: $msg")
    class SigningFailed(msg: String)         : CryptoError("Signing failed: $msg")
    class Pkcs7BuildingFailed(msg: String)   : CryptoError("PKCS#7 build failed: $msg")
    class CertificateLoadFailed(msg: String) : CryptoError("Certificate error: $msg")
    object KeyNotFound                       : CryptoError("Signing key not found in Android Keystore.")
}

class CryptoService private constructor() {

    companion object {
        val shared = CryptoService()
        private const val KEYSTORE_PROVIDER  = "AndroidKeyStore"
        private const val SE_KEY_ALIAS       = "com.fyp54.signingKey"
        private const val IMPORTED_KEY_ALIAS = "com.fyp54.importedSigningKey"
        private const val CERT_ALIAS         = "com.fyp54.signingCert"
        private const val PREFS_NAME         = "crypto_prefs"
        private const val KEY_SOURCE_PREF    = "keySource"
        private const val CERT_PEM_PREF      = "cert_pem"
    }

    private var prefs: android.content.SharedPreferences? = null

    fun initContext(context: Context) {
        if (prefs == null) {
            prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
    }

    val isImported: Boolean
        get() = prefs?.getString(KEY_SOURCE_PREF, "se") == "imported"

    private fun keyStore(): KeyStore =
        KeyStore.getInstance(KEYSTORE_PROVIDER).also { it.load(null) }

    /**
     * Generate or load ECDSA P-256 key in Android Keystore.
     * setUserAuthenticationRequired is FALSE — biometric gating at the key level
     * blocks all background operations (CSR generation, cert request on login).
     * The key remains hardware-backed (TEE/StrongBox). Sign operations in
     * RequestsViewModel can add a BiometricPrompt at the UI level if desired.
     */
    @Throws(CryptoError::class)
    fun generateOrLoadKeyPair(): PrivateKey {
        loadSEPrivateKey()?.let { return it }
        return try {
            val spec = KeyGenParameterSpec.Builder(
                SE_KEY_ALIAS,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
            )
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .setUserAuthenticationRequired(false)
                .build()
            val kg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE_PROVIDER)
            kg.initialize(spec)
            kg.generateKeyPair().private
        } catch (e: Exception) {
            throw CryptoError.KeyGenerationFailed(e.message ?: "unknown")
        }
    }

    fun loadPrivateKey(): PrivateKey? =
        if (isImported) loadImportedPrivateKey() else loadSEPrivateKey()

    private fun loadSEPrivateKey(): PrivateKey? =
        runCatching { keyStore().getKey(SE_KEY_ALIAS, null) as? PrivateKey }.getOrNull()

    private fun loadImportedPrivateKey(): PrivateKey? =
        runCatching { keyStore().getKey(IMPORTED_KEY_ALIAS, null) as? PrivateKey }.getOrNull()

    fun hasImportedKey(): Boolean =
        runCatching { keyStore().containsAlias(IMPORTED_KEY_ALIAS) }.getOrDefault(false)

    fun deleteKeyPair() {
        runCatching { keyStore().deleteEntry(SE_KEY_ALIAS) }
        runCatching { keyStore().deleteEntry(IMPORTED_KEY_ALIAS) }
        prefs?.edit()?.remove(KEY_SOURCE_PREF)?.apply()
    }

    @Throws(CryptoError::class)
    fun importPFX(data: ByteArray, password: String): Pair<PrivateKey, X509Certificate> {
        val pfxStore = try {
            KeyStore.getInstance("PKCS12").also { it.load(data.inputStream(), password.toCharArray()) }
        } catch (e: Exception) {
            val msg = if (e.message?.contains("password", ignoreCase = true) == true ||
                e.message?.contains("mac", ignoreCase = true) == true)
                "Wrong password for PFX file."
            else "Could not open PFX file: ${e.message}"
            throw CryptoError.CertificateLoadFailed(msg)
        }

        val alias = pfxStore.aliases().asSequence().firstOrNull()
            ?: throw CryptoError.CertificateLoadFailed("No signing identity found in PFX file.")

        val privateKey = (pfxStore.getKey(alias, password.toCharArray()) as? PrivateKey)
            ?: throw CryptoError.CertificateLoadFailed("Could not extract private key from PFX.")
        val cert = (pfxStore.getCertificate(alias) as? X509Certificate)
            ?: throw CryptoError.CertificateLoadFailed("Could not extract certificate from PFX.")

        // Store the imported key in the IMPORTED slot ONLY.
        // The current SE key + cert are NOT deleted here — they are preserved so that:
        //   1. The CN ownership check (AuthViewModel) can still compare against the current user.
        //   2. If the backend rejects, rollbackImport() can restore canSign without re-generating.
        // Deletion of the old identity happens ONLY in commitImport(), called after ALL checks pass.
        try {
            // Clean out any stale imported slot first (in case a previous import was rolled back)
            runCatching { keyStore().deleteEntry(IMPORTED_KEY_ALIAS) }

            val importStore = KeyStore.getInstance(KEYSTORE_PROVIDER).also { it.load(null) }
            importStore.setKeyEntry(IMPORTED_KEY_ALIAS, privateKey, null, arrayOf(cert))
        } catch (e: Exception) {
            throw CryptoError.CertificateLoadFailed("Failed to store imported key in Keystore: ${e.message}")
        }

        // Do NOT store cert or flip keySource yet — commitImport() does that after all checks pass.
        return Pair(privateKey, cert)
    }

    /**
     * Called by AuthViewModel AFTER all checks pass (CN match + backend acceptance).
     * This is the single point where the old SE identity is wiped and replaced by the
     * imported cert. Mirrors iOS CryptoService.commitImport().
     */
    @Throws(CryptoError::class)
    fun commitImport(importedCert: X509Certificate) {
        // 1. Wipe old SE key + cert now that every check has passed
        runCatching { keyStore().deleteEntry(SE_KEY_ALIAS) }
        deleteCertificate()   // clears CERT_PEM_PREF + metadata

        // 2. Promote imported cert to the main cert slot
        storeCertificate(derToPEM(importedCert.encoded))

        // 3. Flip keySource to imported
        prefs?.edit()?.putString(KEY_SOURCE_PREF, "imported")?.apply()
    }

    /**
     * Called on import rollback — only removes the imported key slot.
     * SE key + cert remain intact so the user stays in a valid signing state.
     * Mirrors iOS CryptoService.deleteImportedKey().
     */
    fun deleteImportedKey() {
        runCatching { keyStore().deleteEntry(IMPORTED_KEY_ALIAS) }
        prefs?.edit()?.putString(KEY_SOURCE_PREF, "se")?.apply()
    }

    @Throws(CryptoError::class)
    fun storeCertificate(certPEM: String) {
        prefs?.edit()?.putString(CERT_PEM_PREF, certPEM)?.apply()
            ?: throw CryptoError.CertificateLoadFailed("SharedPreferences not initialised.")
    }

    fun loadCertificatePEM(): String? = prefs?.getString(CERT_PEM_PREF, null)

    fun loadCertificate(): X509Certificate? {
        val pem = loadCertificatePEM() ?: return null
        return runCatching {
            val der = pemToDER(pem) ?: return null
            java.security.cert.CertificateFactory
                .getInstance("X.509")
                .generateCertificate(der.inputStream()) as X509Certificate
        }.getOrNull()
    }

    fun hasCertificate(): Boolean = loadCertificatePEM() != null

    fun storedCertSerialNumber(): String? {
        val cert = loadCertificate() ?: return null
        val hex = cert.serialNumber.toString(16).uppercase()
        val stripped = hex.trimStart('0')
        return stripped.ifEmpty { "0" }
    }

    fun deleteCertificate() {
        prefs?.edit()?.remove(CERT_PEM_PREF)?.apply()
    }

    @Throws(CryptoError::class)
    fun buildCSR(privateKey: PrivateKey, email: String, commonName: String): String {
        val ks = keyStore()
        val publicKey: PublicKey = when {
            isImported -> {
                (ks.getCertificate(IMPORTED_KEY_ALIAS) as? X509Certificate)?.publicKey
                    ?: throw CryptoError.CsrBuildingFailed("Cannot load imported public key")
            }
            else -> {
                (ks.getCertificate(SE_KEY_ALIAS) as? X509Certificate)?.publicKey
                    ?: run {
                        val kf = KeyFactory.getInstance("EC")
                        val spec = kf.getKeySpec(privateKey, java.security.spec.ECPublicKeySpec::class.java)
                        kf.generatePublic(spec)
                    }
            }
        }

        val pubKeyBytes: ByteArray = when {
            publicKey.format == "X.509" -> {
                extractECPublicKeyBytes(publicKey.encoded)
                    ?: throw CryptoError.CsrBuildingFailed("Cannot extract EC point from public key")
            }
            else -> throw CryptoError.CsrBuildingFailed("Unexpected public key format: ${publicKey.format}")
        }

        val ecPublicKeyOID = byteArrayOf(0x2A.toByte(), 0x86.toByte(), 0x48.toByte(),
            0xCE.toByte(), 0x3D.toByte(), 0x02.toByte(), 0x01.toByte())
        val prime256v1OID  = byteArrayOf(0x2A.toByte(), 0x86.toByte(), 0x48.toByte(),
            0xCE.toByte(), 0x3D.toByte(), 0x03.toByte(), 0x01.toByte(), 0x07.toByte())

        val spki      = seq(seq(oid(ecPublicKeyOID) + oid(prime256v1OID)) + bitString(byteArrayOf(0x00) + pubKeyBytes))
        val subjectDN = buildSubjectDN(commonName, "Fyp54", "LB")
        val csrInfo   = seq(tlv(0x02, byteArrayOf(0x00)) + subjectDN + spki + tlv(0xA0, byteArrayOf()))
        val signature = sign(csrInfo, privateKey)

        val ecdsaSHA256OID = byteArrayOf(0x2A.toByte(), 0x86.toByte(), 0x48.toByte(),
            0xCE.toByte(), 0x3D.toByte(), 0x04.toByte(), 0x03.toByte(), 0x02.toByte())
        val csr = seq(csrInfo + seq(oid(ecdsaSHA256OID)) + bitString(byteArrayOf(0x00) + signature))

        val b64 = Base64.encodeToString(csr, Base64.DEFAULT).trim()
        return "-----BEGIN CERTIFICATE REQUEST-----\n$b64\n-----END CERTIFICATE REQUEST-----"
    }

    /** Sign data — SE key uses ECDSA SHA-256, imported key uses RSA PKCS1v15 SHA-256. */
    @Throws(CryptoError::class)
    fun sign(data: ByteArray, privateKey: PrivateKey): ByteArray {
        return try {
            val algorithm = if (isImported) "SHA256withRSA" else "SHA256withECDSA"
            val sig = Signature.getInstance(algorithm)
            sig.initSign(privateKey)
            sig.update(data)
            sig.sign()
        } catch (e: Exception) {
            throw CryptoError.SigningFailed(e.message ?: "Signature failed")
        }
    }

    @Throws(CryptoError::class)
    fun buildPKCS7(content: ByteArray, privateKey: PrivateKey, certificate: X509Certificate): ByteArray {
        val oidSignedData = byteArrayOf(0x2A.toByte(), 0x86.toByte(), 0x48.toByte(), 0x86.toByte(),
            0xF7.toByte(), 0x0D.toByte(), 0x01.toByte(), 0x07.toByte(), 0x02.toByte())
        val oidData = byteArrayOf(0x2A.toByte(), 0x86.toByte(), 0x48.toByte(), 0x86.toByte(),
            0xF7.toByte(), 0x0D.toByte(), 0x01.toByte(), 0x07.toByte(), 0x01.toByte())
        val oidSHA256 = byteArrayOf(0x60.toByte(), 0x86.toByte(), 0x48.toByte(), 0x01.toByte(),
            0x65.toByte(), 0x03.toByte(), 0x04.toByte(), 0x02.toByte(), 0x01.toByte())
        val oidSignatureAlg: ByteArray = if (isImported)
            byteArrayOf(0x2A.toByte(), 0x86.toByte(), 0x48.toByte(), 0x86.toByte(),
                0xF7.toByte(), 0x0D.toByte(), 0x01.toByte(), 0x01.toByte(), 0x0B.toByte())
        else
            byteArrayOf(0x2A.toByte(), 0x86.toByte(), 0x48.toByte(), 0xCE.toByte(),
                0x3D.toByte(), 0x04.toByte(), 0x03.toByte(), 0x02.toByte())

        // OIDs for signed attributes (RFC 5652)
        val oidContentType   = byteArrayOf(0x2A.toByte(), 0x86.toByte(), 0x48.toByte(), 0x86.toByte(),
            0xF7.toByte(), 0x0D.toByte(), 0x01.toByte(), 0x09.toByte(), 0x03.toByte())
        val oidSigningTime   = byteArrayOf(0x2A.toByte(), 0x86.toByte(), 0x48.toByte(), 0x86.toByte(),
            0xF7.toByte(), 0x0D.toByte(), 0x01.toByte(), 0x09.toByte(), 0x05.toByte())
        val oidMessageDigest = byteArrayOf(0x2A.toByte(), 0x86.toByte(), 0x48.toByte(), 0x86.toByte(),
            0xF7.toByte(), 0x0D.toByte(), 0x01.toByte(), 0x09.toByte(), 0x04.toByte())

        // SHA-256 digest of content
        val hashBytes = java.security.MessageDigest.getInstance("SHA-256").digest(content)

        // UTCTime: YYMMDDHHMMSSZ
        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
        val utcTimeStr = "%02d%02d%02d%02d%02d%02dZ".format(
            cal.get(java.util.Calendar.YEAR) % 100,
            cal.get(java.util.Calendar.MONTH) + 1,
            cal.get(java.util.Calendar.DAY_OF_MONTH),
            cal.get(java.util.Calendar.HOUR_OF_DAY),
            cal.get(java.util.Calendar.MINUTE),
            cal.get(java.util.Calendar.SECOND)
        )
        val utcTimeEncoded = tlv(0x17, utcTimeStr.toByteArray(Charsets.US_ASCII))

        // Build signedAttrs
        val contentTypeAttr   = seq(oid(oidContentType)   + setOf(oid(oidData)))
        val signingTimeAttr   = seq(oid(oidSigningTime)   + setOf(utcTimeEncoded))
        val messageDigestAttr = seq(oid(oidMessageDigest) + setOf(tlv(0x04, hashBytes)))
        val signedAttrsContent    = contentTypeAttr + signingTimeAttr + messageDigestAttr
        val signedAttrsForSigning = tlv(0x31, signedAttrsContent)  // SET tag for signing per RFC 5652
        val signedAttrsForEmbed   = tlv(0xA0, signedAttrsContent)  // [0] IMPLICIT for embedding

        val signature       = sign(signedAttrsForSigning, privateKey)
        val sha256AlgID     = seq(oid(oidSHA256) + byteArrayOf(0x05, 0x00))
        val issuerAndSerial = seq(certificate.issuerX500Principal.encoded + tlv(0x02, certificate.serialNumber.toByteArray()))
        val signerInfo      = seq(
            tlv(0x02, byteArrayOf(0x01)) +
                    issuerAndSerial +
                    sha256AlgID +
                    signedAttrsForEmbed +
                    seq(oid(oidSignatureAlg)) +
                    tlv(0x04, signature)
        )
        val signedData = seq(
            tlv(0x02, byteArrayOf(0x01)) +
                    setOf(sha256AlgID) +
                    seq(oid(oidData) + tlv(0xA0, tlv(0x04, content))) +
                    tlv(0xA0, certificate.encoded) +
                    setOf(signerInfo)
        )
        return seq(oid(oidSignedData) + tlv(0xA0, signedData))
    }

    fun sha256Hex(data: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }

    fun pemToDER(pem: String): ByteArray? {
        val base64 = pem.replace("\r\n", "\n").replace("\r", "\n").trim()
            .split("\n").filter { !it.startsWith("-----") && it.isNotBlank() }.joinToString("").trim()
        return runCatching { Base64.decode(base64, Base64.DEFAULT) }.getOrNull()
    }

    fun derToPEM(der: ByteArray): String {
        val b64 = Base64.encodeToString(der, Base64.DEFAULT).trim()
        return "-----BEGIN CERTIFICATE-----\n$b64\n-----END CERTIFICATE-----"
    }

    private fun derLen(len: Int): ByteArray = when {
        len < 0x80  -> byteArrayOf(len.toByte())
        len < 0x100 -> byteArrayOf(0x81.toByte(), len.toByte())
        else        -> byteArrayOf(0x82.toByte(), (len shr 8).toByte(), (len and 0xFF).toByte())
    }

    private fun tlv(tag: Int, value: ByteArray): ByteArray =
        byteArrayOf(tag.toByte()) + derLen(value.size) + value

    private fun tlv(tag: Int, value: List<Byte>): ByteArray = tlv(tag, value.toByteArray())
    private fun seq(value: ByteArray): ByteArray = tlv(0x30, value)
    private fun setOf(items: ByteArray): ByteArray = tlv(0x31, items)
    private fun oid(bytes: ByteArray): ByteArray = tlv(0x06, bytes)
    private fun bitString(bytes: ByteArray): ByteArray = tlv(0x03, bytes)
    private fun utf8Str(s: String): ByteArray = tlv(0x0C, s.toByteArray(Charsets.UTF_8))

    private fun rdn(oidBytes: ByteArray, value: String): ByteArray =
        setOf(seq(oid(oidBytes) + utf8Str(value)))

    private fun buildSubjectDN(commonName: String, org: String, country: String): ByteArray =
        seq(rdn(byteArrayOf(0x55, 0x04, 0x03), commonName) +
                rdn(byteArrayOf(0x55, 0x04, 0x0A), org) +
                rdn(byteArrayOf(0x55, 0x04, 0x06), country))

    private fun extractECPublicKeyBytes(spkiDER: ByteArray): ByteArray? {
        return runCatching {
            var pos = 0
            if (spkiDER[pos++] != 0x30.toByte()) return null
            val outerPair = readLength(spkiDER, pos); pos = outerPair.second
            if (spkiDER[pos] != 0x30.toByte()) return null; pos++
            val algPair = readLength(spkiDER, pos)
            pos = algPair.second + algPair.first
            if (spkiDER[pos++] != 0x03.toByte()) return null
            val bitPair = readLength(spkiDER, pos)
            pos = bitPair.second + 1 // skip unused-bits byte
            spkiDER.copyOfRange(pos, pos + bitPair.first - 1)
        }.getOrNull()
    }

    private fun readLength(data: ByteArray, startPos: Int): Pair<Int, Int> {
        var pos = startPos
        val first = data[pos++].toInt() and 0xFF
        return if (first < 0x80) Pair(first, pos)
        else {
            val nBytes = first and 0x7F
            var len = 0
            repeat(nBytes) { len = (len shl 8) or (data[pos++].toInt() and 0xFF) }
            Pair(len, pos)
        }
    }

    private operator fun ByteArray.plus(other: ByteArray): ByteArray {
        val result = ByteArray(size + other.size)
        System.arraycopy(this, 0, result, 0, size)
        System.arraycopy(other, 0, result, size, other.size)
        return result
    }
}