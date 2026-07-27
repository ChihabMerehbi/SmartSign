package com.android.securesigningportal

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.auth.api.signin.*
import com.google.android.gms.common.api.ApiException
import com.google.firebase.auth.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

data class AuthState(
    val isLoading: Boolean = true,
    val isConfirmedLoggedIn: Boolean = false,
    val currentUser: FirebaseUser? = null,
    val errorMessage: String? = null,
    val successMessage: String? = null,
    val sessionExpiredMessage: String? = null,
    val canSign: Boolean = true,
    // Mirrors iOS KeySource enum: "se" | "imported"
    // Restored from SharedPreferences in CryptoService on init.
    // Intentionally NOT reset in clearLocalSession() — only reset by deleteKeyPair().
    val keySource: String = "se",
    val importErrorMessage: String? = null,
    val importSuccessMessage: String? = null,
    val needsBiometricForCsr: Boolean = false,
    val isBlacklisted: Boolean = false
)

class AuthViewModel : ViewModel() {

    private val _state = MutableStateFlow(AuthState())
    val state: StateFlow<AuthState> = _state.asStateFlow()

    private val auth = FirebaseAuth.getInstance()
    private var googleSignInClient: GoogleSignInClient? = null

    init {
        // Restore keySource from SharedPreferences on app launch — mirrors iOS UserDefaults restore
        val savedSource = if (CryptoService.shared.isImported) "imported" else "se"
        _state.update { it.copy(keySource = savedSource) }

        auth.addAuthStateListener { firebaseAuth ->
            val user = firebaseAuth.currentUser
            _state.update { it.copy(currentUser = user, isLoading = false) }
            if (user == null) _state.update { it.copy(isConfirmedLoggedIn = false) }
        }
    }

    fun initGoogleSignIn(context: Context) {
        val options = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(context.getString(R.string.default_web_client_id))
            .requestEmail()
            .build()
        googleSignInClient = GoogleSignIn.getClient(context, options)
    }

    fun getGoogleSignInIntent() = googleSignInClient?.signInIntent

    // MARK: - Sign Up
    fun signUp(email: String, password: String) {
        clearMessages()
        // Validate password strength before calling Firebase — mirrors iOS AuthViewModel.validatePassword()
        val pwError = validatePassword(password)
        if (pwError != null) {
            _state.update { it.copy(errorMessage = pwError) }
            return
        }
        viewModelScope.launch {
            try {
                val result = auth.createUserWithEmailAndPassword(email, password).await()
                result.user?.sendEmailVerification()?.await()
                auth.signOut()
                _state.update { it.copy(successMessage = email) }
            } catch (e: Exception) {
                try { auth.currentUser?.delete()?.await() } catch (_: Exception) {}
                auth.signOut()
                _state.update { it.copy(errorMessage = errorString(e)) }
            }
        }
    }

    /**
     * Mirrors iOS AuthViewModel.validatePassword().
     * Returns an error string if password doesn't meet requirements, null if valid.
     */
    private fun validatePassword(password: String): String? {
        if (password.length < 8)
            return "Password must be at least 8 characters."
        if (!password.any { it.isUpperCase() })
            return "Password must contain at least one uppercase letter."
        if (!password.any { it.isLowerCase() })
            return "Password must contain at least one lowercase letter."
        if (!password.any { it.isDigit() })
            return "Password must contain at least one number."
        val special = "!@#\$%^&*()_+-=[]{}|;':\",./<>?"
        if (!password.any { it in special })
            return "Password must contain at least one special character."
        return null
    }

    // MARK: - Login attempt tracking — mirrors iOS AuthViewModel
    private var loginAttempts   = 0
    private var lockoutUntil:   Long? = null   // epoch millis
    private val maxAttempts     = 3
    private val cooldownMillis  = 60_000L

