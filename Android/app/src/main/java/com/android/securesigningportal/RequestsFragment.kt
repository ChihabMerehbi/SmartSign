package com.android.securesigningportal

import android.os.Bundle
import android.view.*
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.combine

// MARK: - Pending Fragment
class PendingFragment : Fragment() {

    companion object {
        fun newInstance(vm: RequestsViewModel, canSign: Boolean = true) = PendingFragment().apply {
            requestsViewModel = vm
            this.canSign = canSign
        }
    }

    lateinit var requestsViewModel: RequestsViewModel
    var canSign: Boolean = true

    private var isSelectMode = false
    private val selectedIds = mutableSetOf<Int>()

    // References to UI elements that need to be accessed from pendingCard
    private var signSelectedBtn: TextView? = null
    private var signSelectedBar: LinearLayout? = null
    private var listContainer: LinearLayout? = null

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

        // Custom toolbar with select button
        val toolbar = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(android.graphics.Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                addView(TextView(ctx).apply {
                    text = "Pending"; textSize = 22f
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                    setTextColor(android.graphics.Color.parseColor("#1F1F1F"))
                    setPadding(dp(ctx, 20), dp(ctx, 20), dp(ctx, 8), dp(ctx, 16))
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                if (canSign) {
                    addView(TextView(ctx).apply {
                        text = "Select"
                        textSize = 14f
                        setTextColor(android.graphics.Color.parseColor("#1A73E8"))
                        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                        setPadding(dp(ctx, 12), dp(ctx, 20), dp(ctx, 20), dp(ctx, 16))
                        tag = "select_btn"
                    })
                }
            })
            addView(View(ctx).apply {
                setBackgroundColor(android.graphics.Color.parseColor("#E0E0E0"))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
            })
        }
        root.addView(toolbar)

