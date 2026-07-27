package com.android.securesigningportal

import android.os.Bundle
import android.view.*
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.*
import androidx.fragment.app.Fragment

class SplashFragment : Fragment() {

    companion object {
        private const val ARG_SERVER_UNAVAILABLE = "server_unavailable"

        fun newInstance(serverUnavailable: Boolean, onRetry: (() -> Unit)? = null): SplashFragment {
            return SplashFragment().apply {
                arguments = Bundle().apply {
                    putBoolean(ARG_SERVER_UNAVAILABLE, serverUnavailable)
                }
                this.onRetry = onRetry
            }
        }
    }

    private var onRetry: (() -> Unit)? = null
    private var isRetrying = false

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        val serverUnavailable = arguments?.getBoolean(ARG_SERVER_UNAVAILABLE) ?: false
        return buildView(serverUnavailable)
    }

    private fun buildView(serverUnavailable: Boolean): View {
        val ctx = requireContext()
        val density = ctx.resources.displayMetrics.density

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            setBackgroundColor(android.graphics.Color.parseColor("#0D1B2A"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setPadding(
                (24 * density).toInt(), (60 * density).toInt(),
                (24 * density).toInt(), (60 * density).toInt()
            )
        }

        val iconContainer = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_security)
            setColorFilter(android.graphics.Color.parseColor("#1A73E8"))
            val size = (72 * density).toInt()
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                bottomMargin = (20 * density).toInt()
            }
        }

        val title = TextView(ctx).apply {
            text = "Secure Signing"
            textSize = 20f
            setTextColor(android.graphics.Color.WHITE)
            gravity = android.view.Gravity.CENTER
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (32 * density).toInt() }
        }

        root.addView(iconContainer)
        root.addView(title)

        iconContainer.alpha = 0f
        iconContainer.scaleX = 0.8f
        iconContainer.scaleY = 0.8f
        iconContainer.animate()
            .alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(500)
            .setInterpolator(AccelerateDecelerateInterpolator())
            .start()

        if (serverUnavailable) {
            buildServerUnavailableContent(ctx, root)
        } else {
            buildLoadingContent(ctx, root)
        }

        return root
    }

    private fun buildLoadingContent(ctx: android.content.Context, root: LinearLayout) {
        val density = ctx.resources.displayMetrics.density

        val progressBar = ProgressBar(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                bottomMargin = (12 * density).toInt()
            }
            indeterminateTintList =
                android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#1A73E8"))
        }

        val connectingText = TextView(ctx).apply {
            text = "Connecting..."
            textSize = 13f
            setTextColor(android.graphics.Color.parseColor("#80FFFFFF"))
            gravity = android.view.Gravity.CENTER
            letterSpacing = 0.05f
        }

        root.addView(progressBar)
        root.addView(connectingText)
    }

    private fun buildServerUnavailableContent(ctx: android.content.Context, root: LinearLayout) {
        val density = ctx.resources.displayMetrics.density

        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            setPadding(
                (24 * density).toInt(), (28 * density).toInt(),
                (24 * density).toInt(), (28 * density).toInt()
            )
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (24 * density).toInt() }
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.parseColor("#1AFFFFFF"))
                cornerRadius = 16f * density
            }
        }

        val errorIcon = ImageView(ctx).apply {
            setImageResource(android.R.drawable.ic_dialog_alert)
            val size = (36 * density).toInt()
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                bottomMargin = (12 * density).toInt()
            }
            setColorFilter(android.graphics.Color.parseColor("#EF5350"))
        }

        val errorTitle = TextView(ctx).apply {
            text = "Server Unavailable"
            textSize = 16f
            setTextColor(android.graphics.Color.WHITE)
            gravity = android.view.Gravity.CENTER
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (6 * density).toInt() }
        }

        val errorSubtitle = TextView(ctx).apply {
            text = "Unable to reach the server.\nPlease check your connection and try again."
            textSize = 13f
            setTextColor(android.graphics.Color.parseColor("#99FFFFFF"))
            gravity = android.view.Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        card.addView(errorIcon)
        card.addView(errorTitle)
        card.addView(errorSubtitle)
        root.addView(card)

        val retryButton = TextView(ctx).apply {
            text = "Retry"
            textSize = 15f
            setTextColor(android.graphics.Color.WHITE)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            gravity = android.view.Gravity.CENTER
            setPadding(
                (48 * density).toInt(), (14 * density).toInt(),
                (48 * density).toInt(), (14 * density).toInt()
            )
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { gravity = android.view.Gravity.CENTER_HORIZONTAL }
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.parseColor("#1A73E8"))
                cornerRadius = 12f * density
            }
            setOnClickListener {
                if (isRetrying) return@setOnClickListener
                isRetrying = true
                text = "Connecting..."
                isEnabled = false
                onRetry?.invoke()
                postDelayed({
                    if (isAdded) {
                        isRetrying = false
                        text = "Retry"
                        isEnabled = true
                    }
                }, 5500)
            }
        }
        root.addView(retryButton)
    }
}