    // MARK: - Login
    fun login(email: String, password: String, onBackupCodes: (List<String>) -> Unit) {
        clearMessages()

        // Check cooldown — mirrors iOS lockoutUntil check
        val lockout = lockoutUntil
        if (lockout != null && System.currentTimeMillis() < lockout) {
            val remainingSec = ((lockout - System.currentTimeMillis()) / 1000L).toInt() + 1
            _state.update { it.copy(errorMessage = "Too many failed attempts. Please wait $remainingSec second${if (remainingSec == 1) "" else "s"}.") }
            return
        }

        viewModelScope.launch {
            try {
                val result = auth.signInWithEmailAndPassword(email, password).await()
                result.user?.reload()?.await()
                val fresh = auth.currentUser
                if (fresh == null || !fresh.isEmailVerified) {
                    auth.signOut()
                    _state.update { it.copy(errorMessage = "Email not verified. Please check your inbox.") }
                    return@launch
                }
                val token    = fresh.getIdToken(false).await().token ?: throw Exception("Token error")
                val response = ApiService.shared.registerUser(token)
                ApiService.shared.setSessionToken(response.sessionToken)
                _state.update { it.copy(currentUser = fresh) }

                // Reset attempts on success — mirrors iOS
                loginAttempts = 0
                lockoutUntil  = null

                val profile = try { ApiService.shared.getProfile(token) } catch (e: Exception) { null }
                val isBlacklisted = profile?.isBlacklisted == true

                if (isBlacklisted) {
                    _state.update { it.copy(isConfirmedLoggedIn = true, needsBiometricForCsr = false, isBlacklisted = true, canSign = false) }
                } else if (response.backupCodes.isEmpty()) {
                    if (!CryptoService.shared.hasCertificate()) {
                        // No cert on device — check if active cert exists on another device
                        // If yes → read-only, no biometric needed
                        // If no  → fresh account, trigger biometric for key+cert generation
                        var activeCertElsewhere = false
                        try {
                            val certResponse = ApiService.shared.getCertificate(token)
                            activeCertElsewhere = certResponse.status == "success" && certResponse.serialNumber != null
                        } catch (e: Exception) {
                            // Network error — proceed normally
                        }
                        if (activeCertElsewhere) {
                            _state.update { it.copy(isConfirmedLoggedIn = true, needsBiometricForCsr = false, canSign = false) }
                        } else {
                            _state.update { it.copy(isConfirmedLoggedIn = false, needsBiometricForCsr = true) }
                        }
                    } else {
                        _state.update { it.copy(isConfirmedLoggedIn = true) }
                        viewModelScope.launch { verifyCertOwnershipSuspend() }
                    }
                } else {
                    onBackupCodes(response.backupCodes)
                }
            } catch (e: com.android.securesigningportal.ApiException) {
                _state.update { it.copy(errorMessage = e.detail) }
            } catch (e: Exception) {
                // Increment failed attempts — mirrors iOS
                loginAttempts++
                if (loginAttempts >= maxAttempts) {
                    lockoutUntil  = System.currentTimeMillis() + cooldownMillis
                    loginAttempts = 0
                    _state.update { it.copy(errorMessage = "Too many failed attempts. Please wait 60 seconds.") }
                } else {
                    val remaining = maxAttempts - loginAttempts
                    _state.update { it.copy(errorMessage = "${errorString(e)} $remaining attempt${if (remaining == 1) "" else "s"} remaining.") }
                }
            }
        }
    }

    // MARK: - Google Sign-In
    fun handleGoogleSignInResult(
        data: android.content.Intent?,
        onBackupCodes: (List<String>) -> Unit
    ) {
        clearMessages()
        viewModelScope.launch {
            try {
                val account    = GoogleSignIn.getSignedInAccountFromIntent(data).getResult(ApiException::class.java)
                val credential = GoogleAuthProvider.getCredential(account.idToken, null)
                val result     = auth.signInWithCredential(credential).await()
                val token      = result.user?.getIdToken(false)?.await()?.token ?: throw Exception("Token error")
                val response   = ApiService.shared.registerUser(token)
                ApiService.shared.setSessionToken(response.sessionToken)
                _state.update { it.copy(currentUser = result.user) }

                val profile = try { ApiService.shared.getProfile(token) } catch (e: Exception) { null }
                val isBlacklisted = profile?.isBlacklisted == true

                if (isBlacklisted) {
                    _state.update { it.copy(isConfirmedLoggedIn = true, needsBiometricForCsr = false, isBlacklisted = true, canSign = false) }
                } else if (response.backupCodes.isEmpty()) {
                    if (!CryptoService.shared.hasCertificate()) {
                        // No cert on device — check if active cert exists on another device
                        // If yes → read-only, no biometric needed
                        // If no  → fresh account, trigger biometric for key+cert generation
                        var activeCertElsewhere = false
                        try {
                            val certResponse = ApiService.shared.getCertificate(token)
                            activeCertElsewhere = certResponse.status == "success" && certResponse.serialNumber != null
                        } catch (e: Exception) {
                            // Network error — proceed normally
                        }
                        if (activeCertElsewhere) {
                            _state.update { it.copy(isConfirmedLoggedIn = true, needsBiometricForCsr = false, canSign = false) }
                        } else {
                            _state.update { it.copy(isConfirmedLoggedIn = false, needsBiometricForCsr = true) }
                        }
                    } else {
                        _state.update { it.copy(isConfirmedLoggedIn = true) }
                        viewModelScope.launch { verifyCertOwnershipSuspend() }
                    }
                } else {
                    onBackupCodes(response.backupCodes)
                }
            } catch (e: com.android.securesigningportal.ApiException) {
                _state.update { it.copy(errorMessage = e.detail) }
            } catch (e: Exception) {
                _state.update { it.copy(errorMessage = errorString(e)) }
            }
        }
    }