        // canSign = false banner
        if (!canSign) {
            root.addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(dp(ctx, 12), dp(ctx, 14), dp(ctx, 12), dp(ctx, 14))
                setBackgroundColor(android.graphics.Color.parseColor("#FFF3E0"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                )
                addView(ImageView(ctx).apply {
                    setImageResource(android.R.drawable.ic_dialog_alert)
                    setColorFilter(android.graphics.Color.parseColor("#E37400"))
                    val sz = dp(ctx, 20)
                    layoutParams = LinearLayout.LayoutParams(sz, sz).apply { marginEnd = dp(ctx, 10) }
                })
                addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    addView(TextView(ctx).apply {
                        text = "Signing disabled on this device"
                        textSize = 13f; setTextColor(android.graphics.Color.parseColor("#E37400"))
                        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                    })
                    addView(TextView(ctx).apply {
                        text = "This device is registered to another user. You can view requests but cannot sign or deny."
                        textSize = 11f; setTextColor(android.graphics.Color.parseColor("#E37400"))
                    })
                })
            })
        }

        val scrollView = ScrollView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        listContainer = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 16), dp(ctx, 16), dp(ctx, 16), dp(ctx, 16))
        }
        scrollView.addView(listContainer)
        root.addView(scrollView)

        // Sign Selected bottom bar
        signSelectedBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER
            setBackgroundColor(android.graphics.Color.WHITE)
            setPadding(dp(ctx, 16), dp(ctx, 12), dp(ctx, 16), dp(ctx, 12))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            elevation = 8f * ctx.resources.displayMetrics.density
            visibility = View.GONE
            tag = "sign_bar"
        }
        signSelectedBtn = TextView(ctx).apply {
            text = "Sign Selected (0)"
            textSize = 15f
            setTextColor(android.graphics.Color.WHITE)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            gravity = android.view.Gravity.CENTER
            setPadding(dp(ctx, 32), dp(ctx, 14), dp(ctx, 32), dp(ctx, 14))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.parseColor("#1A73E8"))
                cornerRadius = 12f * ctx.resources.displayMetrics.density
            }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        signSelectedBar?.addView(signSelectedBtn)
        root.addView(signSelectedBar)

        // Wire select button
        toolbar.findViewWithTag<TextView>("select_btn")?.setOnClickListener {
            isSelectMode = !isSelectMode
            selectedIds.clear()
            (it as TextView).text = if (isSelectMode) "Cancel" else "Select"
            signSelectedBar?.visibility = if (isSelectMode) View.VISIBLE else View.GONE
            signSelectedBtn?.text = "Sign Selected (0)"
            renderList()
        }

        // Wire sign selected
        signSelectedBtn?.setOnClickListener {
            if (selectedIds.isEmpty()) return@setOnClickListener
            val toSign = requestsViewModel.pendingRequests.filter { it.id in selectedIds }
            if (toSign.isEmpty()) return@setOnClickListener

            val executor = androidx.core.content.ContextCompat.getMainExecutor(ctx)
            val prompt = androidx.biometric.BiometricPrompt(
                requireActivity() as androidx.fragment.app.FragmentActivity, executor,
                object : androidx.biometric.BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: androidx.biometric.BiometricPrompt.AuthenticationResult) {
                        viewLifecycleOwner.lifecycleScope.launch {
                            toSign.forEach { req -> requestsViewModel.acceptRequest(req) }
                            isSelectMode = false
                            selectedIds.clear()
                            signSelectedBar?.visibility = View.GONE
                            toolbar.findViewWithTag<TextView>("select_btn")?.text = "Select"
                        }
                    }
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        if (errorCode != androidx.biometric.BiometricPrompt.ERROR_USER_CANCELED &&
                            errorCode != androidx.biometric.BiometricPrompt.ERROR_NEGATIVE_BUTTON)
                            requestsViewModel.setError("Authentication failed: $errString")
                    }
                    override fun onAuthenticationFailed() {}
                }
            )
            prompt.authenticate(
                androidx.biometric.BiometricPrompt.PromptInfo.Builder()
                    .setTitle("Sign ${toSign.size} Request${if (toSign.size > 1) "s" else ""}")
                    .setSubtitle("Authenticate once to sign all selected requests")
                    .setAllowedAuthenticators(
                        androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG or
                                androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
                    )
                    .build()
            )
        }

        viewLifecycleOwner.lifecycleScope.launch {
            combine(requestsViewModel.requests, requestsViewModel.isLoading) { _, loading -> loading }
                .collect { loading ->
                    when {
                        loading && requestsViewModel.requests.value.isEmpty() -> {
                            listContainer?.removeAllViews()
                            listContainer?.addView(loadingView(ctx, "Loading requests..."))
                        }
                        else -> renderList()
                    }
                }
        }



        return root
    }

    private fun renderList() {
        val container = listContainer ?: return
        container.removeAllViews()
        val requests = requestsViewModel.pendingRequests
        if (requests.isEmpty()) {
            isSelectMode = false
            selectedIds.clear()
            signSelectedBar?.visibility = View.GONE
            view?.findViewWithTag<TextView>("select_btn")?.text = "Select"
            container.addView(emptyView(requireContext(), "No pending requests", "New requests will appear here"))
        } else {
            requests.forEach { req ->
                val card = pendingCard(req)
                card.alpha = 0f
                card.translationY = 40f
                container.addView(card)
                card.animate()
                    .alpha(1f).translationY(0f)
                    .setDuration(300)
                    .setInterpolator(android.view.animation.DecelerateInterpolator())
                    .start()
            }
        }
    }

    private fun pendingCard(request: SigningRequest): View {
        val ctx = requireContext()
        val density = ctx.resources.displayMetrics.density

        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 20), dp(ctx, 20), dp(ctx, 20), dp(ctx, 20))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(ctx, 12) }
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.WHITE)
                cornerRadius = 16f * density
            }
        }

        // Select mode logic
        if (isSelectMode) {
            val isSelected = request.id in selectedIds
            (card.background as? android.graphics.drawable.GradientDrawable)?.apply {
                setColor(
                    if (isSelected) android.graphics.Color.parseColor("#E8F0FE")
                    else android.graphics.Color.WHITE
                )
                setStroke(
                    if (isSelected) 2.dpToPx(ctx) else 0,
                    if (isSelected) android.graphics.Color.parseColor("#1A73E8")
                    else android.graphics.Color.TRANSPARENT
                )
            }

            card.setOnClickListener {
                if (isSelectMode) {
                    if (selectedIds.contains(request.id)) {
                        selectedIds.remove(request.id)
                    } else {
                        selectedIds.add(request.id)
                    }
                    signSelectedBtn?.text = "Sign Selected (${selectedIds.size})"
                    renderList()
                }
            }
        } else {
            // Reset to default background when not in select mode
            (card.background as? android.graphics.drawable.GradientDrawable)?.apply {
                setColor(android.graphics.Color.WHITE)
                setStroke(0, android.graphics.Color.TRANSPARENT)
            }
            card.setOnClickListener(null)
        }

        val headerRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(ctx, 12) }
        }

        headerRow.addView(TextView(ctx).apply {
            text = "REQ-${request.id}"
            textSize = 12f
            setTextColor(android.graphics.Color.parseColor("#1A73E8"))
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })

        // Show checkbox in select mode
        if (isSelectMode) {
            val isSelected = request.id in selectedIds
            headerRow.addView(TextView(ctx).apply {
                text = if (isSelected) "✓" else "○"
                textSize = 20f
                setTextColor(
                    if (isSelected) android.graphics.Color.parseColor("#1A73E8")
                    else android.graphics.Color.parseColor("#9AA0A6")
                )
                setPadding(dp(ctx, 8), 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            })
        } else {
            headerRow.addView(statusBadge(ctx, request.status))
        }

        card.addView(headerRow)

        var showFull = false
        val contentText = TextView(ctx).apply {
            text = request.summary
            textSize = 14f
            setTextColor(android.graphics.Color.parseColor("#1F1F1F"))
            maxLines = 3
            setLineSpacing(0f, 1.4f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(ctx, 6) }
        }

        val toggleBtn = TextView(ctx).apply {
            text = if (request.content != request.summary) "Show more" else ""
            textSize = 12f
            setTextColor(android.graphics.Color.parseColor("#1A73E8"))
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            visibility = if (request.content != request.summary) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(ctx, 8) }
        }

        toggleBtn.setOnClickListener {
            showFull = !showFull
            contentText.setText(if (showFull) request.content else request.summary)
            contentText.maxLines = if (showFull) Int.MAX_VALUE else 3
            toggleBtn.setText(if (showFull) "Show less" else "Show more")
        }

        card.addView(contentText)
        card.addView(toggleBtn)

        card.addView(TextView(ctx).apply {
            text = request.formattedDate
            textSize = 11f
            setTextColor(android.graphics.Color.parseColor("#5F6368"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(ctx, 16) }
        })

        card.addView(View(ctx).apply {
            setBackgroundColor(android.graphics.Color.parseColor("#F0F0F0"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 1
            ).apply { bottomMargin = dp(ctx, 16) }
        })

        // Only add button row if not in select mode
        if (!isSelectMode) {
            val btnRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }

            // Decline — greyed out for read-only
            if (canSign) {
                btnRow.addView(actionButton(ctx, "Decline",
                    android.graphics.Color.parseColor("#FDECEA"),
                    android.graphics.Color.parseColor("#B3261E")) {
                    requestsViewModel.rejectRequest(request)
                })
            } else {
                btnRow.addView(actionButton(ctx, "Cannot Deny",
                    android.graphics.Color.parseColor("#F5F5F5"),
                    android.graphics.Color.parseColor("#9AA0A6")) {})
            }

            btnRow.addView(View(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(dp(ctx, 12), 1)
            })

            // Sign & Accept — biometric/PIN gate, greyed out for read-only
            if (canSign) {
                btnRow.addView(actionButton(ctx, "Sign",
                    android.graphics.Color.parseColor("#E6F4EA"),
                    android.graphics.Color.parseColor("#1E8E3E")) {
                    val executor = androidx.core.content.ContextCompat.getMainExecutor(ctx)
                    val prompt = androidx.biometric.BiometricPrompt(
                        requireActivity() as androidx.fragment.app.FragmentActivity, executor,
                        object : androidx.biometric.BiometricPrompt.AuthenticationCallback() {
                            override fun onAuthenticationSucceeded(result: androidx.biometric.BiometricPrompt.AuthenticationResult) {
                                requestsViewModel.acceptRequest(request)
                            }
                            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                                if (errorCode != androidx.biometric.BiometricPrompt.ERROR_USER_CANCELED &&
                                    errorCode != androidx.biometric.BiometricPrompt.ERROR_NEGATIVE_BUTTON)
                                    requestsViewModel.setError("Authentication failed: $errString")
                            }
                            override fun onAuthenticationFailed() {}
                        }
                    )
                    prompt.authenticate(
                        androidx.biometric.BiometricPrompt.PromptInfo.Builder()
                            .setTitle("Confirm Signing")
                            .setSubtitle("Authenticate to sign REQ-${request.id}")
                            .setAllowedAuthenticators(
                                androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG or
                                        androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
                            )
                            .build()
                    )
                })
            } else {
                btnRow.addView(actionButton(ctx, "Cannot Sign",
                    android.graphics.Color.parseColor("#F5F5F5"),
                    android.graphics.Color.parseColor("#9AA0A6")) {})
            }

            card.addView(btnRow)
        }

        return card
    }

    // Extension function to convert dp to pixels
    private fun Int.dpToPx(ctx: android.content.Context): Int {
        return (this * ctx.resources.displayMetrics.density).toInt()
    }

    private fun actionButton(
        ctx: android.content.Context,
        label: String,
        bgColor: Int,
        textColor: Int,
        onClick: () -> Unit
    ): TextView {
        val density = ctx.resources.displayMetrics.density
        return TextView(ctx).apply {
            text = label
            textSize = 14f
            setTextColor(textColor)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            gravity = android.view.Gravity.CENTER
            setPadding(0, dp(ctx, 12), 0, dp(ctx, 12))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = 10f * density
            }
            setOnClickListener { onClick() }
        }
    }
}

