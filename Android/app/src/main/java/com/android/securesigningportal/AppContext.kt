package com.android.securesigningportal

import android.app.Application
import android.content.Context

/**
 * Application-level context holder.
 * Initialised in SecureSigningPortalApp.onCreate() so ViewModels can access
 * SharedPreferences without holding a Context reference directly.
 */
object AppContext {
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun get(): Context = appContext
        ?: throw IllegalStateException("AppContext not initialised. Call AppContext.init() in Application.onCreate().")
}

class SecureSigningPortalApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppContext.init(this)
        CryptoService.shared.initContext(this)
    }
}
