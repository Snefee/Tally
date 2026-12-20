package com.snefee.tally

import android.Manifest
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.snefee.tally.data.EngineState
import com.snefee.tally.data.SettingsStore
import com.snefee.tally.data.UsageStore
import com.snefee.tally.ui.AppPickerScreen
import com.snefee.tally.ui.VpnDisclosureDialog
import com.snefee.tally.ui.MainScreen
import com.snefee.tally.ui.SettingsScreen
import com.snefee.tally.ui.TallyTheme
import com.snefee.tally.ui.UsageScreen
import com.snefee.tally.vpn.TallyVpnService
import android.graphics.Color
import androidx.activity.SystemBarStyle
import androidx.compose.runtime.DisposableEffect
import com.snefee.tally.ui.SettingsCategory
import com.snefee.tally.ui.SettingsCategoryScreen
import com.snefee.tally.ui.rememberDarkTheme

class MainActivity : ComponentActivity() {

    // Whatever the answer is, go on: without the permission the VPN still runs, only the
    // notifications (counter and alerts) stay hidden.
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            requestVpnConsentAndStart()
        }

    // Shown before the very first VPN start, until the user agrees.
    private var showDisclosure by mutableStateOf(false)

    private val vpnConsent =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) TallyVpnService.start(this)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            // The system bar icons must follow the chosen theme, not only the phone's.
            val dark = rememberDarkTheme()
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { _ -> dark },
                    navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { _ -> dark },
                )
                onDispose { }
            }

            TallyTheme {
                var screen by rememberSaveable { mutableStateOf(SCREEN_MAIN) }
                var categoryOrdinal by rememberSaveable { mutableStateOf(0) }

                if (showDisclosure) {
                    VpnDisclosureDialog(
                        onAccept = {
                            showDisclosure = false
                            getSharedPreferences(PREFS_APP, MODE_PRIVATE)
                                .edit().putBoolean(KEY_DISCLOSURE_ACCEPTED, true).apply()
                            startWithPermissions()
                        },
                        onDecline = { showDisclosure = false },
                    )
                }

                // Back goes one level up instead of leaving the app.
                BackHandler(enabled = screen != SCREEN_MAIN) {
                    screen = when (screen) {
                        SCREEN_APPS -> SCREEN_CATEGORY
                        SCREEN_CATEGORY -> SCREEN_SETTINGS
                        else -> SCREEN_MAIN
                    }
                }

                // Going deeper slides the new screen in from the right, going back slides it
                // in from the left.
                AnimatedContent(
                    targetState = screen,
                    transitionSpec = {
                        val direction = if (screenDepth(targetState) > screenDepth(initialState)) 1 else -1
                        (slideInHorizontally(tween(SLIDE_MS)) { width -> width * direction } +
                                fadeIn(tween(SLIDE_MS))) togetherWith
                                (slideOutHorizontally(tween(SLIDE_MS)) { width -> -width * direction / 3 } +
                                        fadeOut(tween(SLIDE_MS)))
                    },
                    label = "screen",
                ) { target ->
                    when (target) {
                        SCREEN_SETTINGS -> SettingsScreen(
                            onBack = { screen = SCREEN_MAIN },
                            onOpenCategory = { category ->
                                categoryOrdinal = category.ordinal
                                screen = SCREEN_CATEGORY
                            },
                        )
                        SCREEN_CATEGORY -> SettingsCategoryScreen(
                            category = SettingsCategory.values()[categoryOrdinal],
                            onBack = { screen = SCREEN_SETTINGS },
                            onPickApps = { screen = SCREEN_APPS },
                        )
                        SCREEN_APPS -> AppPickerScreen(onBack = { screen = SCREEN_CATEGORY })
                        SCREEN_USAGE -> UsageScreen(onBack = { screen = SCREEN_MAIN })
                        else -> MainScreen(
                            onStart = ::onStartClicked,
                            onStop = { TallyVpnService.stop(this@MainActivity) },
                            onReset = ::onResetClicked,
                            onOpenSettings = { screen = SCREEN_SETTINGS },
                            onOpenUsage = { screen = SCREEN_USAGE },
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // While the VPN is off nothing ticks, so catch up on a daily reset that passed meanwhile.
        UsageStore.get(this).checkReset(SettingsStore.get(this).settings.value)
    }

    private fun onStartClicked() {
        val accepted = getSharedPreferences(PREFS_APP, MODE_PRIVATE).getBoolean(KEY_DISCLOSURE_ACCEPTED, false)
        if (accepted) startWithPermissions() else showDisclosure = true
    }

    private fun startWithPermissions() {
        val needsNotificationPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

        if (needsNotificationPermission) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            requestVpnConsentAndStart()
        }
    }

    private fun requestVpnConsentAndStart() {
        // Returns an intent for the system consent dialog, or null when already granted.
        val consentIntent = VpnService.prepare(this)
        if (consentIntent != null) {
            vpnConsent.launch(consentIntent)
        } else {
            TallyVpnService.start(this)
        }
    }

    private fun onResetClicked() {
        if (EngineState.status.value.running) {
            // The service resets its comparison window together with the counter.
            TallyVpnService.resetCounter(this)
        } else {
            UsageStore.get(this).reset()
        }
    }

    // How deep a screen is: main < settings and usage < app picker.
    private fun screenDepth(screen: Int): Int = when (screen) {
        SCREEN_MAIN -> 0
        SCREEN_CATEGORY -> 2
        SCREEN_APPS -> 3
        else -> 1
    }

    private companion object {
        const val SLIDE_MS = 200
        const val PREFS_APP = "app_state"
        const val KEY_DISCLOSURE_ACCEPTED = "vpn_disclosure_accepted"
        const val SCREEN_MAIN = 0
        const val SCREEN_SETTINGS = 1
        const val SCREEN_APPS = 2
        const val SCREEN_USAGE = 3
        const val SCREEN_CATEGORY = 4
    }
}