// MARK: - History Fragment
class HistoryFragment : Fragment() {

    companion object {
        fun newInstance(vm: RequestsViewModel) = HistoryFragment().apply {
            requestsViewModel = vm
        }
    }

    lateinit var requestsViewModel: RequestsViewModel
    private var filterState = "all"
    private var searchText = ""
    // Date range filter — null means no bound
    private var fromMs: Long? = null
    private var toMs: Long? = null


    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        val ctx = requireContext()
        val density = ctx.resources.displayMetrics.density

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(android.graphics.Color.parseColor("#F8F9FA"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        root.addView(buildToolbar(ctx, "History"))

        // ── Search bar ────────────────────────────────────────────────────────
        val searchContainer = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, 16), dp(ctx, 8), dp(ctx, 16), dp(ctx, 8))
            setBackgroundColor(android.graphics.Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val searchIcon = ImageView(ctx).apply {
            setImageResource(android.R.drawable.ic_menu_search)
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 20), dp(ctx, 20)).apply { marginEnd = dp(ctx, 12) }
            setColorFilter(android.graphics.Color.parseColor("#5F6368"))
        }
        val searchBar = EditText(ctx).apply {
            hint = "Search by Request ID"
            textSize = 14f
            setTextColor(android.graphics.Color.parseColor("#1F1F1F"))
            setHintTextColor(android.graphics.Color.parseColor("#9AA0A6"))
            background = null
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        searchContainer.addView(searchIcon)
        searchContainer.addView(searchBar)
        root.addView(searchContainer)
        root.addView(View(ctx).apply {
            setBackgroundColor(android.graphics.Color.parseColor("#E0E0E0"))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
        })

        // ── Status filter pills ───────────────────────────────────────────────
        val filterScroll = HorizontalScrollView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            isHorizontalScrollBarEnabled = false
        }
        val pillContainer = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(ctx, 16), dp(ctx, 10), dp(ctx, 16), dp(ctx, 10))
        }
        filterScroll.addView(pillContainer)
        root.addView(filterScroll)

        // ── List ──────────────────────────────────────────────────────────────
        val scrollView = ScrollView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val listContainer = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 16), dp(ctx, 8), dp(ctx, 16), dp(ctx, 16))
        }
        scrollView.addView(listContainer)
        root.addView(scrollView)

        // ── renderFiltered ────────────────────────────────────────────────────

        // Parses the ISO-8601 datetime string used by both createdAt and updatedAt fields.
        fun parseReqTime(raw: String): Long? = runCatching {
            val f = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.getDefault())
            f.parse(raw)?.time
        }.getOrNull()

        fun renderFiltered() {
            val filtered = requestsViewModel.historyRequests.filter { req ->
                val matchesFilter = when (filterState) {
                    "accepted" -> req.status == "accepted"
                    "rejected" -> req.status == "rejected"
                    else -> true
                }
                val matchesSearch = searchText.isEmpty() || req.id.toString() == searchText.trim()
                // Filter on updatedAt (the signature / decision timestamp), not createdAt.
                // updatedAt is set by the backend when the request is accepted or rejected,
                // so it represents the actual moment the document was signed or declined.
                val signedTime = parseReqTime(req.updatedAt)
                val matchesFrom = fromMs?.let { signedTime != null && signedTime >= it } ?: true
                val matchesTo   = toMs?.let   { signedTime != null && signedTime <= it } ?: true
                matchesFilter && matchesSearch && matchesFrom && matchesTo
            }
            listContainer.removeAllViews()
            if (filtered.isEmpty()) {
                listContainer.addView(emptyView(ctx,
                    if (searchText.isEmpty() && fromMs == null && toMs == null) "No history yet" else "No results",
                    if (searchText.isEmpty() && fromMs == null && toMs == null) "Accepted and declined requests appear here"
                    else "Try adjusting your search or date range"
                ))
            } else {
                filtered.forEach { req ->
                    val card = historyCard(req)
                    card.alpha = 0f
                    listContainer.addView(card)
                    card.animate().alpha(1f).setDuration(250).start()
                }
            }
        }

        // Status pills
        listOf("All", "Approved", "Declined").forEachIndexed { index, label ->
            val filterKey = when (index) { 1 -> "accepted"; 2 -> "rejected"; else -> "all" }
            pillContainer.addView(filterPill(ctx, label, filterState == filterKey) {
                filterState = filterKey
                for (i in 0 until pillContainer.childCount) {
                    val pill = pillContainer.getChildAt(i) as? TextView ?: continue
                    val isSelected = i == index
                    pill.setTextColor(if (isSelected) android.graphics.Color.WHITE else android.graphics.Color.parseColor("#5F6368"))
                    (pill.background as? android.graphics.drawable.GradientDrawable)
                        ?.setColor(if (isSelected) android.graphics.Color.parseColor("#1A73E8") else android.graphics.Color.parseColor("#E8EAED"))
                }
                renderFiltered()
            })
        }

        // ── Date + Time range picker ──────────────────────────────────────────
        val sdfDisplay = java.text.SimpleDateFormat("dd/MM/yyyy  HH:mm", java.util.Locale.getDefault())

        fun showDateTimePicker(initial: Long?, endOfDay: Boolean, onPicked: (Long) -> Unit) {
            val cal = java.util.Calendar.getInstance().also { c -> initial?.let { c.timeInMillis = it } }
            android.app.DatePickerDialog(ctx, { _, y, m, d ->
                cal.set(y, m, d)
                android.app.TimePickerDialog(ctx, android.R.style.Theme_Material_Light_Dialog_Alert, { _, h, min ->
                    cal.set(java.util.Calendar.HOUR_OF_DAY, h)
                    cal.set(java.util.Calendar.MINUTE, min)
                    cal.set(java.util.Calendar.SECOND, if (endOfDay) 59 else 0)
                    onPicked(cal.timeInMillis)
                },
                    if (initial != null) cal.get(java.util.Calendar.HOUR_OF_DAY) else if (endOfDay) 23 else 0,
                    if (initial != null) cal.get(java.util.Calendar.MINUTE)      else if (endOfDay) 59 else 0,
                    true).show()
            }, cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH), cal.get(java.util.Calendar.DAY_OF_MONTH)).show()
        }

        val rangeCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(android.graphics.Color.WHITE)
            setPadding(dp(ctx, 16), dp(ctx, 10), dp(ctx, 16), dp(ctx, 10))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        rangeCard.addView(TextView(ctx).apply {
            // Label reflects that filtering is on the signature / decision time, not submission time
            text = "Filter by Signature Date & Time"
            textSize = 11f
            setTextColor(android.graphics.Color.parseColor("#9AA0A6"))
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(ctx, 6) }
        })

        val fromToRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }

        val fromBtn = TextView(ctx).apply {
            text = "From: Any"; textSize = 13f
            setTextColor(android.graphics.Color.parseColor("#1F1F1F"))
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.parseColor("#F0F4FF")); cornerRadius = 10f * density
                setStroke(1, android.graphics.Color.parseColor("#C5D0FF"))
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginEnd = dp(ctx, 6) }
        }

        fromToRow.addView(fromBtn)
        fromToRow.addView(TextView(ctx).apply {
            text = "→"; textSize = 16f; gravity = android.view.Gravity.CENTER
            setTextColor(android.graphics.Color.parseColor("#9AA0A6"))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { marginEnd = dp(ctx, 6) }
        })

        val toBtn = TextView(ctx).apply {
            text = "To: Any"; textSize = 13f
            setTextColor(android.graphics.Color.parseColor("#1F1F1F"))
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.parseColor("#F0F4FF")); cornerRadius = 10f * density
                setStroke(1, android.graphics.Color.parseColor("#C5D0FF"))
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginEnd = dp(ctx, 6) }
        }
        fromToRow.addView(toBtn)

        val clearBtn = TextView(ctx).apply {
            text = "✕"; textSize = 14f; gravity = android.view.Gravity.CENTER
            setTextColor(android.graphics.Color.parseColor("#B3261E"))
            setPadding(dp(ctx, 10), dp(ctx, 10), dp(ctx, 10), dp(ctx, 10))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.parseColor("#FDECEA")); cornerRadius = 10f * density
            }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            visibility = View.GONE
        }
        fromToRow.addView(clearBtn)
        rangeCard.addView(fromToRow)

        fromBtn.setOnClickListener {
            showDateTimePicker(fromMs, endOfDay = false) { picked ->
                fromMs = picked
                fromBtn.text = "From: ${sdfDisplay.format(java.util.Date(picked))}"
                clearBtn.visibility = View.VISIBLE
                renderFiltered()
            }
        }
        toBtn.setOnClickListener {
            showDateTimePicker(toMs, endOfDay = true) { picked ->
                toMs = picked
                toBtn.text = "To: ${sdfDisplay.format(java.util.Date(picked))}"
                clearBtn.visibility = View.VISIBLE
                renderFiltered()
            }
        }
        clearBtn.setOnClickListener {
            fromMs = null; toMs = null
            fromBtn.text = "From: Any"; toBtn.text = "To: Any"
            clearBtn.visibility = View.GONE
            renderFiltered()
        }

        // Preset shortcuts
        val presetRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(ctx, 8) }
        }
        listOf("Today" to 0, "Last 7 days" to 7, "Last 30 days" to 30).forEach { (label, days) ->
            presetRow.addView(TextView(ctx).apply {
                text = label; textSize = 11f
                setTextColor(android.graphics.Color.parseColor("#1A73E8"))
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                setPadding(dp(ctx, 10), dp(ctx, 5), dp(ctx, 10), dp(ctx, 5))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { marginEnd = dp(ctx, 8) }
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(android.graphics.Color.parseColor("#E8F0FE")); cornerRadius = 20f * density
                }
                setOnClickListener {
                    val endCal = java.util.Calendar.getInstance().apply {
                        set(java.util.Calendar.HOUR_OF_DAY, 23); set(java.util.Calendar.MINUTE, 59); set(java.util.Calendar.SECOND, 59)
                    }
                    val startCal = java.util.Calendar.getInstance().apply {
                        if (days > 0) add(java.util.Calendar.DAY_OF_YEAR, -days)
                        set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0)
                    }
                    fromMs = startCal.timeInMillis; toMs = endCal.timeInMillis
                    fromBtn.text = "From: ${sdfDisplay.format(java.util.Date(fromMs!!))}"
                    toBtn.text   = "To: ${sdfDisplay.format(java.util.Date(toMs!!))}"
                    clearBtn.visibility = View.VISIBLE
                    renderFiltered()
                }
            })
        }
        rangeCard.addView(presetRow)
        root.addView(rangeCard, root.indexOfChild(scrollView))

        // Search listener
        searchBar.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) { searchText = s.toString(); renderFiltered() }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })

        viewLifecycleOwner.lifecycleScope.launch {
            requestsViewModel.requests.collect { renderFiltered() }
        }

        return root
    }

    private fun historyCard(request: SigningRequest): View {
        val ctx = requireContext()
        val density = ctx.resources.displayMetrics.density

        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 20), dp(ctx, 20), dp(ctx, 20), dp(ctx, 20))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(ctx, 12) }
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.WHITE)
                cornerRadius = 16f * density
            }
        }

        val headerRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(ctx, 12) }
        }
        headerRow.addView(TextView(ctx).apply {
            text = "REQ-${request.id}"; textSize = 12f
            setTextColor(android.graphics.Color.parseColor("#1A73E8"))
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        headerRow.addView(statusBadge(ctx, request.status))
        card.addView(headerRow)

        var showFull = false
        val preview = if (request.content.length > 80) request.content.take(80) + "..." else request.content
        val contentText = TextView(ctx).apply {
            text = preview; textSize = 14f
            setTextColor(android.graphics.Color.parseColor("#1F1F1F"))
            setLineSpacing(0f, 1.4f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(ctx, 6) }
        }
        val toggleBtn = TextView(ctx).apply {
            text = if (request.content.length > 80) "Show more" else ""; textSize = 12f
            setTextColor(android.graphics.Color.parseColor("#1A73E8"))
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            visibility = if (request.content.length > 80) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(ctx, 8) }
        }
        toggleBtn.setOnClickListener {
            showFull = !showFull
            contentText.setText(if (showFull) request.content else preview)
            toggleBtn.setText(if (showFull) "Show less" else "Show more")
        }
        card.addView(contentText); card.addView(toggleBtn)

        card.addView(View(ctx).apply {
            setBackgroundColor(android.graphics.Color.parseColor("#F0F0F0"))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                .apply { bottomMargin = dp(ctx, 12) }
        })
        card.addView(dateRow(ctx, "Submitted", request.formattedDate))
        card.addView(dateRow(ctx, "Decision", request.formattedUpdatedDate))
        return card
    }

    private fun filterPill(
        ctx: android.content.Context, label: String, isSelected: Boolean, onClick: () -> Unit
    ): TextView {
        val density = ctx.resources.displayMetrics.density
        return TextView(ctx).apply {
            text = label; textSize = 13f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setTextColor(if (isSelected) android.graphics.Color.WHITE else android.graphics.Color.parseColor("#5F6368"))
            setPadding(dp(ctx, 16), dp(ctx, 8), dp(ctx, 16), dp(ctx, 8))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { marginEnd = dp(ctx, 8) }
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(if (isSelected) android.graphics.Color.parseColor("#1A73E8") else android.graphics.Color.parseColor("#E8EAED"))
                cornerRadius = 20f * density
            }
            setOnClickListener { onClick() }
        }
    }

    private fun dateRow(ctx: android.content.Context, label: String, value: String): LinearLayout {
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(ctx, 4) }
            addView(TextView(ctx).apply {
                text = label; textSize = 12f
                setTextColor(android.graphics.Color.parseColor("#5F6368"))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(TextView(ctx).apply {
                text = value; textSize = 12f
                setTextColor(android.graphics.Color.parseColor("#1F1F1F"))
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            })
        }
    }
}

