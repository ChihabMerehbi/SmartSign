package com.android.securesigningportal

import android.content.Intent
import android.os.Bundle
import android.view.*
import android.widget.*
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class AuthFragment : Fragment() {

    internal val authViewModel: AuthViewModel by activityViewModels()
    private lateinit var outerRoot: LinearLayout
    private lateinit var cardContainer: FrameLayout

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        outerRoot = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(android.graphics.Color.parseColor("#F8F9FA"))
        }

        val headerHost = object : AuthScreen() {
            override fun buildView(ctx: android.content.Context): View = brandHeader(ctx)
        }
        outerRoot.addView(headerHost.buildView(requireContext()))

        cardContainer = FrameLayout(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        outerRoot.addView(cardContainer)

        showScreen(ChoiceScreen())

        val scrollWrapper = ScrollView(requireContext()).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            isFillViewport = true
        }
        scrollWrapper.addView(outerRoot)
        return scrollWrapper
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        lifecycleScope.launch {
            authViewModel.state.collect { state ->
                if (state.sessionExpiredMessage != null) showScreen(ChoiceScreen())
                if (state.needsBiometricForCsr) {
                    authViewModel.clearNeedsBiometricForCsr()
                    val executor = androidx.core.content.ContextCompat.getMainExecutor(requireContext())
                    val prompt = androidx.biometric.BiometricPrompt(
                        requireActivity() as androidx.fragment.app.FragmentActivity, executor,
                        object : androidx.biometric.BiometricPrompt.AuthenticationCallback() {
                            override fun onAuthenticationSucceeded(result: androidx.biometric.BiometricPrompt.AuthenticationResult) {
                                authViewModel.requestCertificateIfNeeded()
                                authViewModel.setConfirmedLoggedIn(true)
                            }
                            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {}
                            override fun onAuthenticationFailed() {}
                        }
                    )
                    prompt.authenticate(
                        androidx.biometric.BiometricPrompt.PromptInfo.Builder()
                            .setTitle("Set Up Signing")
                            .setSubtitle("Authenticate to generate your signing certificate")
                            .setAllowedAuthenticators(
                                androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG or
                                        androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
                            )
                            .build()
                    )
                }
            }
        }
    }

    fun showScreen(screen: AuthScreen) {
        authViewModel.clearMessages()
        screen.host = this
        val view = screen.buildCardView(requireContext())
        view.alpha = 0f
        cardContainer.removeAllViews()
        cardContainer.addView(view)
        view.animate().alpha(1f).setDuration(200).start()
    }

    fun onGoogleResult(data: Intent?) {
        authViewModel.handleGoogleSignInResult(data) { codes ->
            (activity as? MainActivity)?.navigateToBackupCodes(codes, goToApp = true)
        }
    }
}

// MARK: - Base Screen
abstract class AuthScreen {
    var host: AuthFragment? = null
    abstract fun buildView(ctx: android.content.Context): View

    open fun buildCardView(ctx: android.content.Context): View = buildView(ctx)

    protected fun d(ctx: android.content.Context, v: Int) =
        (v * ctx.resources.displayMetrics.density).toInt()

    protected fun buildRoot(ctx: android.content.Context): Pair<ScrollView, LinearLayout> {
        val scroll = ScrollView(ctx).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        scroll.addView(root)
        return Pair(scroll, root)
    }

    fun brandHeader(ctx: android.content.Context): LinearLayout {
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            setPadding(0, d(ctx, 56), 0, d(ctx, 32))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )

            addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_security)
                setColorFilter(android.graphics.Color.parseColor("#1A73E8"))
                val size = d(ctx, 72)
                layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    gravity = android.view.Gravity.CENTER_HORIZONTAL
                    bottomMargin = d(ctx, 20)
                }
            })

            addView(TextView(ctx).apply {
                text = "Secure Signing"
                textSize = 24f
                setTextColor(android.graphics.Color.parseColor("#1F1F1F"))
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                gravity = android.view.Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = d(ctx, 4) }
            })

            addView(TextView(ctx).apply {
                text = "Fast • Safe • Verified"
                textSize = 13f
                setTextColor(android.graphics.Color.parseColor("#5F6368"))
                gravity = android.view.Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            })
        }
    }

    protected fun card(ctx: android.content.Context, content: LinearLayout): LinearLayout {
        val density = ctx.resources.displayMetrics.density
        return content.apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.WHITE)
                cornerRadius = 20f * density
            }
            elevation = 2f * density
            setPadding(d(ctx, 24), d(ctx, 28), d(ctx, 24), d(ctx, 28))
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = d(ctx, 20)
                marginEnd = d(ctx, 20)
                bottomMargin = d(ctx, 20)
            }
            layoutParams = params
        }
    }

    protected fun sectionTitle(ctx: android.content.Context, text: String): TextView {
        return TextView(ctx).apply {
            this.text = text
            textSize = 20f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setTextColor(android.graphics.Color.parseColor("#1F1F1F"))
            layoutParams = lp(ctx).apply { bottomMargin = d(ctx, 20) }
        }
    }

    protected fun inputField(
        ctx: android.content.Context,
        hint: String,
        isPassword: Boolean = false,
        isEmail: Boolean = false
    ): EditText {
        val density = ctx.resources.displayMetrics.density
        return EditText(ctx).apply {
            this.hint = hint
            textSize = 15f
            setTextColor(android.graphics.Color.parseColor("#1F1F1F"))
            setHintTextColor(android.graphics.Color.parseColor("#9AA0A6"))
            setPadding(d(ctx, 16), d(ctx, 14), d(ctx, 16), d(ctx, 14))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.parseColor("#F8F9FA"))
                cornerRadius = 12f * density
                setStroke(1, android.graphics.Color.parseColor("#E0E0E0"))
            }
            if (isPassword) inputType =
                android.text.InputType.TYPE_CLASS_TEXT or
                        android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            if (isEmail) inputType =
                android.text.InputType.TYPE_CLASS_TEXT or
                        android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            layoutParams = lp(ctx).apply { bottomMargin = d(ctx, 12) }
        }
    }

    // Feature 7: XXXX-XXXX-XXXX smart backup key field — auto-uppercase, auto-dash, 12-char limit.
    // Read value for API with: .text.toString().replace("-", "").trim()
    protected fun backupKeyField(ctx: android.content.Context): EditText {
        val density = ctx.resources.displayMetrics.density
        return EditText(ctx).apply {
            hint = "Backup Key"
            textSize = 15f
            setTextColor(android.graphics.Color.parseColor("#1F1F1F"))
            setHintTextColor(android.graphics.Color.parseColor("#9AA0A6"))
            setPadding(d(ctx, 16), d(ctx, 14), d(ctx, 16), d(ctx, 14))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.parseColor("#F8F9FA"))
                cornerRadius = 12f * density
                setStroke(1, android.graphics.Color.parseColor("#E0E0E0"))
            }
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
                    android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            filters = arrayOf(android.text.InputFilter.LengthFilter(14)) // 12 chars + 2 dashes
            layoutParams = lp(ctx).apply { bottomMargin = d(ctx, 12) }
            addTextChangedListener(object : android.text.TextWatcher {
                private var isFormatting = false
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) {
                    if (isFormatting || s == null) return
                    isFormatting = true
                    val raw = s.toString().uppercase().filter { it.isLetterOrDigit() }.take(12)
                    val formatted = buildString {
                        raw.forEachIndexed { i, ch -> if (i == 4 || i == 8) append('-'); append(ch) }
                    }
                    if (s.toString() != formatted) s.replace(0, s.length, formatted)
                    isFormatting = false
                }
            })
        }
    }

    protected fun passwordFieldWithToggle(
        ctx: android.content.Context,
        hint: String
    ): Pair<FrameLayout, EditText> {
        val density = ctx.resources.displayMetrics.density
        val editText = EditText(ctx).apply {
            this.hint = hint
            textSize = 15f
            setTextColor(android.graphics.Color.parseColor("#1F1F1F"))
            setHintTextColor(android.graphics.Color.parseColor("#9AA0A6"))
            setPadding(d(ctx, 16), d(ctx, 14), d(ctx, 48), d(ctx, 14))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.parseColor("#F8F9FA"))
                cornerRadius = 12f * density
                setStroke(1, android.graphics.Color.parseColor("#E0E0E0"))
            }
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
            typeface = android.graphics.Typeface.DEFAULT
        }

        var isVisible = false
        val eyeBtn = ImageView(ctx).apply {
            setImageResource(android.R.drawable.ic_menu_view)
            setColorFilter(android.graphics.Color.parseColor("#9AA0A6"))
            val size = d(ctx, 22)
            layoutParams = FrameLayout.LayoutParams(size, size).apply {
                gravity = android.view.Gravity.CENTER_VERTICAL or android.view.Gravity.END
                marginEnd = d(ctx, 14)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener {
                isVisible = !isVisible
                val pos = editText.selectionEnd
                editText.inputType = if (isVisible)
                    android.text.InputType.TYPE_CLASS_TEXT or
                            android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                else
                    android.text.InputType.TYPE_CLASS_TEXT or
                            android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                editText.typeface = android.graphics.Typeface.DEFAULT
                editText.setSelection(pos.coerceAtLeast(0))
                setColorFilter(
                    if (isVisible) android.graphics.Color.parseColor("#1A73E8")
                    else android.graphics.Color.parseColor("#9AA0A6")
                )
            }
        }

        val container = FrameLayout(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = d(ctx, 12) }
            addView(editText)
            addView(eyeBtn)
        }

        return Pair(container, editText)
    }

    protected fun primaryBtn(ctx: android.content.Context, label: String, onClick: () -> Unit): TextView {
        val density = ctx.resources.displayMetrics.density
        return TextView(ctx).apply {
            text = label
            textSize = 15f
            setTextColor(android.graphics.Color.WHITE)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            gravity = android.view.Gravity.CENTER
            setPadding(0, d(ctx, 14), 0, d(ctx, 14))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.parseColor("#1A73E8"))
                cornerRadius = 12f * density
            }
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            ).apply { marginEnd = d(ctx, 8) }
            setOnClickListener { onClick() }
        }
    }

    protected fun secondaryBtn(ctx: android.content.Context, label: String, onClick: () -> Unit): TextView {
        val density = ctx.resources.displayMetrics.density
        return TextView(ctx).apply {
            text = label
            textSize = 15f
            setTextColor(android.graphics.Color.parseColor("#5F6368"))
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            gravity = android.view.Gravity.CENTER
            setPadding(0, d(ctx, 14), 0, d(ctx, 14))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.parseColor("#F8F9FA"))
                cornerRadius = 12f * density
                setStroke(1, android.graphics.Color.parseColor("#E0E0E0"))
            }
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            ).apply { marginStart = d(ctx, 8) }
            setOnClickListener { onClick() }
        }
    }

    protected fun fullBtn(
        ctx: android.content.Context,
        label: String,
        bgColor: String = "#1A73E8",
        textColor: String = "#FFFFFF",
        onClick: () -> Unit
    ): TextView {
        val density = ctx.resources.displayMetrics.density
        return TextView(ctx).apply {
            text = label
            textSize = 15f
            setTextColor(android.graphics.Color.parseColor(textColor))
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            gravity = android.view.Gravity.CENTER
            setPadding(0, d(ctx, 14), 0, d(ctx, 14))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.parseColor(bgColor))
                cornerRadius = 12f * density
            }
            layoutParams = lp(ctx).apply { bottomMargin = d(ctx, 10) }
            setOnClickListener { onClick() }
        }
    }

    protected fun outlineBtn(ctx: android.content.Context, label: String, onClick: () -> Unit): TextView {
        val density = ctx.resources.displayMetrics.density
        return TextView(ctx).apply {
            text = label
            textSize = 15f
            setTextColor(android.graphics.Color.parseColor("#1A73E8"))
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            gravity = android.view.Gravity.CENTER
            setPadding(0, d(ctx, 14), 0, d(ctx, 14))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.WHITE)
                cornerRadius = 12f * density
                setStroke(
                    (1.5f * density).toInt(),
                    android.graphics.Color.parseColor("#E0E0E0")
                )
            }
            layoutParams = lp(ctx).apply { bottomMargin = d(ctx, 10) }
            setOnClickListener { onClick() }
        }
    }

    protected fun divider(ctx: android.content.Context): LinearLayout {
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            layoutParams = lp(ctx).apply {
                topMargin = d(ctx, 4)
                bottomMargin = d(ctx, 4)
            }
            addView(View(ctx).apply {
                setBackgroundColor(android.graphics.Color.parseColor("#E0E0E0"))
                layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
            })
            addView(TextView(ctx).apply {
                text = "  or  "
                textSize = 12f
                setTextColor(android.graphics.Color.parseColor("#9AA0A6"))
            })
            addView(View(ctx).apply {
                setBackgroundColor(android.graphics.Color.parseColor("#E0E0E0"))
                layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
            })
        }
    }

    protected fun errorBanner(ctx: android.content.Context): LinearLayout {
        val density = ctx.resources.displayMetrics.density
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(d(ctx, 14), d(ctx, 12), d(ctx, 14), d(ctx, 12))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.parseColor("#FDECEA"))
                cornerRadius = 10f * density
            }
            layoutParams = lp(ctx).apply { topMargin = d(ctx, 8) }
            visibility = View.GONE

            addView(ImageView(ctx).apply {
                setImageResource(android.R.drawable.ic_dialog_alert)
                setColorFilter(android.graphics.Color.parseColor("#B3261E"))
                val size = d(ctx, 18)
                layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    marginEnd = d(ctx, 10)
                }
            })

            addView(TextView(ctx).apply {
                tag = "error_text"
                textSize = 13f
                setTextColor(android.graphics.Color.parseColor("#B3261E"))
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                )
            })
        }
    }

    protected fun successBanner(ctx: android.content.Context): LinearLayout {
        val density = ctx.resources.displayMetrics.density
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(d(ctx, 14), d(ctx, 12), d(ctx, 14), d(ctx, 12))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.parseColor("#E6F4EA"))
                cornerRadius = 10f * density
            }
            layoutParams = lp(ctx).apply { topMargin = d(ctx, 8) }
            visibility = View.GONE

            addView(ImageView(ctx).apply {
                setImageResource(android.R.drawable.checkbox_on_background)
                setColorFilter(android.graphics.Color.parseColor("#1E8E3E"))
                val size = d(ctx, 18)
                layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    marginEnd = d(ctx, 10)
                }
            })

            addView(TextView(ctx).apply {
                tag = "success_text"
                textSize = 13f
                setTextColor(android.graphics.Color.parseColor("#1E8E3E"))
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                )
            })
        }
    }

    protected fun errorLabel(ctx: android.content.Context): TextView {
        return TextView(ctx).apply {
            textSize = 13f
            setTextColor(android.graphics.Color.parseColor("#B3261E"))
            gravity = android.view.Gravity.CENTER
            visibility = View.GONE
            layoutParams = lp(ctx).apply { topMargin = d(ctx, 8) }
        }
    }

    protected fun successLabel(ctx: android.content.Context): TextView {
        return TextView(ctx).apply {
            textSize = 13f
            setTextColor(android.graphics.Color.parseColor("#1E8E3E"))
            gravity = android.view.Gravity.CENTER
            visibility = View.GONE
            layoutParams = lp(ctx).apply { topMargin = d(ctx, 8) }
        }
    }

    protected fun matchHint(ctx: android.content.Context): TextView {
        return TextView(ctx).apply {
            textSize = 12f
            visibility = View.GONE
            layoutParams = lp(ctx).apply { bottomMargin = d(ctx, 8) }
        }
    }

    protected fun lp(ctx: android.content.Context) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    )

    protected fun observeBanners(
        errorBannerView: LinearLayout,
        successBannerView: LinearLayout? = null,
        onSuccess: ((String) -> Unit)? = null
    ) {
        host?.viewLifecycleOwner?.lifecycleScope?.launch {
            var autoDismissJob: kotlinx.coroutines.Job? = null
            var isFirstEmission = true

            host?.authViewModel?.state?.collect { state ->
                if (isFirstEmission) {
                    isFirstEmission = false
                    return@collect
                }

                state.errorMessage?.let { msg ->
                    val clean = cleanErrorMessage(msg)
                    (errorBannerView.findViewWithTag<TextView>("error_text"))?.text = clean
                    errorBannerView.visibility = View.VISIBLE
                    successBannerView?.visibility = View.GONE
                    autoDismissJob?.cancel()
                    autoDismissJob = launch {
                        kotlinx.coroutines.delay(10_000)
                        host?.authViewModel?.clearMessages()
                    }
                } ?: run { errorBannerView.visibility = View.GONE }

                state.successMessage?.let { msg ->
                    (successBannerView?.findViewWithTag<TextView>("success_text"))?.text = msg
                    successBannerView?.visibility = View.VISIBLE
                    errorBannerView.visibility = View.GONE
                    autoDismissJob?.cancel()
                    autoDismissJob = launch {
                        kotlinx.coroutines.delay(10_000)
                        host?.authViewModel?.clearMessages()
                    }
                    onSuccess?.invoke(msg)
                } ?: run { successBannerView?.visibility = View.GONE }
            }
        }
    }

    private fun cleanErrorMessage(raw: String): String {
        val colonStripped = raw.replace(Regex("^\\d+:\\s*"), "").trim()
        return when {
            colonStripped.isEmpty() -> "Something went wrong. Please try again."
            colonStripped.contains("not blacklisted", ignoreCase = true) -> "This account is not blacklisted and does not require recovery."
            colonStripped.contains("blacklisted", ignoreCase = true) -> "This account is blacklisted. Use your backup key to recover access."
            colonStripped.contains("session expired", ignoreCase = true) -> "Your session has expired. Please log in again."
            colonStripped.contains("invalid token", ignoreCase = true) -> "Authentication failed. Please log in again."
            colonStripped.contains("email not verified", ignoreCase = true) -> "Please verify your email before logging in."
            colonStripped.contains("wrong password", ignoreCase = true) || colonStripped.contains("invalid credential", ignoreCase = true) -> "Incorrect email or password."
            colonStripped.contains("no account", ignoreCase = true) || colonStripped.contains("user not found", ignoreCase = true) -> "No account found with this email."
            colonStripped.contains("already in use", ignoreCase = true) -> "This email is already registered. Try logging in instead."
            colonStripped.contains("weak password", ignoreCase = true) -> "Password is too weak. Use at least 6 characters."
            colonStripped.contains("network", ignoreCase = true) -> "Network error. Check your connection and try again."
            colonStripped.contains("too many", ignoreCase = true) -> "Too many attempts. Please wait and try again."
            colonStripped.contains("backup key", ignoreCase = true) || colonStripped.contains("invalid backup", ignoreCase = true) -> "Invalid backup key. Please check and try again."
            else -> colonStripped
        }
    }

    protected fun observeErrors(
        errorLbl: TextView,
        successLbl: TextView? = null,
        onSuccess: ((String) -> Unit)? = null
    ) {
        host?.viewLifecycleOwner?.lifecycleScope?.launch {
            host?.authViewModel?.state?.collect { state ->
                state.errorMessage?.let {
                    errorLbl.text = cleanErrorMessage(it)
                    errorLbl.visibility = View.VISIBLE
                    successLbl?.visibility = View.GONE
                } ?: run { errorLbl.visibility = View.GONE }

                state.successMessage?.let { msg ->
                    successLbl?.text = msg
                    successLbl?.visibility = View.VISIBLE
                    errorLbl.visibility = View.GONE
                    onSuccess?.invoke(msg)
                } ?: run { successLbl?.visibility = View.GONE }
            }
        }
    }
}