    // MARK: - Certificate Management

    fun requestCertificateIfNeeded() {
        viewModelScope.launch { requestCertificateIfNeededSuspend() }
    }

    private suspend fun requestCertificateIfNeededSuspend() {
        val user   = auth.currentUser ?: return
        val crypto = CryptoService.shared

        // ── Revocation pre-check ───────────────────────────────────────────────────────
        // Before the key gate below, check if the cert currently on this device has been
        // revoked on the backend. This handles the case where account A was blacklisted/
        // reset (cert revoked server-side) and account B signs up on the same device —
        // A's key+cert are still on disk. Without this check, loadPrivateKey() finds A's
        // key → skips CSR → canSign=false for account B.
        // If revoked → wipe key+cert so the gate falls through to fresh generation.
        val deviceSerial = crypto.storedCertSerialNumber()
        if (deviceSerial != null) {
            try {
                val token     = user.getIdToken(false).await().token ?: return
                val isRevoked = ApiService.shared.isCertificateRevoked(deviceSerial, token)
                if (isRevoked) {
                    android.util.Log.d("Crypto", "[requestCert] Stored cert is revoked — wiping local key+cert before CSR generation.")
                    crypto.deleteCertificate()
                    crypto.deleteKeyPair()
                    _state.update { it.copy(keySource = "se") }
                }
            } catch (e: Exception) {
                android.util.Log.d("Crypto", "[requestCert] isCertificateRevoked check failed (non-fatal): ${e.message}")
            }
        }
        // ── End revocation pre-check ───────────────────────────────────────────────────

        // The private key is the sole gate — if ANY key exists this device is already "owned".
        if (crypto.loadPrivateKey() != null) {
            verifyCertOwnershipSuspend()
            return
        }

        // No key on this device — check if user already has an active cert on another device.
        // If yes, block cert generation and enter read-only mode silently.
        try {
            val token    = user.getIdToken(false).await().token ?: return
            val response = ApiService.shared.getCertificate(token)
            if (response.status == "success" && response.serialNumber != null) {
                // Active cert exists on another device — do not issue a new one
                _state.update { it.copy(canSign = false) }
                android.util.Log.d("Crypto", "Blocked cert generation — active cert exists on another device.")
                return
            }
        } catch (e: Exception) {
            // Network error — fail open and proceed to generate
            android.util.Log.d("Crypto", "Active cert check failed (non-fatal): ${e.message}. Proceeding with generation.")
        }

        try {
            // 1. Generate ECDSA P-256 key in Android Keystore
            val privateKey = crypto.generateOrLoadKeyPair()

            // 2. Build PKCS#10 CSR
            val email  = user.email ?: ""
            val cn     = user.displayName ?: (user.email?.substringBefore("@") ?: "User")
            val csrPEM = crypto.buildCSR(privateKey, email, cn)

            // 3. Send CSR to backend with force=true
            val token   = user.getIdToken(false).await().token ?: return
            val certPEM = ApiService.shared.requestCertificate(csrPEM, token, force = true)

            // 4. Store certificate
            crypto.storeCertificate(certPEM)
            _state.update { it.copy(canSign = true) }
            android.util.Log.d("Crypto", "Certificate issued and stored successfully.")

        } catch (e: Exception) {
            android.util.Log.e("Crypto", "Certificate request failed: ${e.message}")
            _state.update { it.copy(errorMessage = "Certificate setup failed. Please try again later.") }
        }
    }

