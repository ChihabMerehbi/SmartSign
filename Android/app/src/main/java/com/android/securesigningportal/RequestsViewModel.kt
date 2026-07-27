package com.android.securesigningportal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*
import kotlinx.coroutines.tasks.await

class RequestsViewModel : ViewModel() {

    private val _requests = MutableStateFlow<List<SigningRequest>>(emptyList())
    val requests: StateFlow<List<SigningRequest>> = _requests.asStateFlow()

    private val _isLoading = MutableStateFlow(true)  // true until first fetch completes
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _multiSignProgress = MutableStateFlow<String?>(null)
    val multiSignProgress: StateFlow<String?> = _multiSignProgress.asStateFlow()

    private val ws = WebSocketService.shared

    // MARK: - Computed lists (mirrors iOS computed vars)
    val pendingRequests: List<SigningRequest>
        get() = _requests.value.filter { it.status == "pending" }

    val historyRequests: List<SigningRequest>
        get() = _requests.value
            .filter { it.status == "accepted" || it.status == "rejected" }
            .sortedByDescending { it.id }

    init {
        // Mirror iOS WebSocket callbacks
        ws.onNewRequest = { req ->
            if (_requests.value.none { it.id == req.id }) {
                _requests.update { listOf(req) + it }
            }
        }
        ws.onStatusUpdate = { updated ->
            _requests.update { list ->
                list.map { if (it.id == updated.id) updated else it }
            }
        }
    }

    // MARK: - Lifecycle (called from MainFragment)
    fun startLive() {
        ws.connect()
        fetchRequests()
    }

    fun stopLive() {
        ws.disconnect()
    }

