package com.android.securesigningportal

import android.os.Bundle
import android.view.*
import android.widget.*
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class ProfileFragment : Fragment() {

    companion object {
        fun newInstance(
            onLostPhone: () -> Unit,
            onLogout: () -> Unit
        ) = ProfileFragment().apply {
            this.onLostPhone = onLostPhone
            this.onLogout = onLogout
        }

    }  // end companion object

    private var onLostPhone: (() -> Unit)? = null
    private var onLogout: (() -> Unit)? = null
    private val authViewModel: AuthViewModel by activityViewModels()


    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        val ctx = requireContext()

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(android.graphics.Color.parseColor("#F8F9FA"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        root.addView(buildToolbar(ctx, "Profile"))

        val scrollView = ScrollView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        val contentContainer = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 16), dp(ctx, 20), dp(ctx, 16), dp(ctx, 20))
        }
        scrollView.addView(contentContainer)
        root.addView(scrollView)

        contentContainer.addView(loadingView(ctx, "Loading profile..."))

        viewLifecycleOwner.lifecycleScope.launch {
            val user = FirebaseAuth.getInstance().currentUser ?: return@launch
            try {
                val token = user.getIdToken(false).await().token ?: return@launch
                val profile = ApiService.shared.getProfile(token)
                contentContainer.removeAllViews()
                renderProfile(contentContainer, profile)
            } catch (e: Exception) {
                contentContainer.removeAllViews()
                contentContainer.addView(errorView(ctx, e.message ?: "Could not load profile.") {
                    parentFragmentManager.beginTransaction()
                        .replace(requireView().parent as? Int ?: 0,
                            newInstance(onLostPhone ?: {}, onLogout ?: {}))
                        .commit()
                })
            }
        }

        var previousCanSign = authViewModel.state.value.canSign
        var previousKeySource = authViewModel.state.value.keySource
        viewLifecycleOwner.lifecycleScope.launch {
            authViewModel.state.collect { state ->
                val canSignChanged   = state.canSign   != previousCanSign
                val keySourceChanged = state.keySource != previousKeySource
                if (canSignChanged || keySourceChanged) {
                    previousCanSign   = state.canSign
                    previousKeySource = state.keySource
                    val user = FirebaseAuth.getInstance().currentUser ?: return@collect
                    val token = runCatching { user.getIdToken(false).await().token }.getOrNull() ?: return@collect
                    val profile = runCatching { ApiService.shared.getProfile(token) }.getOrNull() ?: return@collect
                    contentContainer.removeAllViews()
                    renderProfile(contentContainer, profile)
                }
            }
        }

        return root
    }

    private fun renderProfile(container: LinearLayout, profile: UserProfile) {
        val ctx = requireContext()
        container.addView(avatarCard(ctx, profile))
        container.addView(spacer(ctx, 16))
        container.addView(infoCard(ctx, profile))
        container.addView(spacer(ctx, 16))
        val cert = CryptoService.shared.loadCertificate()
        if (cert != null && authViewModel.state.value.canSign) {
            container.addView(certificateCard(ctx, cert))
            container.addView(spacer(ctx, 16))
        }
        container.addView(actionCard(ctx))
    }

    // ── Certificate Card ──────────────────────────────────────────────────────

    private fun certificateCard(ctx: android.content.Context, cert: java.security.cert.X509Certificate): LinearLayout {
        val density = ctx.resources.displayMetrics.density
        val msUntilExpiry = cert.notAfter.time - java.util.Date().time
        val daysUntilExpiry = (msUntilExpiry / (1000L * 60 * 60 * 24)).toInt()
        val isExpired = daysUntilExpiry < 0
        val isExpiringSoon = !isExpired && daysUntilExpiry <= 15

        fun parseCN(dn: String) = dn.split(",")
            .firstOrNull { it.trim().startsWith("CN=") }?.trim()?.removePrefix("CN=")?.trim() ?: dn

        val issuerCN  = parseCN(cert.issuerX500Principal.name).ifEmpty { "CA" }
        val subjectCN = parseCN(cert.subjectX500Principal.name).ifEmpty { cert.subjectX500Principal.name }
        val serial    = cert.serialNumber.toString(16).uppercase().trimStart('0').ifEmpty { "0" }
        val sdf       = java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.getDefault())

        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.WHITE); cornerRadius = 16f * density
            }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }

        val headerRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, 16), dp(ctx, 16), dp(ctx, 16), dp(ctx, 10))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        headerRow.addView(TextView(ctx).apply {
            text = "Signing Certificate"; textSize = 14f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
            setTextColor(android.graphics.Color.parseColor("#1F1F1F"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        headerRow.addView(TextView(ctx).apply {
            val isImported = CryptoService.shared.isImported
            text = if (isImported) "Imported" else issuerCN
            textSize = 10f; setTextColor(android.graphics.Color.WHITE)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
            setPadding(dp(ctx, 8), dp(ctx, 4), dp(ctx, 8), dp(ctx, 4))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.parseColor(if (isImported) "#E37400" else "#1A73E8"))
                cornerRadius = 20f * density
            }
        })
        card.addView(headerRow)
        card.addView(View(ctx).apply {
            setBackgroundColor(android.graphics.Color.parseColor("#F0F0F0"))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
        })

        when {
            isExpired -> card.addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(dp(ctx, 16), dp(ctx, 10), dp(ctx, 16), dp(ctx, 10))
                setBackgroundColor(android.graphics.Color.parseColor("#B3261E"))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                addView(TextView(ctx).apply {
                    text = "⛔  Certificate EXPIRED on ${sdf.format(cert.notAfter)}"; textSize = 12f
                    setTextColor(android.graphics.Color.WHITE)
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
                })
            })
            isExpiringSoon -> card.addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(dp(ctx, 16), dp(ctx, 10), dp(ctx, 16), dp(ctx, 10))
                setBackgroundColor(android.graphics.Color.parseColor("#E37400"))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                addView(TextView(ctx).apply {
                    text = "⚠  Expires in $daysUntilExpiry day${if (daysUntilExpiry == 1) "" else "s"} — ${sdf.format(cert.notAfter)}"
                    textSize = 12f; setTextColor(android.graphics.Color.WHITE)
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
                })
            })
        }

        listOf(
            "Subject"     to subjectCN,
            "Issuer"      to issuerCN,
            "Serial"      to serial,
            "Key Type"    to (if (cert.publicKey.algorithm == "EC") "ECDSA" else cert.publicKey.algorithm),
            "Valid From"  to sdf.format(cert.notBefore),
            "Valid Until" to sdf.format(cert.notAfter)
        ).forEachIndexed { i, (label, value) ->
            if (i > 0) card.addView(View(ctx).apply {
                setBackgroundColor(android.graphics.Color.parseColor("#F0F0F0"))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                    .apply { marginStart = dp(ctx, 16) }
            })
            card.addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(ctx, 16), dp(ctx, 12), dp(ctx, 16), dp(ctx, 12))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                addView(TextView(ctx).apply {
                    text = label; textSize = 11f
                    setTextColor(android.graphics.Color.parseColor("#9AA0A6"))
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                        .apply { bottomMargin = dp(ctx, 2) }
                })
                addView(TextView(ctx).apply {
                    text = value; textSize = 13f
                    setTextColor(android.graphics.Color.parseColor("#1F1F1F"))
                    setSingleLine(false); setHorizontallyScrolling(false)
                })
            })
        }

        card.addView(View(ctx).apply {
            setBackgroundColor(android.graphics.Color.parseColor("#F0F0F0"))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
        })

        card.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER
            setPadding(dp(ctx, 8), dp(ctx, 14), dp(ctx, 8), dp(ctx, 14))
            isClickable = true; isFocusable = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(ImageView(ctx).apply {
                setImageResource(android.R.drawable.ic_menu_share)
                setColorFilter(android.graphics.Color.parseColor("#1A73E8"))
                val sz = dp(ctx, 18)
                layoutParams = LinearLayout.LayoutParams(sz, sz).apply { marginEnd = dp(ctx, 8) }
            })
            addView(TextView(ctx).apply {
                text = "Export Certificate (.pem)"; textSize = 14f
                setTextColor(android.graphics.Color.parseColor("#1A73E8"))
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
            })
            setOnClickListener { exportCertificate(ctx) }
        })

        return card
    }

    private fun exportCertificate(ctx: android.content.Context) {
        val pem = CryptoService.shared.loadCertificatePEM() ?: run {
            android.widget.Toast.makeText(ctx, "No certificate to export", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val tempFile = java.io.File(ctx.cacheDir, "certificate.pem")
            tempFile.writeText(pem)
            val uri = androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.provider", tempFile)
            val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "application/x-pem-file"
                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            requireActivity().startActivity(android.content.Intent.createChooser(intent, "Export Certificate"))
        } catch (e: Exception) {
            android.widget.Toast.makeText(ctx, "Export failed: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun avatarCard(ctx: android.content.Context, profile: UserProfile): LinearLayout {
        val density = ctx.resources.displayMetrics.density
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            setPadding(dp(ctx, 24), dp(ctx, 32), dp(ctx, 24), dp(ctx, 32))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.WHITE); cornerRadius = 16f * density
            }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)

            addView(FrameLayout(ctx).apply {
                val size = dp(ctx, 80)
                layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    gravity = android.view.Gravity.CENTER_HORIZONTAL; bottomMargin = dp(ctx, 16)
                }
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(android.graphics.Color.parseColor("#1A73E8"))
                }
                addView(TextView(ctx).apply {
                    text = profile.avatarLetter; textSize = 32f
                    setTextColor(android.graphics.Color.WHITE)
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                    gravity = android.view.Gravity.CENTER
                    layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                })
            })

            addView(TextView(ctx).apply {
                text = profile.username; textSize = 20f
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                setTextColor(android.graphics.Color.parseColor("#1F1F1F")); gravity = android.view.Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { bottomMargin = if (profile.isBlacklisted) dp(ctx, 16) else 0 }
            })

            if (profile.isBlacklisted) {
                val density2 = ctx.resources.displayMetrics.density
                addView(TextView(ctx).apply {
                    text = "Account Blacklisted"; textSize = 12f
                    setTextColor(android.graphics.Color.parseColor("#B3261E"))
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                    setPadding(dp(ctx, 16), dp(ctx, 6), dp(ctx, 16), dp(ctx, 6))
                    background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(android.graphics.Color.parseColor("#FDECEA")); cornerRadius = 20f * density2
                    }
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                        .apply { gravity = android.view.Gravity.CENTER_HORIZONTAL }
                })
            }
        }
    }

    private fun infoCard(ctx: android.content.Context, profile: UserProfile): LinearLayout {
        val density = ctx.resources.displayMetrics.density
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.WHITE); cornerRadius = 16f * density
            }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(infoRow(ctx, "Email", profile.email ?: "—", false))
            addView(thinDivider(ctx))
            addView(infoRow(ctx, "Account", profile.providerDisplay, false))
        }
    }

    private fun infoRow(ctx: android.content.Context, label: String, value: String, isFirst: Boolean): LinearLayout {
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 20), dp(ctx, 16), dp(ctx, 20), dp(ctx, 16))
            addView(TextView(ctx).apply {
                text = label; textSize = 11f
                setTextColor(android.graphics.Color.parseColor("#9AA0A6"))
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                letterSpacing = 0.08f
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { bottomMargin = dp(ctx, 2) }
            })
            addView(TextView(ctx).apply {
                text = value; textSize = 15f; setTextColor(android.graphics.Color.parseColor("#1F1F1F"))
            })
        }
    }

    private fun actionCard(ctx: android.content.Context): LinearLayout {
        val density = ctx.resources.displayMetrics.density
        val canSign = authViewModel.state.value.canSign
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            if (canSign) {
                addView(signingFormatCard(ctx))
                addView(spacer(ctx, 12))
                addView(actionRow(ctx, label = "Clear Certificate",
                    subtitle = "Deletes keys and certificate",
                    textColor = android.graphics.Color.parseColor("#1F1F1F"),
                    bgColor = android.graphics.Color.WHITE, cornerRadius = 16f * density,
                    iconRes = android.R.drawable.ic_menu_rotate,
                    iconTint = android.graphics.Color.parseColor("#E37400")
                ) {
                    android.app.AlertDialog.Builder(ctx)
                        .setTitle("Clear Certificate")
                        .setMessage("This will revoke your current certificate and delete your local signing key. A new certificate will be issued automatically on your next login.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Reset") { _, _ -> authViewModel.resetSigningCertificate() }
                        .show()
                })
                addView(spacer(ctx, 8))
                addView(actionRow(ctx, label = "Import Certificate",
                    subtitle = "Import an external certificate (.pfx/.p12)",
                    textColor = android.graphics.Color.parseColor("#1F1F1F"),
                    bgColor = android.graphics.Color.WHITE, cornerRadius = 16f * density,
                    iconRes = android.R.drawable.ic_input_add,
                    iconTint = android.graphics.Color.parseColor("#6200EE")
                ) { showImportPFXPicker() })
                addView(spacer(ctx, 12))
            }
            if (authViewModel.state.value.keySource == "imported" && canSign) {
                addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL
                    setPadding(dp(ctx, 16), dp(ctx, 12), dp(ctx, 16), dp(ctx, 12))
                    setBackgroundColor(android.graphics.Color.parseColor("#FF6D00"))
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                        .apply { bottomMargin = dp(ctx, 12) }
                    addView(TextView(ctx).apply {
                        text = "⚠ Imported credentials active — private key not in hardware security module"
                        textSize = 12f; setTextColor(android.graphics.Color.WHITE)
                        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    })
                })
            }
            addView(actionRow(ctx, label = "Report Compromised Device",
                subtitle = if (!canSign) "Not available, this device belongs to another user" else null,
                textColor = if (canSign) android.graphics.Color.parseColor("#1F1F1F")
                else android.graphics.Color.parseColor("#9AA0A6"),
                bgColor = android.graphics.Color.WHITE, cornerRadius = 16f * density,
                iconRes = android.R.drawable.ic_dialog_alert,
                iconTint = if (canSign) android.graphics.Color.parseColor("#B3261E")
                else android.graphics.Color.parseColor("#9AA0A6"),
                disabled = !canSign
            ) { if (canSign) onLostPhone?.invoke() })
            addView(spacer(ctx, 12))
            addView(actionRow(ctx, label = "Logout",
                textColor = android.graphics.Color.parseColor("#1F1F1F"),
                bgColor = android.graphics.Color.WHITE, cornerRadius = 16f * density,
                iconRes = android.R.drawable.ic_lock_power_off,
                iconTint = android.graphics.Color.parseColor("#B3261E")
            ) { onLogout?.invoke() })
        }
    }

    private fun signingFormatCard(ctx: android.content.Context): LinearLayout {
        val density = ctx.resources.displayMetrics.density
        val prefs = android.preference.PreferenceManager.getDefaultSharedPreferences(ctx)
        var selected = prefs.getString("signingFormat", "pkcs7") ?: "pkcs7"
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 16), dp(ctx, 16), dp(ctx, 16), dp(ctx, 16))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.WHITE); cornerRadius = 16f * density
            }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        card.addView(TextView(ctx).apply {
            text = "Signing Format"; textSize = 15f
            setTextColor(android.graphics.Color.parseColor("#1F1F1F"))
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(ctx, 4) }
        })
        val descText = TextView(ctx).apply {
            textSize = 12f; setTextColor(android.graphics.Color.parseColor("#5F6368"))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(ctx, 12) }
        }
        fun updateDesc() {
            descText.text = if (selected == "pkcs7")
                "Standard format"
            else "Raw ECDSA signature bytes"
        }
        updateDesc(); card.addView(descText)
        val pillRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.parseColor("#F0F0F0")); cornerRadius = 10f * density
            }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(ctx, 8) }
        }
        listOf("PKCS#7" to "pkcs7", "Raw" to "raw").forEach { (lbl, key) ->
            pillRow.addView(TextView(ctx).apply {
                text = lbl; textSize = 14f; gravity = android.view.Gravity.CENTER
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                setPadding(0, dp(ctx, 10), 0, dp(ctx, 10))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                fun refresh(isSel: Boolean) {
                    if (isSel) {
                        setTextColor(android.graphics.Color.WHITE)
                        background = android.graphics.drawable.GradientDrawable().apply {
                            setColor(android.graphics.Color.parseColor("#1A73E8")); cornerRadius = 10f * density
                        }
                    } else { setTextColor(android.graphics.Color.parseColor("#5F6368")); background = null }
                }
                refresh(selected == key)
                setOnClickListener {
                    selected = key; prefs.edit().putString("signingFormat", key).apply(); updateDesc()
                    (parent as? LinearLayout)?.let { row ->
                        val keys = listOf("pkcs7", "raw")
                        for (i in 0 until row.childCount) {
                            val pill = row.getChildAt(i) as? TextView ?: continue
                            val isSel = keys.getOrNull(i) == key
                            if (isSel) {
                                pill.setTextColor(android.graphics.Color.WHITE)
                                pill.background = android.graphics.drawable.GradientDrawable().apply {
                                    setColor(android.graphics.Color.parseColor("#1A73E8")); cornerRadius = 10f * density
                                }
                            } else { pill.setTextColor(android.graphics.Color.parseColor("#5F6368")); pill.background = null }
                        }
                    }
                }
            })
        }
        card.addView(pillRow)
        return card
    }

    private fun showImportPFXPicker() {
        val activity = requireActivity() as? MainActivity ?: return
        activity.launchPfxPicker { data ->
            val uri = data?.data ?: return@launchPfxPicker
            val bytes = try {
                requireContext().contentResolver.openInputStream(uri)?.readBytes()
            } catch (e: Exception) { null } ?: return@launchPfxPicker

            val editText = android.widget.EditText(requireContext()).apply {
                inputType = android.text.InputType.TYPE_CLASS_TEXT or
                        android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                hint = "PFX Password"
            }
            android.app.AlertDialog.Builder(requireContext())
                .setTitle("Enter PFX Password")
                .setView(editText)
                .setPositiveButton("Import") { _, _ ->
                    authViewModel.importPFX(requireContext(), bytes, editText.text.toString())

                    // Observe the one-shot result and show a professional dialog.
                    // The job is cancelled when the fragment's view lifecycle ends.
                    viewLifecycleOwner.lifecycleScope.launch {
                        authViewModel.state.collect { state ->
                            when {
                                state.importSuccessMessage != null -> {
                                    authViewModel.clearImportMessages()
                                    if (isAdded) {
                                        android.app.AlertDialog.Builder(requireContext())
                                            .setTitle("Import Successful")
                                            .setMessage(
                                                "Your certificate has been imported successfully " +
                                                        "and is now active for document signing."
                                            )
                                            .setPositiveButton("OK", null)
                                            .show()
                                    }
                                    return@collect   // stop collecting after result
                                }
                                state.importErrorMessage != null -> {
                                    val msg = state.importErrorMessage
                                    authViewModel.clearImportMessages()
                                    if (isAdded) {
                                        android.app.AlertDialog.Builder(requireContext())
                                            .setTitle("Import Failed")
                                            .setMessage(msg)
                                            .setPositiveButton("OK", null)
                                            .show()
                                    }
                                    return@collect   // stop collecting after result
                                }
                            }
                        }
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun actionRow(
        ctx: android.content.Context,
        label: String,
        subtitle: String? = null,
        textColor: Int,
        bgColor: Int,
        cornerRadius: Float,
        iconRes: Int = android.R.drawable.ic_menu_more,
        iconTint: Int = textColor,
        disabled: Boolean = false,
        onClick: () -> Unit
    ): LinearLayout {
        val density = ctx.resources.displayMetrics.density
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, 16), dp(ctx, 16), dp(ctx, 16), dp(ctx, 16))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(bgColor); this.cornerRadius = cornerRadius
            }
            isClickable = !disabled; isFocusable = !disabled
            if (!disabled) setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)

            addView(FrameLayout(ctx).apply {
                val sz = dp(ctx, 36)
                layoutParams = LinearLayout.LayoutParams(sz, sz).apply { marginEnd = dp(ctx, 14) }
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(android.graphics.Color.argb(30,
                        android.graphics.Color.red(iconTint),
                        android.graphics.Color.green(iconTint),
                        android.graphics.Color.blue(iconTint)))
                    this.cornerRadius = 10f * density
                }
                addView(ImageView(ctx).apply {
                    setImageResource(iconRes); setColorFilter(iconTint)
                    val isz = dp(ctx, 20)
                    layoutParams = FrameLayout.LayoutParams(isz, isz, android.view.Gravity.CENTER)
                })
            })

            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(TextView(ctx).apply {
                text = label; textSize = 15f; setTextColor(textColor)
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            })
            if (subtitle != null) {
                col.addView(TextView(ctx).apply {
                    text = subtitle; textSize = 11f
                    setTextColor(android.graphics.Color.parseColor("#9AA0A6"))
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                        .apply { topMargin = dp(ctx, 2) }
                })
            }
            addView(col)

            if (!disabled) addView(TextView(ctx).apply {
                text = "›"; textSize = 20f
                setTextColor(android.graphics.Color.parseColor("#DADCE0"))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { marginStart = dp(ctx, 8) }
            })
        }
    }

    private fun thinDivider(ctx: android.content.Context): View = View(ctx).apply {
        setBackgroundColor(android.graphics.Color.parseColor("#F0F0F0"))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
            .apply { marginStart = dp(ctx, 20) }
    }

    private fun errorView(ctx: android.content.Context, message: String, onRetry: () -> Unit): LinearLayout {
        val density = ctx.resources.displayMetrics.density
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; gravity = android.view.Gravity.CENTER
            setPadding(dp(ctx, 32), dp(ctx, 80), dp(ctx, 32), dp(ctx, 32))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(ImageView(ctx).apply {
                setImageResource(android.R.drawable.ic_dialog_alert)
                setColorFilter(android.graphics.Color.parseColor("#DADCE0"))
                layoutParams = LinearLayout.LayoutParams(dp(ctx, 48), dp(ctx, 48)).apply {
                    gravity = android.view.Gravity.CENTER_HORIZONTAL; bottomMargin = dp(ctx, 16)
                }
            })
            addView(TextView(ctx).apply {
                text = message; textSize = 14f; setTextColor(android.graphics.Color.parseColor("#5F6368"))
                gravity = android.view.Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { bottomMargin = dp(ctx, 24) }
            })
            addView(TextView(ctx).apply {
                text = "Retry"; textSize = 14f; setTextColor(android.graphics.Color.WHITE)
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                gravity = android.view.Gravity.CENTER
                setPadding(dp(ctx, 32), dp(ctx, 12), dp(ctx, 32), dp(ctx, 12))
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(android.graphics.Color.parseColor("#1A73E8")); cornerRadius = 10f * density
                }
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { gravity = android.view.Gravity.CENTER_HORIZONTAL }
                setOnClickListener { onRetry() }
            })
        }
    }

    private fun spacer(ctx: android.content.Context, height: Int): View = View(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, height))
    }
}