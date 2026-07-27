package com.android.securesigningportal

import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.*
import kotlinx.coroutines.tasks.await
import okhttp3.*
import org.json.JSONObject

class WebSocketService {

    companion object {
        val shared = WebSocketService()
    }

    var onNewRequest:   ((SigningRequest) -> Unit)? = null
    var onStatusUpdate: ((SigningRequest) -> Unit)? = null
    var onConnected:    (() -> Unit)? = null
    var onDisconnected: (() -> Unit)? = null

    private var webSocket:      WebSocket? = null
    private var shouldReconnect = false
    private var connected       = false
    private var reconnectDelay  = 2000L
    private var reconnectJob:   Job? = null
    private val scope           = CoroutineScope(Dispatchers.Main + SupervisorJob())

    // Self-signed cert bypass — mirrors iOS SelfSignedCertDelegate (dev only).
    private val client: OkHttpClient by lazy {
        val trustAllCerts = arrayOf<javax.net.ssl.TrustManager>(object : javax.net.ssl.X509TrustManager {
            override fun checkClientTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) {}
            override fun checkServerTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) {}
            override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = arrayOf()
        })
        val sslContext = javax.net.ssl.SSLContext.getInstance("SSL")
        sslContext.init(null, trustAllCerts, java.security.SecureRandom())
        OkHttpClient.Builder()
            .sslSocketFactory(sslContext.socketFactory, trustAllCerts[0] as javax.net.ssl.X509TrustManager)
            .hostnameVerifier { _, _ -> true }
            .build()
    }

    private object WSType {
        const val AUTH_REQUIRED   = "auth_required"
        const val AUTH            = "auth"
        const val AUTH_OK         = "auth_ok"
        const val AUTH_ERROR      = "auth_error"
        const val NEW_REQUEST     = "new_request"
        const val STATUS_UPDATE   = "status_update"
        const val PING            = "ping"
        const val PONG            = "pong"
        const val SESSION_INVALID = "session_invalid"
    }

    // MARK: - Connect
    fun connect() {
        if (connected) return
        shouldReconnect = true

        val wsUrl = ApiService.BASE_URL
            .replace("https://", "wss://")
            .replace("http://",  "ws://") + "/ws"

        val request = Request.Builder().url(wsUrl).build()
        webSocket = client.newWebSocket(request, createListener())
        connected = true
        reconnectDelay = 2000L
    }

    // MARK: - Disconnect
    fun disconnect() {
        shouldReconnect = false
        reconnectJob?.cancel()
        reconnectJob = null
        webSocket?.close(1000, "Going away")
        webSocket = null
        connected = false
        onDisconnected?.invoke()
    }

    // MARK: - Send
    private fun send(payload: Map<String, String>) {
        val json = JSONObject(payload).toString()
        webSocket?.send(json)
    }

    // MARK: - Listener
    private fun createListener() = object : WebSocketListener() {

        override fun onMessage(webSocket: WebSocket, text: String) {
            scope.launch { handle(text) }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            scope.launch { handleDisconnect() }
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            scope.launch { handleDisconnect() }
        }
    }

    // MARK: - Handle incoming messages
    private suspend fun handle(text: String) {
        try {
            val json = JSONObject(text)
            when (json.optString("type")) {

                WSType.AUTH_REQUIRED -> {
                    val user = FirebaseAuth.getInstance().currentUser ?: run {
                        disconnect(); return
                    }
                    val token = user.getIdToken(false).await().token ?: run {
                        disconnect(); return
                    }
                    val sessionToken = ApiService.shared.sessionToken ?: run {
                        disconnect(); return
                    }
                    send(mapOf(
                        "type"          to WSType.AUTH,
                        "token"         to token,
                        "session_token" to sessionToken,
                        "platform"      to "mobile"
                    ))
                }

                WSType.AUTH_OK -> onConnected?.invoke()

                WSType.AUTH_ERROR -> disconnect()

                WSType.SESSION_INVALID -> {
                    shouldReconnect = false
                    disconnect()
                    AppEvents.post(AppEvent.SessionInvalidated)
                }

                WSType.NEW_REQUEST -> {
                    val reqJson = json.optJSONObject("request")?.toString() ?: return
                    val req = com.google.gson.Gson().fromJson(reqJson, SigningRequest::class.java)
                    onNewRequest?.invoke(req)
                }

                WSType.STATUS_UPDATE -> {
                    val reqJson = json.optJSONObject("request")?.toString() ?: return
                    val req = com.google.gson.Gson().fromJson(reqJson, SigningRequest::class.java)
                    onStatusUpdate?.invoke(req)
                }

                WSType.PING -> send(mapOf("type" to WSType.PONG))
            }
        } catch (_: Exception) {}
    }

    // MARK: - Reconnect logic
    private fun handleDisconnect() {
        connected = false
        webSocket = null
        onDisconnected?.invoke()
        if (!shouldReconnect) return

        val delay = reconnectDelay
        reconnectDelay = minOf(reconnectDelay * 2, 30_000L)

        reconnectJob = scope.launch {
            delay(delay)
            if (isActive) connect()
        }
    }
}