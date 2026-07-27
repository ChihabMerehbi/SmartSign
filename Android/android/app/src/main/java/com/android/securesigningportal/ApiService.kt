package com.android.securesigningportal

import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

class ApiService private constructor() {

    companion object {
        val shared = ApiService()
        const val BASE_URL = "https://192.168.1.104:8000"
    }

    var sessionToken: String? = null
        private set

    fun setSessionToken(token: String?) { sessionToken = token }

    private val gson = Gson()
    private val client = buildClient()

    suspend fun getProfile(token: String): UserProfile {
        val data = request(path = "/profile", method = "GET", token = token)
        return gson.fromJson(data, ProfileResponse::class.java).profile
    }

    suspend fun getRequests(token: String): List<SigningRequest> {
        val data = request(path = "/requests", method = "GET", token = token)
        return gson.fromJson(data, RequestsResponse::class.java).requests
    }

    suspend fun updateRequestStatus(requestId: Int, status: String, token: String) {
        request(
            path = "/requests/$requestId/status",
            method = "PATCH",
            token = token,
            body = mapOf("status" to status)
        )
    }

    suspend fun registerUser(token: String): RegisterResponse {
        val previous = sessionToken
        sessionToken = null
        return try {
            val data = request(path = "/register", method = "POST", token = token)
            gson.fromJson(data, RegisterResponse::class.java)
        } finally {
            sessionToken = previous
        }
    }

    suspend fun reportCompromised(token: String) {
        request(path = "/report-compromised", method = "POST", token = token)
    }

    suspend fun logout(token: String) {
        request(path = "/logout", method = "POST", token = token)
    }

    suspend fun recoverAccount(token: String, backupKey: String): RecoverResponse {
        val data = request(
            path = "/recover-account",
            method = "POST",
            token = token,
            body = mapOf("backup_key" to backupKey)
        )
        return gson.fromJson(data, RecoverResponse::class.java)
    }

    suspend fun resetPassword(email: String, backupKey: String, newPassword: String): String {
        val data = request(
            path = "/reset-password",
            method = "POST",
            token = "",
            body = mapOf(
                "email" to email,
                "backup_key" to backupKey,
                "new_password" to newPassword
            )
        )
        return gson.fromJson(data, GenericResponse::class.java).message
            ?: "Password reset successfully."
    }

    // MARK: - Certificate & Signature endpoints

    suspend fun requestCertificate(csrPEM: String, token: String, force: Boolean = false): String {
        val data = request(
            path = "/request-certificate",
            method = "POST",
            token = token,
            body = mapOf("csr_pem" to csrPEM, "force" to force)
        )
        data class Resp(val status: String, val certificate: String)
        return gson.fromJson(data, Resp::class.java).certificate
    }

    suspend fun getCertificate(token: String): CertificateResponse {
        val data = request(path = "/certificate", method = "GET", token = token)
        return gson.fromJson(data, CertificateResponse::class.java)
    }

    suspend fun validateCertificate(token: String): Boolean {
        data class ValidateResponse(val valid: Boolean, val reason: String?)
        val data = request(path = "/validate-certificate", method = "GET", token = token)
        return gson.fromJson(data, ValidateResponse::class.java).valid
    }

    suspend fun isCertificateRevoked(serial: String, token: String): Boolean {
        data class RevokedResponse(val revoked: Boolean)
        val data = request(path = "/certificate/is-revoked?serial=$serial", method = "GET", token = token)
        return gson.fromJson(data, RevokedResponse::class.java).revoked
    }

    suspend fun revokeMyCertificate(token: String) {
        request(path = "/revoke-my-certificate", method = "POST", token = token)
    }

    suspend fun importCertificate(certPEM: String, token: String): ImportCertResponse {
        val data = request(
            path = "/import-certificate",
            method = "POST",
            token = token,
            body = mapOf("cert_pem" to certPEM)
        )
        return gson.fromJson(data, ImportCertResponse::class.java)
    }

    suspend fun submitSignature(
        requestId: Int,
        pkcs7B64: String,
        contentHash: String,
        token: String,
        signatureFormat: String = "pkcs7"
    ): Int {
        val data = request(
            path = "/submit-signature",
            method = "POST",
            token = token,
            body = mapOf(
                "request_id"       to requestId,
                "pkcs7_b64"        to pkcs7B64,
                "content_hash"     to contentHash,
                "signature_format" to signatureFormat
            )
        )
        data class Resp(val status: String, val signature_id: Int)
        return gson.fromJson(data, Resp::class.java).signature_id
    }