    // Mirrors iOS AuthViewModel.ensureCertificateOnLaunch() exactly.
    fun ensureCertificateOnLaunch() {
        viewModelScope.launch { ensureCertificateOnLaunchSuspend() }
    }

    private suspend fun ensureCertificateOnLaunchSuspend() {
        val user   = auth.currentUser ?: return
        val crypto = CryptoService.shared

        val hasSEKey       = crypto.loadPrivateKey() != null && !crypto.isImported
        val hasImportedKey = crypto.hasImportedKey()
        val hasCert        = crypto.hasCertificate()

        if (_state.value.isBlacklisted) return

        // ── Imported path ──────────────────────────────────────────────────────────────
        if (_state.value.keySource == "imported") {
            if (hasImportedKey && hasCert) {
                verifyCertOwnershipSuspend()
            } else {
                android.util.Log.d("Crypto", "Corrupt imported state on launch — cleaning and regenerating SE key.")
                crypto.deleteKeyPair()
                crypto.deleteCertificate()
                _state.update { it.copy(keySource = "se") }
                requestCertificateIfNeededSuspend()
                verifyCertOwnershipSuspend()
            }
            return
        }

        // ── SE path ────────────────────────────────────────────────────────────────────
        if (hasSEKey && hasCert) {
            // First check ownership — if this device has another user's cert, handle carefully
            verifyCertOwnershipSuspend()

            if (!_state.value.canSign) {
                // Another user's cert is on this device.
                // Check if the DEVICE cert serial is revoked — only wipe if revoked.
                // If still active → stay read-only (that user must reset from their device).
                val deviceSerial = crypto.storedCertSerialNumber()
                if (deviceSerial != null) {
                    try {
                        val token     = user.getIdToken(false).await().token ?: return
                        val isRevoked = ApiService.shared.isCertificateRevoked(deviceSerial, token)
                        if (isRevoked) {
                            android.util.Log.d("Crypto", "Device cert is revoked — wiping for clean state.")
                            crypto.deleteCertificate()
                            crypto.deleteKeyPair()
                            requestCertificateIfNeededSuspend()
                            verifyCertOwnershipSuspend()
                        }
                        // If not revoked → stay read-only, fall through to return
                    } catch (e: Exception) {
                        android.util.Log.d("Crypto", "isCertificateRevoked failed (non-fatal): ${e.message}")
                    }
                }
                return
            }

            val isValid = validateCertificateWithBackend(user)
            if (isValid) return

            android.util.Log.d("Crypto", "Certificate invalid on launch — deleting local key+cert and requesting new ones.")
            crypto.deleteCertificate()
            crypto.deleteKeyPair()
            requestCertificateIfNeededSuspend()
            verifyCertOwnershipSuspend()
            return
        }

        if (hasSEKey && !hasCert) {
            android.util.Log.d("Crypto", "Key exists but no cert — deleting key and requesting fresh pair.")
            crypto.deleteKeyPair()
            requestCertificateIfNeededSuspend()
            verifyCertOwnershipSuspend()
            return
        }

        requestCertificateIfNeededSuspend()
        verifyCertOwnershipSuspend()
    }

    private suspend fun validateCertificateWithBackend(user: FirebaseUser): Boolean {
        return try {
            val token = user.getIdToken(false).await().token ?: return true
            ApiService.shared.validateCertificate(token)
        } catch (e: Exception) {
            android.util.Log.d("Crypto", "validateCertificateWithBackend failed: ${e.message}. Defaulting valid.")
            true
        }
    }