// MARK: - Choice Screen
class ChoiceScreen : AuthScreen() {
    override fun buildView(ctx: android.content.Context): View = buildCardView(ctx)

    override fun buildCardView(ctx: android.content.Context): View {
        val cardContent = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = lp(ctx).apply { bottomMargin = d(ctx, 12) }
        }
        row.addView(primaryBtn(ctx, "Sign Up") { host?.showScreen(SignupScreen()) })
        row.addView(secondaryBtn(ctx, "Login") { host?.showScreen(LoginScreen()) })
        cardContent.addView(row)

        cardContent.addView(divider(ctx))

        cardContent.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER
            val density = ctx.resources.displayMetrics.density
            setPadding(0, d(ctx, 14), 0, d(ctx, 14))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.WHITE)
                cornerRadius = 12f * density
                setStroke((1.5f * density).toInt(), android.graphics.Color.parseColor("#E0E0E0"))
            }
            layoutParams = lp(ctx).apply { bottomMargin = d(ctx, 10) }
            isClickable = true
            isFocusable = true

            addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_google)
                val size = d(ctx, 20)
                layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    marginEnd = d(ctx, 10)
                }
            })
            addView(TextView(ctx).apply {
                text = "Continue with Google"
                textSize = 15f
                setTextColor(android.graphics.Color.parseColor("#1F1F1F"))
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            })

            setOnClickListener {
                val activity = host?.activity as? MainActivity ?: return@setOnClickListener
                // Use launchGoogleSignIn() so isLaunchingExternalIntent is set
                // before onStop fires — prevents session being destroyed while
                // the Google sign-in overlay is shown.
                activity.launchGoogleSignIn()
            }
        })

        cardContent.addView(divider(ctx))

        cardContent.addView(fullBtn(ctx, "Recover Blacklisted Account",
            bgColor = "#FDECEA", textColor = "#B3261E") {
            host?.showScreen(RecoverScreen())
        })

        val errBanner = errorBanner(ctx)
        cardContent.addView(errBanner)
        observeBanners(errBanner)

        host?.authViewModel?.state?.value?.sessionExpiredMessage?.let { msg ->
            val density = ctx.resources.displayMetrics.density
            cardContent.addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(d(ctx, 14), d(ctx, 12), d(ctx, 14), d(ctx, 12))
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(android.graphics.Color.parseColor("#FEF3E2"))
                    cornerRadius = 10f * density
                }
                layoutParams = lp(ctx).apply { topMargin = d(ctx, 4) }
                addView(TextView(ctx).apply {
                    text = msg
                    textSize = 13f
                    setTextColor(android.graphics.Color.parseColor("#E37400"))
                    layoutParams = lp(ctx)
                })
            })
        }

        return card(ctx, cardContent)
    }
}

