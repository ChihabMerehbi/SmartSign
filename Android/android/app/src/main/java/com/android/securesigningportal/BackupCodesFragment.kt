package com.android.securesigningportal

import android.os.Bundle
import android.view.*
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.fragment.app.Fragment

class BackupCodesFragment : Fragment() {

    companion object {
        private const val ARG_CODES      = "codes"
        private const val ARG_GO_TO_APP  = "go_to_app"

        fun newInstance(codes: List<String>, goToApp: Boolean): BackupCodesFragment {
            return BackupCodesFragment().apply {
                arguments = Bundle().apply {
                    putStringArrayList(ARG_CODES, ArrayList(codes))
                    putBoolean(ARG_GO_TO_APP, goToApp)
                }
            }
        }
    }

    private var confirmed = false

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        val codes   = arguments?.getStringArrayList(ARG_CODES) ?: arrayListOf()
        val goToApp = arguments?.getBoolean(ARG_GO_TO_APP) ?: false
        return buildView(codes, goToApp)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    (activity as? MainActivity)?.showAbandonRegistrationDialog()
                }
            }
        )
    }

    override fun onResume() {
        super.onResume()
        activity?.window?.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
    }

    override fun onPause() {
        super.onPause()
        activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    private fun buildView(codes: List<String>, goToApp: Boolean): View {
        val ctx = requireContext()

        val scroll = ScrollView(ctx).apply {
            setBackgroundColor(android.graphics.Color.parseColor("#121725"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(60, 80, 60, 80)
        }

        val keyIcon = TextView(ctx).apply {
            text = "🔑"
            textSize = 48f
            gravity = android.view.Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 24 }
        }

        val headerTitle = TextView(ctx).apply {
            text = "Save Your Backup Keys"
            textSize = 22f
            setTextColor(android.graphics.Color.WHITE)
            gravity = android.view.Gravity.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 16 }
        }

        val headerSubtitle = TextView(ctx).apply {
            text = "These 10 keys are your only way to recover your account or reset your password."
            textSize = 14f
            setTextColor(android.graphics.Color.parseColor("#B3FFFFFF"))
            gravity = android.view.Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 32 }
        }

        val warningBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(android.graphics.Color.parseColor("#26FF8C00"))
            setPadding(32, 24, 32, 24)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 32 }
        }

        val warningIcon = TextView(ctx).apply {
            text = "⚠️"
            textSize = 20f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = 16 }
        }

        val warningText = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val warningLine1 = TextView(ctx).apply {
            text = "Write them down on a different device!"
            textSize = 13f
            setTextColor(android.graphics.Color.parseColor("#FFAA00"))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        warningText.addView(warningLine1)
        warningBox.addView(warningIcon)
        warningBox.addView(warningText)

        val grid = GridLayout(ctx).apply {
            columnCount = 2
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 32 }
        }

        codes.forEachIndexed { index, code ->
            val cell = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = android.view.Gravity.CENTER
                setBackgroundColor(android.graphics.Color.parseColor("#14FFFFFF"))
                setPadding(16, 28, 16, 28)
                val spec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                layoutParams = GridLayout.LayoutParams(spec, spec).apply {
                    width = 0
                    setMargins(8, 8, 8, 8)
                }
            }
            val numLabel = TextView(ctx).apply {
                text = "#${index + 1}"; textSize = 11f
                setTextColor(android.graphics.Color.parseColor("#66FFFFFF"))
                gravity = android.view.Gravity.CENTER
            }
            val codeLabel = TextView(ctx).apply {
                text = code; textSize = 15f
                setTextColor(android.graphics.Color.WHITE)
                gravity = android.view.Gravity.CENTER
                typeface = android.graphics.Typeface.MONOSPACE
                isLongClickable = false
                setTextIsSelectable(false)
            }
            cell.addView(numLabel)
            cell.addView(codeLabel)
            grid.addView(cell)
        }

        val checkRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 24 }
        }

        val checkbox = CheckBox(ctx).apply {
            setButtonTintList(
                android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE)
            )
        }

        val checkLabel = TextView(ctx).apply {
            text = "I have securely stored my keys."
            textSize = 14f
            setTextColor(android.graphics.Color.parseColor("#DDFFFFFF"))
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            ).apply { marginStart = 16 }
        }

        checkRow.addView(checkbox)
        checkRow.addView(checkLabel)

        val continueBtn = Button(ctx).apply {
            text = if (goToApp) "Continue to App" else "Continue to Login"
            setTextColor(android.graphics.Color.WHITE)
            setBackgroundColor(android.graphics.Color.parseColor("#66666666"))
            isEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener {
                val mainActivity = activity as? MainActivity ?: return@setOnClickListener
                if (goToApp) {
                    // goToApp = true always means a brand-new account seeing backup codes for
                    // the first time. The ViewModel only calls onBackupCodes() when the account
                    // has no cert yet — if another device already owned the cert, the ViewModel
                    // sets isConfirmedLoggedIn directly and never reaches this screen.
                    // Therefore we ALWAYS require PIN/biometric here — no cert exists yet for
                    // this new account regardless of what may be left on the device from a
                    // previously blacklisted or signed-out account.
                    val executor = androidx.core.content.ContextCompat.getMainExecutor(ctx)
                    val prompt = androidx.biometric.BiometricPrompt(
                        requireActivity() as androidx.fragment.app.FragmentActivity, executor,
                        object : androidx.biometric.BiometricPrompt.AuthenticationCallback() {
                            override fun onAuthenticationSucceeded(result: androidx.biometric.BiometricPrompt.AuthenticationResult) {
                                mainActivity.authViewModel.requestCertificateIfNeeded()
                                mainActivity.authViewModel.setConfirmedLoggedIn(true)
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
                } else {
                    mainActivity.navigateToAuth()
                }
            }
        }

        checkbox.setOnCheckedChangeListener { _, isChecked ->
            confirmed = isChecked
            continueBtn.isEnabled = isChecked
            continueBtn.setBackgroundColor(
                if (isChecked) android.graphics.Color.parseColor("#2979FF")
                else android.graphics.Color.parseColor("#66666666")
            )
        }

        root.addView(keyIcon)
        root.addView(headerTitle)
        root.addView(headerSubtitle)
        root.addView(warningBox)
        root.addView(grid)
        root.addView(checkRow)
        root.addView(continueBtn)

        scroll.addView(root)
        return scroll
    }
}