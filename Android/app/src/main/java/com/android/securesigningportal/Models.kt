package com.android.securesigningportal

import com.google.gson.annotations.SerializedName
import java.text.SimpleDateFormat
import java.util.*

// MARK: - User Profile
data class UserProfile(
    val id: Int,
    @SerializedName("firebase_uid")   val firebaseUid: String,
    val email: String?,
    val username: String,
    val provider: String?,
    @SerializedName("provider_display") val providerDisplay: String,
    @SerializedName("avatar_letter")    val avatarLetter: String,
    @SerializedName("display_name")     val displayName: String?,
    @SerializedName("is_blacklisted")   val isBlacklisted: Boolean,
    @SerializedName("blacklisted_at")   val blacklistedAt: String?,
    @SerializedName("created_at")       val createdAt: String
)

// MARK: - Signing Request
data class SigningRequest(
    val id: Int,
    val content: String,
    val summary: String,
    val status: String,
    @SerializedName("created_at") val createdAt: String,
    @SerializedName("updated_at") val updatedAt: String
) {
    val formattedDate: String get() = formatDate(createdAt)
    val formattedUpdatedDate: String get() = formatDate(updatedAt)

    private fun formatDate(raw: String): String {
        return try {
            val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.getDefault())

            val date = parser.parse(raw) ?: return raw
            val display = SimpleDateFormat("dd/MM/yyyy - HH:mm:ss", Locale.getDefault())
            display.format(date)
        } catch (e: Exception) {
            raw
        }
    }
}

// MARK: - API Responses
data class ProfileResponse(
    val status: String,
    val profile: UserProfile
)

data class RequestsResponse(
    val status: String,
    val requests: List<SigningRequest>
)

data class GenericResponse(
    val status: String,
    val message: String?
)

data class RegisterResponse(
    val status: String,
    @SerializedName("session_token") val sessionToken: String,
    @SerializedName("backup_codes")  val backupCodes: List<String>
)

data class RecoverResponse(
    val status: String,
    val message: String?,
    @SerializedName("session_token") val sessionToken: String?
)

// MARK: - Certificate & Signature Responses

data class CertificateResponse(
    val status: String,
    val certificate: String?,
    @SerializedName("serial_number") val serialNumber: String?,
    @SerializedName("issued_at")     val issuedAt: String?,
    @SerializedName("expires_at")    val expiresAt: String?
)

data class SignatureResponse(
    val status: String,
    @SerializedName("pkcs7_b64")        val pkcs7B64: String?,
    @SerializedName("content_hash")     val contentHash: String?,
    val verified: Boolean?,
    @SerializedName("signed_at")        val signedAt: String?,
    val certificate: String?,
    @SerializedName("serial_number")    val serialNumber: String?,
    @SerializedName("expires_at")       val expiresAt: String?,
    @SerializedName("signature_format") val signatureFormat: String?
)

data class ImportCertResponse(
    val status: String,
    @SerializedName("serial_number") val serialNumber: String,
    @SerializedName("expires_at")    val expiresAt: String
)

// Internal error wrapper
data class FastApiError(
    val detail: String
)