// MARK: - Login Screen
class LoginScreen : AuthScreen() {
    override fun buildView(ctx: android.content.Context): View = buildCardView(ctx)

    override fun buildCardView(ctx: android.content.Context): View {
        val cardContent = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        cardContent.addView(sectionTitle(ctx, "Login"))

        val emailField = inputField(ctx, "Email", isEmail = true)
        val (passContainer, passwordField) = passwordFieldWithToggle(ctx, "Password")
        cardContent.addView(emailField)
        cardContent.addView(passContainer)

        val btnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = lp(ctx).apply { bottomMargin = d(ctx, 8) }
        }
        btnRow.addView(primaryBtn(ctx, "Login") {
            val activity = host?.activity as? MainActivity ?: return@primaryBtn
            val vm = activity.authViewModel
            vm.login(emailField.text.toString(), passwordField.text.toString()) { codes ->
                activity.navigateToBackupCodes(codes, goToApp = true)
            }
        })
        btnRow.addView(secondaryBtn(ctx, "Back") {
            host?.authViewModel?.clearMessages()
            host?.showScreen(ChoiceScreen())
        })
        cardContent.addView(btnRow)

        cardContent.addView(TextView(ctx).apply {
            text = "Forgot password?"
            textSize = 13f
            setTextColor(android.graphics.Color.parseColor("#1A73E8"))
            gravity = android.view.Gravity.END
            layoutParams = lp(ctx).apply { bottomMargin = d(ctx, 4) }
            setOnClickListener { host?.showScreen(ForgotPasswordScreen()) }
        })