    // MARK: - PFX Import
    fun importPFX(context: Context, data: ByteArray, password: String) {
        val user   = auth.currentUser ?: return
        val crypto = CryptoService.shared
        _state.update { it.copy(importErrorMessage = null, importSuccessMessage = null) }

        viewModelScope.launch {
            // Step 1 — Extract key + cert from PFX into the imported slot.
            // The current SE key + cert are NOT touched at this point.
            val importedCert = try {
                val (_, cert) = crypto.importPFX(data, password)
                cert
            } catch (e: Exception) {
                _state.update { it.copy(importErrorMessage = e.localizedMessage ?: e.message) }
                return@launch
            }

            // Step 2 — CN ownership check.
            // The CN of the certificate being imported must match the logged-in user's
            // username / email prefix. If it doesn't, reject immediately and rollback —
            // the user's existing SE cert is untouched.
            val certCN = extractCN(importedCert.subjectX500Principal.name)
            val userIdentifier = user.displayName
                ?.takeIf { it.isNotBlank() }
                ?: user.email?.substringBefore("@")
                ?: ""

            if (!cnMatchesUser(certCN, userIdentifier)) {
                rollbackImport()
                val displayName = user.displayName?.takeIf { it.isNotBlank() }
                    ?: user.email ?: "the current account"
                _state.update {
                    it.copy(
                        importErrorMessage = "Import rejected. This certificate belongs to " +
                                "\"$certCN\""

                    )
                }
                return@launch
            }

            // Step 3 — Send cert PEM to backend for registration.
            val certPEM = crypto.derToPEM(importedCert.encoded)
            val backendResponse = try {
                val token = user.getIdToken(false).await().token ?: return@launch
                ApiService.shared.importCertificate(certPEM, token)
            } catch (e: com.android.securesigningportal.ApiException) {
                rollbackImport()
                _state.update { it.copy(importErrorMessage = e.detail) }
                return@launch
            } catch (e: Exception) {
                rollbackImport()
                _state.update { it.copy(importErrorMessage = "Import failed: ${e.message}") }
                return@launch
            }

            // Step 4 — ALL checks passed. NOW wipe old SE identity and promote imported cert.
            try {
                crypto.commitImport(importedCert)
            } catch (e: Exception) {
                rollbackImport()
                _state.update { it.copy(importErrorMessage = "Failed to finalise import: ${e.message}") }
                return@launch
            }

            _state.update { it.copy(keySource = "imported", canSign = true, importSuccessMessage = "Certificate imported successfully.") }
            android.util.Log.d("Crypto", "PFX imported. keySource = imported, canSign = true.")
        }
    }

    /**
     * Extracts the CN value from an X.500 DN string.
     * e.g. "CN=Carl, O=Fyp54, C=LB" → "Carl"
     */
    private fun extractCN(dn: String): String =
        dn.split(",")
            .firstOrNull { it.trim().startsWith("CN=", ignoreCase = true) }
            ?.trim()
            ?.removePrefix("CN=")
            ?.trim()
            ?: dn.trim()

    /**
     * Returns true when the certificate CN matches the logged-in user's identity.
     * Comparison is case-insensitive. The CN may equal either the full display name
     * or the email-local-part (before @).
     */
    private fun cnMatchesUser(certCN: String, userIdentifier: String): Boolean {
        if (certCN.isBlank() || userIdentifier.isBlank()) return false
        return certCN.trim().equals(userIdentifier.trim(), ignoreCase = true)
    }

    private suspend fun rollbackImport() {
        val crypto = CryptoService.shared
        // Mirrors iOS rollbackImport() — only delete the imported key slot.
        // SE key + cert remain intact and active in DB — preserve canSign state.
        crypto.deleteImportedKey()   // removes imported key only, SE untouched
        _state.update { it.copy(keySource = "se") }
        // SE cert still on device and active in DB — restore canSign via ownership check
        verifyCertOwnershipSuspend()
    }

    // MARK: - Cert Ownership Verification
    fun verifyCertOwnership() {
        viewModelScope.launch { verifyCertOwnershipSuspend() }
    }