// MARK: - Shared helpers

fun Fragment.buildToolbar(ctx: android.content.Context, title: String): LinearLayout {
    return LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(android.graphics.Color.WHITE)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        addView(TextView(ctx).apply {
            text = title; textSize = 22f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setTextColor(android.graphics.Color.parseColor("#1F1F1F"))
            setPadding(dp(ctx, 20), dp(ctx, 20), dp(ctx, 20), dp(ctx, 16))
        })
        addView(View(ctx).apply {
            setBackgroundColor(android.graphics.Color.parseColor("#E0E0E0"))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
        })
    }
}

fun Fragment.statusBadge(ctx: android.content.Context, status: String): TextView {
    val density = ctx.resources.displayMetrics.density
    val (bgColor, textColor) = when (status) {
        "accepted" -> Pair("#E6F4EA", "#1E8E3E")
        "rejected" -> Pair("#FDECEA", "#B3261E")
        else       -> Pair("#FEF3E2", "#E37400")
    }
    val label = when (status) { "accepted" -> "Approved"; "rejected" -> "Declined"; else -> "Pending" }
    return TextView(ctx).apply {
        text = label; textSize = 11f
        setTextColor(android.graphics.Color.parseColor(textColor))
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        setPadding(dp(ctx, 10), dp(ctx, 4), dp(ctx, 10), dp(ctx, 4))
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(android.graphics.Color.parseColor(bgColor)); cornerRadius = 20f * density
        }
    }
}

