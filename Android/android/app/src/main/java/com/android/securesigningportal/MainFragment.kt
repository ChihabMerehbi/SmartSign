package com.android.securesigningportal

import android.os.Bundle
import android.view.*
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.google.android.material.bottomnavigation.BottomNavigationView

class MainFragment : Fragment() {

    private val authViewModel: AuthViewModel by activityViewModels()
    private val requestsViewModel: RequestsViewModel by viewModels()

    private lateinit var fragmentContainer: FrameLayout
    private var currentTabId: Int = R.id.tab_pending

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        val root = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        fragmentContainer = FrameLayout(requireContext()).apply {
            id = View.generateViewId()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }

        val bottomNav = BottomNavigationView(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            inflateMenu(R.menu.bottom_nav_menu)
            itemActiveIndicatorColor = android.content.res.ColorStateList
                .valueOf(android.graphics.Color.TRANSPARENT)
            setBackgroundColor(android.graphics.Color.WHITE)
            elevation = 8f * requireContext().resources.displayMetrics.density
            val tintList = android.content.res.ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf(-android.R.attr.state_checked)),
                intArrayOf(
                    android.graphics.Color.parseColor("#1A73E8"),
                    android.graphics.Color.parseColor("#9AA0A6")
                )
            )
            itemIconTintList = tintList
            itemTextColor = tintList
        }

        root.addView(fragmentContainer)
        root.addView(bottomNav)

        // Initial tab — canSign from current state (safe: state is already loaded by here)
        showPendingTab()

        bottomNav.setOnItemSelectedListener { item ->
            currentTabId = item.itemId
            when (item.itemId) {
                R.id.tab_pending -> showPendingTab()
                R.id.tab_history -> showTab(HistoryFragment.newInstance(requestsViewModel))
                R.id.tab_profile -> showTab(ProfileFragment.newInstance(
                    onLostPhone = { showLostPhoneDialog() },
                    onLogout    = { showLogoutDialog() }
                ))
            }
            true
        }

        return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        requestsViewModel.startLive()
        // Ensure certificate is valid on every app launch — mirrors iOS RootView .task
        authViewModel.ensureCertificateOnLaunch()

        viewLifecycleOwner.lifecycleScope.launch {
            var prevCanSign = authViewModel.state.value.canSign
            var blacklistShown = false
            authViewModel.state.collect { state ->
                if (state.canSign != prevCanSign && currentTabId == R.id.tab_pending) {
                    prevCanSign = state.canSign
                    showPendingTab()
                }
                if (state.isBlacklisted && !blacklistShown) {
                    blacklistShown = true
                    android.app.AlertDialog.Builder(requireContext())
                        .setTitle("Account Blacklisted")
                        .setMessage("This account is blacklisted. Recover the account to access features.")
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        requestsViewModel.stopLive()
    }

    private fun showPendingTab() {
        showTab(PendingFragment.newInstance(requestsViewModel, authViewModel.state.value.canSign))
    }

    private fun showTab(fragment: Fragment) {
        childFragmentManager.beginTransaction()
            .replace(fragmentContainer.id, fragment)
            .commit()
    }

    private fun showLostPhoneDialog() {
        AlertDialog.Builder(requireContext())
            .setTitle("Report Compromised Device")
            .setMessage("This will blacklist your account because your device is compromised. Use your backup keys to recover access.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Report Compromised") { _, _ ->
                authViewModel.reportCompromised { success ->
                    if (success) authViewModel.signOut()
                }
            }
            .show()
    }

    private fun showLogoutDialog() {
        AlertDialog.Builder(requireContext())
            .setTitle("Logout")
            .setMessage("Are you sure you want to logout?")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Logout") { _, _ -> authViewModel.signOut() }
            .show()
    }
}