    private suspend fun verifyCertOwnershipSuspend() {
        val user   = auth.currentUser ?: return
        val crypto = CryptoService.shared

        // No cert on device — check if backend has an active cert for this user.
        // If yes → another device owns it → read-only mode (canSign = false).
        // If no  → fresh account → canSign = true (cert will be generated).
        val deviceSerial = crypto.storedCertSerialNumber() ?: run {
            try {
                val token    = user.getIdToken(false).await().token ?: return
                val response = ApiService.shared.getCertificate(token)
                if (response.status == "success" && response.serialNumber != null) {
                    // Backend has a cert but this device has none — another device owns it
                    _state.update { it.copy(canSign = false) }
                } else {
                    _state.update { it.copy(canSign = true) }
                }
            } catch (e: Exception) {
                _state.update { it.copy(canSign = true) }
            }
            return
        }

        try {
            val token    = user.getIdToken(false).await().token ?: return
            val response = ApiService.shared.getCertificate(token)

            if (response.status == "success" && response.serialNumber != null) {
                val match = deviceSerial.uppercase() == response.serialNumber.uppercase()
                _state.update { it.copy(canSign = match) }
                if (match) {
                    registerFcmTokenInternal(user)
                } else {
                    android.util.Log.d("Crypto", "Cert mismatch — device: $deviceSerial, backend: ${response.serialNumber}. canSign = false.")
                }
            } else {
                _state.update { it.copy(canSign = false) }
                android.util.Log.d("Crypto", "Device has cert but backend has none for this user — canSign = false.")
            }
        } catch (e: Exception) {
            android.util.Log.d("Crypto", "verifyCertOwnership failed: ${e.message}. Defaulting canSign = true.")
            _state.update { it.copy(canSign = true) }
        }
    }

    private suspend fun registerFcmTokenInternal(user: FirebaseUser) {
        try {
            val token   = com.google.firebase.messaging.FirebaseMessaging.getInstance().token.await()
            val idToken = user.getIdToken(false).await().token ?: return
            ApiService.shared.registerDeviceToken(token, idToken)
            android.util.Log.d("FCM", "Device token registered — canSign confirmed true.")
        } catch (e: Exception) {
            android.util.Log.e("FCM", "FCM registration failed (non-fatal): ${e.message}")
        }
    }

    // MARK: - Reset Signing Certificate
    fun resetSigningCertificate() {
        val user = auth.currentUser ?: return
        viewModelScope.launch {
            try {
                val token = user.getIdToken(false).await().token ?: ""
                ApiService.shared.revokeMyCertificate(token)
            } catch (e: Exception) {
                android.util.Log.d("Crypto", "revokeMyCertificate backend call failed: ${e.message}")
            }
            CryptoService.shared.deleteCertificate()
            CryptoService.shared.deleteKeyPair()
            _state.update { it.copy(keySource = "se", canSign = false) }
        }
    }

    fun clearImportMessages() {
        _state.update { it.copy(importErrorMessage = null, importSuccessMessage = null) }
    }

    // MARK: - FCM Token Registration
    fun registerFcmToken(context: Context) {
        val user = auth.currentUser ?: return
        if (!_state.value.canSign) {
            android.util.Log.d("FCM", "Skipping FCM registration — read-only device.")
            return
        }
        viewModelScope.launch {
            try {
                val token = com.google.firebase.messaging.FirebaseMessaging.getInstance()
                    .token.await()
                val idToken = user.getIdToken(false).await().token ?: return@launch
                ApiService.shared.registerDeviceToken(token, idToken)
                android.util.Log.d("FCM", "Device token registered with backend.")
            } catch (e: Exception) {
                android.util.Log.e("FCM", "Token registration failed (non-fatal): ${e.message}")
            }
        }
    }

    // MARK: - Sign Out
    fun signOut() {
        viewModelScope.launch {
            val user = auth.currentUser
            if (user != null) {
                try {
                    val token = user.getIdToken(false).await().token ?: ""
                    ApiService.shared.logout(token)
                } catch (_: Exception) {}
            }
            clearLocalSession()
        }
    }

