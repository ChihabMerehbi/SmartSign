package com.android.securesigningportal

import android.content.Intent
import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    val authViewModel: AuthViewModel by viewModels()

    val googleSignInLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        isLaunchingExternalIntent = false
        authViewModel.handleGoogleSignInResult(result.data) { codes ->
            navigateToBackupCodes(codes, goToApp = true)
        }
    }

    val googleRecoverLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        isLaunchingExternalIntent = false
        _pendingGoogleRecoverIntent = result.data
        _onGoogleRecoverResult?.invoke(result.data)
    }

    val pfxPickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        isLaunchingExternalIntent = false
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            _onPfxResult?.invoke(result.data)
        }
        _onPfxResult = null
    }

    private var _onPfxResult: ((android.content.Intent?) -> Unit)? = null

    fun launchPfxPicker(onResult: (android.content.Intent?) -> Unit) {
        _onPfxResult = onResult
        isLaunchingExternalIntent = true
        val intent = android.content.Intent(android.content.Intent.ACTION_GET_CONTENT).apply {
            type = "*/*"
            putExtra(android.content.Intent.EXTRA_MIME_TYPES,
                arrayOf("application/x-pkcs12", "application/octet-stream", "*/*"))
            addCategory(android.content.Intent.CATEGORY_OPENABLE)
        }
        pfxPickerLauncher.launch(intent)
    }

    private var _pendingGoogleRecoverIntent: Intent? = null
    private var _onGoogleRecoverResult: ((Intent?) -> Unit)? = null

    fun setGoogleRecoverCallback(cb: (Intent?) -> Unit) {
        _onGoogleRecoverResult = cb
    }

    fun launchGoogleSignIn() {
        isLaunchingExternalIntent = true
        val intent = authViewModel.getGoogleSignInIntent() ?: return
        googleSignInLauncher.launch(intent)
    }

    fun launchGoogleRecover(backupKey: String, vm: AuthViewModel) {
        isLaunchingExternalIntent = true
        setGoogleRecoverCallback { data -> vm.recoverAccountGoogle(data, backupKey) }
        val intent = authViewModel.getGoogleSignInIntent() ?: return
        googleRecoverLauncher.launch(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        // Make status bar icons dark (visible on white background)
        window.statusBarColor = android.graphics.Color.WHITE
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
            .isAppearanceLightStatusBars = true

        val rootView = findViewById<android.view.View>(R.id.fragment_container)
        ViewCompat.setOnApplyWindowInsetsListener(rootView) { view, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            val topInset = maxOf(systemBars.top, cutout.top)
            view.setPadding(0, topInset, 0, 0)
            insets
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(
                    arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1001
                )
            }
        }

        authViewModel.initGoogleSignIn(this)

        lifecycleScope.launch {
            AppEvents.events.collect { event ->
                when (event) {
                    AppEvent.ServerUnavailable -> {
                        authViewModel.forceLogout()
                        navigateToSplash(serverUnavailable = true)
                    }
                    AppEvent.SessionInvalidated -> authViewModel.forceLogout()
                    AppEvent.SessionExpired     -> authViewModel.sessionExpiredLogout()
                }
            }
        }

        // ── Back press handling ───────────────────────────────────────────────
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val fm = supportFragmentManager

                // Backup codes screen — back is blocked. The user must either confirm
                // abandoning registration (which signs out the new account) or stay.
                // This matches iOS fullScreenCover set: { _ in } behaviour.
                if (currentScreen == "backupCodes") {
                    showAbandonRegistrationDialog()
                    return
                }

                // Any other back stack entry — pop normally
                if (fm.backStackEntryCount > 0) {
                    fm.popBackStack()
                    return
                }

                // On the main app screen — ask before logging out / exiting
                if (currentScreen == "main") {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Leave App")
                        .setMessage("Do you want to log out and exit?")
                        .setPositiveButton("Log Out & Exit") { _, _ ->
                            authViewModel.signOut()
                            finish()
                        }
                        .setNegativeButton("Stay", null)
                        .show()
                    return
                }

                // On auth screen — ask before exiting the app
                if (currentScreen == "auth") {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Exit")
                        .setMessage("Do you want to exit the app?")
                        .setPositiveButton("Exit") { _, _ -> finish() }
                        .setNegativeButton("Stay", null)
                        .show()
                    return
                }

                // Any other screen — just finish
                finish()
            }
        })

        checkServer()
    }

    /**
     * Shows a confirmation dialog when the user tries to leave the backup codes screen.
     * If they confirm, the session is signed out and the back stack is popped to auth.
     * The account itself remains intact — the user can log in again at any time.
     * Mirrors iOS fullScreenCover set: { _ in } which makes the sheet non-dismissable.
     */
    fun showAbandonRegistrationDialog() {
        AlertDialog.Builder(this)
            .setTitle("Leave Without Saving?")
            .setMessage(
                "Your backup keys will not be shown again. " +
                        "If you leave without saving them you will not be able to recover your account or reset your password. " +
                        "Your account remains active and can log in again at any time."
            )
            .setCancelable(false)
            .setPositiveButton("Leave & Sign Out") { _, _ ->
                authViewModel.signOut()
                supportFragmentManager.popBackStack()
                currentScreen = "auth"
            }
            .setNegativeButton("Stay & Save Keys") { _, _ -> /* stay on backup codes */ }
            .show()
    }

    var isLaunchingExternalIntent: Boolean = false

    override fun onStop() {
        super.onStop()
        if (currentScreen == "backupCodes") return
        if (isLaunchingExternalIntent) {
            isLaunchingExternalIntent = false
            return
        }
        authViewModel.signOut()
    }

    private var currentScreen: String? = null

    fun navigateToSplash(serverUnavailable: Boolean) {
        if (currentScreen == "splash_unavailable" && serverUnavailable) return
        if (currentScreen == "splash_loading" && !serverUnavailable) return
        currentScreen = if (serverUnavailable) "splash_unavailable" else "splash_loading"
        val fragment = SplashFragment.newInstance(serverUnavailable) { checkServer() }
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragment_container, fragment)
            .commit()
    }

    fun navigateToAuth() {
        if (currentScreen == "auth") return
        currentScreen = "auth"
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragment_container, AuthFragment())
            .commit()
    }

    fun navigateToMain() {
        if (currentScreen == "main") return
        currentScreen = "main"
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragment_container, MainFragment())
            .commit()
    }

    fun navigateToBackupCodes(codes: List<String>, goToApp: Boolean) {
        currentScreen = "backupCodes"
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragment_container, BackupCodesFragment.newInstance(codes, goToApp))
            .addToBackStack(null)
            .commit()
    }

    private fun checkServer() {
        lifecycleScope.launch {
            try {
                ApiService.shared.checkConnectivity()
                authViewModel.state.collect { state: AuthState ->
                    when {
                        state.isLoading           -> { /* wait */ }
                        state.isConfirmedLoggedIn -> navigateToMain()
                        else                      -> navigateToAuth()
                    }
                }
            } catch (_: Exception) {
                navigateToSplash(serverUnavailable = true)
            }
        }
    }
}