fun Fragment.emptyView(ctx: android.content.Context, message: String, subtitle: String): LinearLayout {
    return LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL; gravity = android.view.Gravity.CENTER
        setPadding(dp(ctx, 32), dp(ctx, 80), dp(ctx, 32), dp(ctx, 32))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        addView(ImageView(ctx).apply {
            setImageResource(android.R.drawable.ic_menu_agenda)
            setColorFilter(android.graphics.Color.parseColor("#DADCE0"))
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 64), dp(ctx, 64)).apply {
                gravity = android.view.Gravity.CENTER_HORIZONTAL; bottomMargin = dp(ctx, 16)
            }
        })
        addView(TextView(ctx).apply {
            text = message; textSize = 17f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setTextColor(android.graphics.Color.parseColor("#1F1F1F")); gravity = android.view.Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(ctx, 8) }
        })
        addView(TextView(ctx).apply {
            text = subtitle; textSize = 14f
            setTextColor(android.graphics.Color.parseColor("#5F6368"))
            gravity = android.view.Gravity.CENTER; setLineSpacing(0f, 1.4f)
        })
    }
}

fun Fragment.loadingView(ctx: android.content.Context, label: String): LinearLayout {
    return LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL; gravity = android.view.Gravity.CENTER
        setPadding(dp(ctx, 32), dp(ctx, 80), dp(ctx, 32), dp(ctx, 32))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        addView(ProgressBar(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { gravity = android.view.Gravity.CENTER_HORIZONTAL; bottomMargin = dp(ctx, 16) }
            indeterminateTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#1A73E8"))
        })
        addView(TextView(ctx).apply {
            text = label; textSize = 14f
            setTextColor(android.graphics.Color.parseColor("#5F6368")); gravity = android.view.Gravity.CENTER
        })
    }
}

fun dp(ctx: android.content.Context, value: Int): Int =
    (value * ctx.resources.displayMetrics.density).toInt()