        val errBanner = errorBanner(ctx)
        cardContent.addView(errBanner)
        observeBanners(errBanner)
        return card(ctx, cardContent)
    }
}

// MARK: - Signup Screen
class SignupScreen : AuthScreen() {
    override fun buildView(ctx: android.content.Context): View = buildCardView(ctx)

    override fun buildCardView(ctx: android.content.Context): View {
        val cardContent = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        cardContent.addView(sectionTitle(ctx, "Create Account"))

        val emailField = inputField(ctx, "Email", isEmail = true)
        val (passContainer, passwordField) = passwordFieldWithToggle(ctx, "Password")
        val (confirmContainer, confirmField) = passwordFieldWithToggle(ctx, "Confirm Password")
        cardContent.addView(emailField)
        cardContent.addView(passContainer)

        // ── Password requirements — mirrors iOS SignupScreen PasswordRequirement rows ──
        val reqContainer = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = lp(ctx).apply { bottomMargin = d(ctx, 8) }
        }

        data class Req(val label: String, val check: (String) -> Boolean)
        val requirements = listOf(
            Req("At least 8 characters")  { it.length >= 8 },
            Req("One uppercase letter")   { it.any { c -> c.isUpperCase() } },
            Req("One lowercase letter")   { it.any { c -> c.isLowerCase() } },
            Req("One number")             { it.any { c -> c.isDigit() } },
            Req("One special character")  { pw -> pw.any { c -> c in "!@#\$%^&*()_+-=[]{}|;':\",./<>?" } }
        )