    suspend fun getSignature(requestId: Int, token: String): SignatureResponse {
        val data = request(path = "/signature/$requestId", method = "GET", token = token)
        return gson.fromJson(data, SignatureResponse::class.java)
    }

    suspend fun checkConnectivity() {
        request(path = "/", method = "GET", token = "")
    }

    suspend fun registerDeviceToken(fcmToken: String, firebaseIdToken: String) = withContext(Dispatchers.IO) {
        val jsonType = "application/json".toMediaType()
        val body = JSONObject(mapOf(
            "fcm_token" to fcmToken,
            "platform" to "android"
        )).toString().toRequestBody(jsonType)

        val req = Request.Builder()
            .url("$BASE_URL/register-device-token")
            .post(body)
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer $firebaseIdToken")
            .header("X-Session-Token", sessionToken ?: "")
            .header("X-Platform", "mobile")
            .build()

        val response = client.newCall(req).execute()
        if (!response.isSuccessful) {
            val responseBody = response.body?.string() ?: ""
            val detail = try {
                gson.fromJson(responseBody, FastApiError::class.java).detail
            } catch (e: Exception) {
                "Failed to register device token (${response.code})"
            }
            throw ApiException(detail)
        }
    }
    private suspend fun request(
        path: String,
        method: String,
        token: String,
        body: Map<String, Any>? = null
    ): String = withContext(Dispatchers.IO) {

        val jsonType = "application/json".toMediaType()

        val requestBody: RequestBody? = when {
            method == "GET" -> null
            body != null -> JSONObject(body).toString().toRequestBody(jsonType)
            else -> "{}".toRequestBody(jsonType)
        }

        val req = Request.Builder()
            .url(BASE_URL + path)
            .method(method, requestBody)
            .header("Content-Type", "application/json")
            .header("X-Platform", "mobile")
            .apply {
                if (token.isNotEmpty()) header("Authorization", "Bearer $token")
                sessionToken?.let { header("X-Session-Token", it) }
            }
            .build()

        try {
            val response = client.newCall(req).execute()
            val responseBody = response.body?.string() ?: ""

            if (response.isSuccessful) return@withContext responseBody

            val detail = try {
                gson.fromJson(responseBody, FastApiError::class.java).detail
            } catch (e: Exception) {
                "Server error (${response.code})"
            }

            if (response.code == 401) {
                val msg = detail.lowercase()
                val isSessionError = msg.contains("session expired") ||
                        msg.contains("session not found")
                AppEvents.post(
                    if (isSessionError) AppEvent.SessionExpired
                    else AppEvent.SessionInvalidated
                )
            }

            throw ApiException(detail)

        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("API_DEBUG", "Connection failed: ${e.javaClass.name}: ${e.message}")
            android.util.Log.e("API_DEBUG", "Cause: ${e.cause?.message}")
            AppEvents.post(AppEvent.ServerUnavailable)
            throw ApiException("Servers unavailable.")
        }
    }

    private fun buildClient(): OkHttpClient {
        // Self-signed cert bypass — mirrors iOS SelfSignedCertDelegate (dev only).
        // In production, remove this and use a real trusted certificate.
        val trustAllCerts = arrayOf<javax.net.ssl.TrustManager>(object : javax.net.ssl.X509TrustManager {
            override fun checkClientTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) {}
            override fun checkServerTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) {}
            override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = arrayOf()
        })
        val sslContext = javax.net.ssl.SSLContext.getInstance("SSL")
        sslContext.init(null, trustAllCerts, java.security.SecureRandom())
        return OkHttpClient.Builder()
            .sslSocketFactory(sslContext.socketFactory, trustAllCerts[0] as javax.net.ssl.X509TrustManager)
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }
}

class ApiException(val detail: String) : Exception(detail)

sealed class AppEvent {
    object ServerUnavailable : AppEvent()
    object SessionInvalidated : AppEvent()
    object SessionExpired : AppEvent()
}

object AppEvents {
    private val _events = kotlinx.coroutines.flow.MutableSharedFlow<AppEvent>(
        extraBufferCapacity = 8
    )
    val events: kotlinx.coroutines.flow.SharedFlow<AppEvent> = _events

    fun post(event: AppEvent) {
        _events.tryEmit(event)
    }
}