    // MARK: - Fetch
    fun fetchRequests() {
        val user = FirebaseAuth.getInstance().currentUser ?: return
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            try {
                val token = user.getIdToken(false).await().token ?: return@launch
                _requests.value = ApiService.shared.getRequests(token)
            } catch (e: ApiException) {
                _errorMessage.value = e.detail
            } catch (_: Exception) {
                _errorMessage.value = "Failed to load requests."
            }
            _isLoading.value = false
        }
    }

    // MARK: - Accept / Reject
    fun rejectRequest(request: SigningRequest) = updateStatus(request, "rejected")

    /** Accept — full signing flow mirroring iOS RequestsViewModel.acceptRequest */
    fun acceptRequest(request: SigningRequest) {
        val user = FirebaseAuth.getInstance().currentUser ?: return
        val crypto = CryptoService.shared

        viewModelScope.launch {
            val signingFormat = android.preference.PreferenceManager
                .getDefaultSharedPreferences(AppContext.get())
                ?.getString("signingFormat", "pkcs7") ?: "pkcs7"

            try {
                val privateKey = crypto.loadPrivateKey()
                if (privateKey == null) {
                    _errorMessage.value = "Signing key not found. Please re-login to set up your signing certificate."
                    return@launch
                }
                val certificate = crypto.loadCertificate()
                if (certificate == null) {
                    _errorMessage.value = "Certificate not found. Please re-login to restore your signing certificate."
                    return@launch
                }

                val contentData = request.content.toByteArray(Charsets.UTF_8)
                val contentHash = crypto.sha256Hex(contentData)

                val pkcs7B64: String = if (signingFormat == "raw") {
                    android.util.Base64.encodeToString(
                        crypto.sign(contentData, privateKey), android.util.Base64.DEFAULT
                    ).trim()
                } else {
                    android.util.Base64.encodeToString(
                        crypto.buildPKCS7(contentData, privateKey, certificate), android.util.Base64.DEFAULT
                    ).trim()
                }

                val token = user.getIdToken(false).await().token ?: return@launch
                ApiService.shared.submitSignature(
                    requestId = request.id, pkcs7B64 = pkcs7B64,
                    contentHash = contentHash, token = token, signatureFormat = signingFormat
                )

                _requests.update { list ->
                    list.map { req ->
                        if (req.id == request.id) SigningRequest(
                            id = request.id, content = request.content, summary = request.summary,
                            status = "accepted", createdAt = request.createdAt,
                            updatedAt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.getDefault()).format(Date())
                        ) else req
                    }
                }
            } catch (e: ApiException) {
                _errorMessage.value = e.detail
            } catch (e: Exception) {
                _errorMessage.value = "Signing failed: ${e.message}"
            }
        }
    }

    /** Sign multiple requests — mirrors iOS acceptMultipleRequests. */
    fun acceptMultipleRequests(selectedRequests: List<SigningRequest>) {
        val user = FirebaseAuth.getInstance().currentUser ?: return
        val crypto = CryptoService.shared

        viewModelScope.launch {
            val signingFormat = android.preference.PreferenceManager
                .getDefaultSharedPreferences(AppContext.get())
                ?.getString("signingFormat", "pkcs7") ?: "pkcs7"

            val privateKey = crypto.loadPrivateKey() ?: run {
                _errorMessage.value = "Signing key not found."; return@launch
            }
            val certificate = crypto.loadCertificate() ?: run {
                _errorMessage.value = "Certificate not found."; return@launch
            }

            val total = selectedRequests.size
            var successCount = 0

            for ((index, request) in selectedRequests.withIndex()) {
                _multiSignProgress.value = "Signing ${index + 1} of $total..."
                try {
                    val contentData = request.content.toByteArray(Charsets.UTF_8)
                    val contentHash = crypto.sha256Hex(contentData)
                    val pkcs7B64: String = if (signingFormat == "raw") {
                        android.util.Base64.encodeToString(
                            crypto.sign(contentData, privateKey), android.util.Base64.DEFAULT
                        ).trim()
                    } else {
                        android.util.Base64.encodeToString(
                            crypto.buildPKCS7(contentData, privateKey, certificate), android.util.Base64.DEFAULT
                        ).trim()
                    }
                    val token = user.getIdToken(false).await().token ?: continue
                    ApiService.shared.submitSignature(
                        requestId = request.id, pkcs7B64 = pkcs7B64,
                        contentHash = contentHash, token = token, signatureFormat = signingFormat
                    )
                    _requests.update { list ->
                        list.map { req ->
                            if (req.id == request.id) SigningRequest(
                                id = request.id, content = request.content, summary = request.summary,
                                status = "accepted", createdAt = request.createdAt,
                                updatedAt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.getDefault()).format(Date())
                            ) else req
                        }
                    }
                    successCount++
                } catch (e: ApiException) {
                    _errorMessage.value = "REQ-${request.id} failed: ${e.detail}"
                } catch (e: Exception) {
                    _errorMessage.value = "REQ-${request.id} failed: ${e.message}"
                }
            }

            _multiSignProgress.value = null
            if (successCount < total) {
                _errorMessage.value = "$successCount of $total requests signed successfully."
            }
        }
    }

    private fun updateStatus(request: SigningRequest, status: String) {
        val user = FirebaseAuth.getInstance().currentUser ?: return
        viewModelScope.launch {
            try {
                val token = user.getIdToken(false).await().token ?: return@launch
                ApiService.shared.updateRequestStatus(request.id, status, token)
                // Optimistic update while WS event is in flight (mirrors iOS)
                _requests.update { list ->
                    list.map { req ->
                        if (req.id == request.id) {
                            SigningRequest(
                                id        = request.id,
                                content   = request.content,
                                summary   = request.summary,
                                status    = status,
                                createdAt = request.createdAt,
                                updatedAt = SimpleDateFormat(
                                    "yyyy-MM-dd'T'HH:mm:ss",
                                    Locale.getDefault()
                                ).format(Date())
                            )
                        } else req
                    }
                }
            } catch (e: ApiException) {
                _errorMessage.value = e.detail
            } catch (_: Exception) {
                _errorMessage.value = "Failed to update request."
            }
        }
    }

    fun clearError() { _errorMessage.value = null }
    fun setError(msg: String) { _errorMessage.value = msg }
}