        val reqRows = requirements.map { req ->
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                layoutParams = lp(ctx).apply { bottomMargin = d(ctx, 2) }
            }
            val dot = TextView(ctx).apply {
                text = "○"
                textSize = 11f
                setTextColor(android.graphics.Color.parseColor("#9AA0A6"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = d(ctx, 6) }
            }
            val label = TextView(ctx).apply {
                text = req.label
                textSize = 12f
                setTextColor(android.graphics.Color.parseColor("#9AA0A6"))
            }
            row.addView(dot)
            row.addView(label)
            reqContainer.addView(row)
            Triple(row, dot, label)
        }
        cardContent.addView(reqContainer)

        fun updateRequirements(pw: String) {
            if (pw.isEmpty()) {
                reqContainer.visibility = View.GONE
                return
            }
            reqContainer.visibility = View.VISIBLE
            requirements.forEachIndexed { i, req ->
                val met = req.check(pw)
                val (_, dot, label) = reqRows[i]
                dot.text = if (met) "●" else "○"
                val color = if (met) "#1E8E3E" else "#9AA0A6"
                dot.setTextColor(android.graphics.Color.parseColor(color))
                label.setTextColor(android.graphics.Color.parseColor(color))
            }
        }

        passwordField.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) { updateRequirements(s?.toString() ?: "") }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })
        // ── End password requirements ──────────────────────────────────────────────────

        cardContent.addView(confirmContainer)

        val hint = matchHint(ctx)
        cardContent.addView(hint)

        confirmField.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) {
                val match = passwordField.text.toString() == s.toString()
                hint.visibility = View.VISIBLE
                hint.text = if (match) "Passwords match" else "Passwords do not match"
                hint.setTextColor(
                    if (match) android.graphics.Color.parseColor("#1E8E3E")
                    else android.graphics.Color.parseColor("#B3261E")
                )
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })

        val btnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = lp(ctx)
        }
        btnRow.addView(primaryBtn(ctx, "Sign Up") {
            val vm = host?.authViewModel ?: return@primaryBtn
            val email = emailField.text.toString().trim()
            val password = passwordField.text.toString()
            val confirm = confirmField.text.toString()
            if (email.isEmpty() || password.isEmpty()) return@primaryBtn
            if (password != confirm) return@primaryBtn
            vm.signUp(email, password)
        })
        btnRow.addView(secondaryBtn(ctx, "Back") {
            host?.authViewModel?.clearMessages()
            host?.showScreen(ChoiceScreen())
        })
        cardContent.addView(btnRow)

        val errBanner = errorBanner(ctx)
        cardContent.addView(errBanner)

        observeBanners(errBanner, onSuccess = { email ->
            host?.showScreen(VerificationSentScreen(email))
        })

        return card(ctx, cardContent)
    }
}

// MARK: - Recover Screen
class RecoverScreen : AuthScreen() {
    private var useGoogle = false

    override fun buildView(ctx: android.content.Context): View = buildCardView(ctx)

