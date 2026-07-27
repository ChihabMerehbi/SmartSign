package com.android.securesigningportal

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class SecureSigningMessagingService : FirebaseMessagingService() {

    companion object {
        private const val CHANNEL_ID = "signing_requests"
        private const val CHANNEL_NAME = "Signing Requests"
    }

    /**
     * Called when the FCM token is refreshed.
     * Save the new token locally. AuthViewModel.registerFcmToken() will pick it up
     * on the next app launch via FirebaseMessaging.getInstance().token.await().
     * We also attempt an immediate re-register if the user is already logged in
     * AND canSign (i.e. this device owns the cert) — safe because we check the
     * session token exists before trying.
     */
    @OptIn(DelicateCoroutinesApi::class)
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        android.util.Log.d("FCM", "Token refreshed: ${token.take(20)}...")

        // Attempt immediate re-register only if a session exists
        val sessionToken = ApiService.shared.sessionToken
        if (sessionToken != null) {
            com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.let { user ->
                GlobalScope.launch(Dispatchers.IO) {
                    try {
                        val idToken = user.getIdToken(false).await().token ?: return@launch
                        ApiService.shared.registerDeviceToken(token, idToken)
                        android.util.Log.d("FCM", "Token re-registered on refresh.")
                    } catch (e: Exception) {
                        android.util.Log.e(
                            "FCM",
                            "Token refresh registration failed (non-fatal): ${e.message}"
                        )
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val channel = NotificationChannel(
            "signing_requests",
            "Signing Requests",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Notifications for new document signing requests"
            enableVibration(true)
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
    }
}