    // MARK: - Report Compromised
    fun reportCompromised(onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val user = auth.currentUser ?: return@launch onResult(false)
            try {
                val token = user.getIdToken(false).await().token ?: ""
                ApiService.shared.reportCompromised(token)
                CryptoService.shared.deleteCertificate()
                CryptoService.shared.deleteKeyPair()
                _state.update { it.copy(keySource = "se") }
                onResult(true)
            } catch (_: Exception) {
                _state.update { it.copy(errorMessage = "Failed to report compromised device.") }
                onResult(false)
            }
        }
    }

    // MARK: - Recover Account (email/password)
    // NOTE: cert and key are intentionally NOT deleted here.
    // The backend revokes the cert during recovery. On the next login, the
    // isCertificateRevoked check in requestCertificateIfNeededSuspend() will
    // detect the revocation and wipe the local key+cert then, triggering fresh
    // generation. This mirrors iOS behaviour exactly.
    fun recoverAccount(email: String, password: String, backupKey: String) {
        clearMessages()
        viewModelScope.launch {
            try {
                val result = auth.signInWithEmailAndPassword(email, password).await()
                val token  = result.user?.getIdToken(false)?.await()?.token ?: ""
                auth.signOut()
                val response = ApiService.shared.recoverAccount(token, backupKey)
                _state.update { it.copy(successMessage = response.message ?: "Account recovered.") }
            } catch (e: com.android.securesigningportal.ApiException) {
                _state.update { it.copy(errorMessage = e.detail) }
            } catch (e: Exception) {
                _state.update { it.copy(errorMessage = errorString(e)) }
            }
        }
    }

    // MARK: - Recover Account (Google)
    // NOTE: cert and key are intentionally NOT deleted here — same reasoning as above.
    fun recoverAccountGoogle(data: android.content.Intent?, backupKey: String) {
        clearMessages()
        viewModelScope.launch {
            try {
                val account    = GoogleSignIn.getSignedInAccountFromIntent(data).getResult(ApiException::class.java)
                val credential = GoogleAuthProvider.getCredential(account.idToken, null)
                val result     = auth.signInWithCredential(credential).await()
                val token      = result.user?.getIdToken(false)?.await()?.token ?: ""
                auth.signOut()
                googleSignInClient?.signOut()?.await()
                val response = ApiService.shared.recoverAccount(token, backupKey)
                _state.update { it.copy(successMessage = response.message ?: "Account recovered.") }
            } catch (e: com.android.securesigningportal.ApiException) {
                _state.update { it.copy(errorMessage = e.detail) }
            } catch (e: Exception) {
                _state.update { it.copy(errorMessage = errorString(e)) }
            }
        }
    }

    // MARK: - Reset Password
    fun resetPassword(email: String, backupKey: String, newPassword: String) {
        clearMessages()
        viewModelScope.launch {
            try {
                val msg = ApiService.shared.resetPassword(email, backupKey, newPassword)
                _state.update { it.copy(successMessage = msg) }
            } catch (e: com.android.securesigningportal.ApiException) {
                _state.update { it.copy(errorMessage = e.detail) }
            } catch (e: Exception) {
                _state.update { it.copy(errorMessage = errorString(e)) }
            }
        }
    }

    fun forceLogout() { clearLocalSession() }

    fun sessionExpiredLogout() {
        _state.update { it.copy(sessionExpiredMessage = "Your session expired due to inactivity. Please log in again.") }
        clearLocalSession()
    }

    fun clearMessages() {
        _state.update { it.copy(errorMessage = null, successMessage = null, sessionExpiredMessage = null) }
    }

    fun setConfirmedLoggedIn(value: Boolean) {
        _state.update { it.copy(isConfirmedLoggedIn = value) }
    }

    fun clearNeedsBiometricForCsr() {
        _state.update { it.copy(needsBiometricForCsr = false) }
    }

    private fun clearLocalSession() {
        ApiService.shared.setSessionToken(null)
        auth.signOut()
        googleSignInClient?.signOut()
        _state.update { it.copy(currentUser = null, isConfirmedLoggedIn = false, canSign = true, isBlacklisted = false) }
    }

    private fun errorString(e: Exception): String {
        if (e is com.android.securesigningportal.ApiException) return e.detail
        return when ((e as? FirebaseAuthException)?.errorCode) {
            "ERROR_EMAIL_ALREADY_IN_USE"                     -> "This email is already in use."
            "ERROR_ACCOUNT_EXISTS_WITH_DIFFERENT_CREDENTIAL" -> "An account with this email already exists. Please sign in with your email and password."
            "ERROR_INVALID_EMAIL"                            -> "Invalid email address."
            "ERROR_WEAK_PASSWORD"                            -> "Password is too weak (min 6 characters)."
            "ERROR_WRONG_PASSWORD"                           -> "Incorrect password."
            "ERROR_USER_NOT_FOUND"                           -> "No account found with this email."
            "ERROR_NETWORK_REQUEST_FAILED"                   -> "Network error. Check your connection."
            "ERROR_TOO_MANY_REQUESTS"                        -> "Too many attempts. Please try again later."
            else                                             -> e.localizedMessage ?: "An error occurred."
        }
    }
}