    override fun buildCardView(ctx: android.content.Context): View {
        val cardContent = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        cardContent.addView(sectionTitle(ctx, "Recover Account"))

        val density = ctx.resources.displayMetrics.density
        val tabRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.parseColor("#F8F9FA"))
                cornerRadius = 10f * density
                setStroke(1, android.graphics.Color.parseColor("#E0E0E0"))
            }
            layoutParams = lp(ctx).apply { bottomMargin = d(ctx, 16) }
            setPadding(d(ctx, 4), d(ctx, 4), d(ctx, 4), d(ctx, 4))
        }

        fun makeTab(label: String): TextView {
            return TextView(ctx).apply {
                text = label
                textSize = 13f
                gravity = android.view.Gravity.CENTER
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                setPadding(0, d(ctx, 10), 0, d(ctx, 10))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        }

        val emailTab = makeTab("System")
        val googleTab = makeTab("Google")
        tabRow.addView(emailTab)
        tabRow.addView(googleTab)
        cardContent.addView(tabRow)

        fun refreshTabs() {
            listOf(emailTab to !useGoogle, googleTab to useGoogle).forEach { (tab, selected) ->
                if (selected) {
                    tab.setTextColor(android.graphics.Color.parseColor("#1A73E8"))
                    tab.background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(android.graphics.Color.WHITE)
                        cornerRadius = 8f * density
                    }
                } else {
                    tab.setTextColor(android.graphics.Color.parseColor("#5F6368"))
                    tab.background = null
                }
            }
        }
        refreshTabs()

        val emailField = inputField(ctx, "Email", isEmail = true)
        val (passContainer, passwordField) = passwordFieldWithToggle(ctx, "Password")
        val backupFieldEmail = backupKeyField(ctx)
        val backupFieldGoogle = backupKeyField(ctx).apply { visibility = View.GONE }
        cardContent.addView(emailField)
        cardContent.addView(passContainer)
        cardContent.addView(backupFieldEmail)
        cardContent.addView(backupFieldGoogle)

        val errBanner = errorBanner(ctx)
        val sucBanner = successBanner(ctx)
        cardContent.addView(errBanner)
        cardContent.addView(sucBanner)

        val btnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = lp(ctx).apply { topMargin = d(ctx, 8) }
        }
        btnRow.addView(primaryBtn(ctx, "Recover") {
            val vm = host?.authViewModel ?: return@primaryBtn
            if (useGoogle) {
                val activity = host?.activity as? MainActivity ?: return@primaryBtn
                activity.launchGoogleRecover(backupFieldGoogle.text.toString().trim(), vm)
            } else {
                vm.recoverAccount(
                    emailField.text.toString(),
                    passwordField.text.toString(),
                    backupFieldEmail.text.toString().trim()
                )
            }
        })
        btnRow.addView(secondaryBtn(ctx, "Back") {
            host?.authViewModel?.clearMessages()
            host?.showScreen(ChoiceScreen())
        })
        cardContent.addView(btnRow)

        emailTab.setOnClickListener {
            useGoogle = false
            emailField.visibility = View.VISIBLE
            passContainer.visibility = View.VISIBLE
            backupFieldEmail.visibility = View.VISIBLE
            backupFieldGoogle.visibility = View.GONE
            refreshTabs()
            host?.authViewModel?.clearMessages()
        }
        googleTab.setOnClickListener {
            useGoogle = true
            emailField.visibility = View.GONE
            passContainer.visibility = View.GONE
            backupFieldEmail.visibility = View.GONE
            backupFieldGoogle.visibility = View.VISIBLE
            refreshTabs()
            host?.authViewModel?.clearMessages()
        }

        // Show errors in the banner as normal
        observeBanners(errBanner)

        // Handle success separately — mirrors iOS onChange(of: authVM.successMessage).
        // Using observeBanners for success here is unsafe: its internal 10-second auto-dismiss
        // races with the dialog, so clearMessages() can fire before the user taps OK and the
        // navigation to LoginScreen never happens.
        host?.viewLifecycleOwner?.lifecycleScope?.launch {
            var isFirstEmission = true
            host?.authViewModel?.state?.collect { state ->
                if (isFirstEmission) { isFirstEmission = false; return@collect }
                state.successMessage ?: return@collect
                host?.authViewModel?.clearMessages()
                // Button action differs by recovery path:
                //   System → go to LoginScreen (user enters email + password manually)
                //   Google → launch Google sign-in directly (account was already chosen during
                //            recovery, so re-prompting is seamless and avoids a dead login screen)
                val buttonLabel = if (useGoogle) "Sign in with Google" else "Go to Login"
                android.app.AlertDialog.Builder(ctx)
                    .setTitle("Account Recovered")
                    .setMessage("Your account has been successfully recovered.")
                    .setCancelable(false)
                    .setPositiveButton(buttonLabel) { _, _ ->
                        if (useGoogle) {
                            val activity = host?.activity as? MainActivity
                            activity?.launchGoogleSignIn()
                        } else {
                            host?.showScreen(LoginScreen())
                        }
                    }
                    .show()
            }
        }
        return card(ctx, cardContent)
    }
}

// MARK: - Forgot Password Screen
class ForgotPasswordScreen : AuthScreen() {
    override fun buildView(ctx: android.content.Context): View = buildCardView(ctx)

    override fun buildCardView(ctx: android.content.Context): View {
        val cardContent = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        cardContent.addView(sectionTitle(ctx, "Reset Password"))

        val emailField = inputField(ctx, "Email", isEmail = true)
        val backupField = backupKeyField(ctx)
        val (newPassContainer, newPassField) = passwordFieldWithToggle(ctx, "New Password")
        val (confirmContainer, confirmPassField) = passwordFieldWithToggle(ctx, "Confirm New Password")
        cardContent.addView(emailField)
        cardContent.addView(backupField)
        cardContent.addView(newPassContainer)
        cardContent.addView(confirmContainer)

        val hint = matchHint(ctx)
        cardContent.addView(hint)

        confirmPassField.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) {
                val match = newPassField.text.toString() == s.toString()
                hint.visibility = View.VISIBLE
                hint.text = if (match) "Passwords match" else "Passwords do not match"
                hint.setTextColor(
                    if (match) android.graphics.Color.parseColor("#1E8E3E")
                    else android.graphics.Color.parseColor("#B3261E")
                )
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })

        val errBanner = errorBanner(ctx)
        val sucBanner = successBanner(ctx)
        cardContent.addView(errBanner)
        cardContent.addView(sucBanner)

        val btnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = lp(ctx).apply { topMargin = d(ctx, 8) }
        }
        btnRow.addView(primaryBtn(ctx, "Reset Password") {
            if (newPassField.text.toString() != confirmPassField.text.toString()) return@primaryBtn
            host?.authViewModel?.resetPassword(
                emailField.text.toString(),
                backupField.text.toString().trim(),
                newPassField.text.toString()
            )
        })
        btnRow.addView(secondaryBtn(ctx, "Back") {
            host?.authViewModel?.clearMessages()
            host?.showScreen(LoginScreen())
        })
        cardContent.addView(btnRow)

        observeBanners(errBanner, sucBanner) {
            android.app.AlertDialog.Builder(ctx)
                .setTitle("Account Recovered")
                .setMessage("Your account has been successfully recovered. Please log in.")
                .setPositiveButton("OK") { _, _ ->
                    host?.authViewModel?.clearMessages()
                    host?.showScreen(ChoiceScreen())
                }
                .show()
        }
        return card(ctx, cardContent)
    }
}

// MARK: - Verification Sent Screen
class VerificationSentScreen(private val email: String) : AuthScreen() {
    override fun buildView(ctx: android.content.Context): View = buildCardView(ctx)

    override fun buildCardView(ctx: android.content.Context): View {
        val cardContent = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
        }

        cardContent.addView(FrameLayout(ctx).apply {
            val size = d(ctx, 72)
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                bottomMargin = d(ctx, 20)
            }
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(android.graphics.Color.parseColor("#E8F0FE"))
            }
            addView(ImageView(ctx).apply {
                setImageResource(android.R.drawable.sym_action_email)
                setColorFilter(android.graphics.Color.parseColor("#1A73E8"))
                setPadding(d(ctx, 16), d(ctx, 16), d(ctx, 16), d(ctx, 16))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            })
        })

        cardContent.addView(TextView(ctx).apply {
            text = "Check your inbox"
            textSize = 20f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setTextColor(android.graphics.Color.parseColor("#1F1F1F"))
            gravity = android.view.Gravity.CENTER
            layoutParams = lp(ctx).apply { bottomMargin = d(ctx, 8) }
        })

        cardContent.addView(TextView(ctx).apply {
            text = "A verification link was sent to"
            textSize = 14f
            setTextColor(android.graphics.Color.parseColor("#5F6368"))
            gravity = android.view.Gravity.CENTER
            layoutParams = lp(ctx).apply { bottomMargin = d(ctx, 4) }
        })

        cardContent.addView(TextView(ctx).apply {
            text = email
            textSize = 14f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setTextColor(android.graphics.Color.parseColor("#1A73E8"))
            gravity = android.view.Gravity.CENTER
            layoutParams = lp(ctx).apply { bottomMargin = d(ctx, 16) }
        })

        cardContent.addView(TextView(ctx).apply {
            text = "Click the link in the email then come back and log in."
            textSize = 13f
            setTextColor(android.graphics.Color.parseColor("#5F6368"))
            gravity = android.view.Gravity.CENTER
            layoutParams = lp(ctx).apply { bottomMargin = d(ctx, 24) }
        })

        cardContent.addView(fullBtn(ctx, "Go to Login") {
            host?.authViewModel?.clearMessages()
            host?.showScreen(LoginScreen())
        })

        return card(ctx, cardContent)
    }
}