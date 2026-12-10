package com.jlees.mibudget

import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jlees.mibudget.data.AppSettings
import com.jlees.mibudget.ui.components.LocalBrandCatalog
import com.jlees.mibudget.ui.navigation.AppNav
import com.jlees.mibudget.ui.theme.MiTheme
import com.jlees.mibudget.reminders.RenewalReminders

class MainActivity : ComponentActivity() {
    private var sharedImage by mutableStateOf<String?>(null)
    /** A text shared in from Messages (a payment text to add as a purchase). */
    private var sharedText by mutableStateOf<String?>(null)
    private var openSubscriptionId by mutableStateOf<String?>(null)
    private var openLibrary by mutableStateOf(false)
    private var addPurchase by mutableStateOf(false)
    private var splashExitView: android.view.View? = null

    companion object {
        /** The widget's heading: open the Library. */
        const val EXTRA_OPEN_LIBRARY = "open_library"
        /** The app icon's "Add Purchase" shortcut. */
        const val ACTION_ADD_PURCHASE = "com.jlees.mibudget.ADD_PURCHASE"
        private const val KEY_SHARED_IMAGE = "state_shared_image"
        private const val KEY_SHARED_TEXT = "state_shared_text"
        private const val KEY_OPEN_SUB = "state_open_sub"
        private const val KEY_OPEN_LIB = "state_open_lib"
        private const val KEY_ADD_PURCHASE = "state_add_purchase"
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_SHARED_IMAGE, sharedImage)
        outState.putString(KEY_SHARED_TEXT, sharedText)
        outState.putString(KEY_OPEN_SUB, openSubscriptionId)
        outState.putBoolean(KEY_OPEN_LIB, openLibrary)
        outState.putBoolean(KEY_ADD_PURCHASE, addPurchase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as MiApp).container
        if (savedInstanceState == null) {
            handleIntent(intent)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                splashScreen.setOnExitAnimationListener { splashView ->
                    val reduced = runCatching {
                        android.provider.Settings.Global.getFloat(
                            contentResolver,
                            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                            1f,
                        ) <= 0f
                    }.getOrDefault(false)
                    if (reduced) {
                        splashView.remove()
                        return@setOnExitAnimationListener
                    }
                    // Let the native AVD logo animation (1330ms: pin settle -> coin pop -> ring draw -> rupee show)
                    // finish smoothly inside the single opening screen, then fade directly into Home.
                    val elapsed = splashView.iconAnimationStart?.let {
                        java.time.Duration.between(it, java.time.Instant.now()).toMillis()
                    } ?: 0L
                    val reported = splashView.iconAnimationDuration?.toMillis() ?: 0L
                    val total = maxOf(reported, 1350L).coerceAtMost(1600L)
                    val waitMs = (total + 90L - elapsed).coerceIn(0L, 1450L)
                    splashExitView = splashView
                    splashView.animate()
                        .alpha(0f)
                        .setStartDelay(waitMs)
                        .setDuration(220L)
                        .setInterpolator(android.view.animation.DecelerateInterpolator())
                        .withEndAction {
                            splashExitView = null
                            splashView.remove()
                        }
                        .start()
                }
            }
        } else {
            sharedImage = savedInstanceState.getString(KEY_SHARED_IMAGE)
            sharedText = savedInstanceState.getString(KEY_SHARED_TEXT)
            openSubscriptionId = savedInstanceState.getString(KEY_OPEN_SUB)
            openLibrary = savedInstanceState.getBoolean(KEY_OPEN_LIB, false)
            addPurchase = savedInstanceState.getBoolean(KEY_ADD_PURCHASE, false)
        }
        // The first frame waits (without blocking the main thread) until the settings are in, so a Dark-theme user never
        // sees a white flash and Hide From Screenshots covers the very first frame; until then the window shows its
        // near-black background, as the splash. settings.json is small and usually loaded by now.
        var ready = false
        val root = findViewById<android.view.View>(android.R.id.content)
        root.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (!ready) return false
                root.viewTreeObserver.removeOnPreDrawListener(this)
                return true
            }
        })
        if (savedInstanceState == null) container.updates.atLaunch()

        setContent {
            val loaded by container.settings.settings.collectAsStateWithLifecycle<AppSettings?>(initialValue = null)
            val settings = loaded ?: return@setContent
            val isDarkTheme = when (settings.themeMode) {
                com.jlees.mibudget.data.ThemeMode.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
                com.jlees.mibudget.data.ThemeMode.LIGHT -> false
                com.jlees.mibudget.data.ThemeMode.DARK -> true
            }
            var lastWindowBgDark by androidx.compose.runtime.remember { mutableStateOf<Boolean?>(null) }
            // Settings › Privacy & Security › Hide From Screenshots (also blanks the app's preview in Recents), applied
            // before this frame draws; also align the window backdrop with the resolved black/white theme before release.
            androidx.compose.runtime.SideEffect {
                if (settings.hideFromScreenshots) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                if (lastWindowBgDark != isDarkTheme) {
                    lastWindowBgDark = isDarkTheme
                    window.setBackgroundDrawable(
                        android.graphics.drawable.ColorDrawable(
                            if (isDarkTheme) android.graphics.Color.BLACK else android.graphics.Color.WHITE
                        )
                    )
                }
                ready = true
            }
            // Look & Feel › Status Bar: hidden, it shows for a moment when swiped down from the top.
            androidx.compose.runtime.LaunchedEffect(settings.showStatusBar) { com.jlees.mibudget.ui.common.applyStatusBar(window, settings.showStatusBar) }
            // Look & Feel › Rotate Screen: follow Android's own auto-rotate, or stay upright.
            androidx.compose.runtime.LaunchedEffect(settings.rotateScreen) {
                requestedOrientation = if (settings.rotateScreen) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_USER
                else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
            val view = androidx.compose.ui.platform.LocalView.current
            val hapticsOn = androidx.compose.runtime.rememberUpdatedState(settings.hapticFeedback)
            val haptics = androidx.compose.runtime.remember(view) { com.jlees.mibudget.ui.common.Haptics(view) { hapticsOn.value } }
            val reducedMotion = com.jlees.mibudget.ui.common.rememberSystemReducedMotion()
            CompositionLocalProvider(
                LocalBrandCatalog provides container.brands,
                com.jlees.mibudget.ui.common.LocalHaptics provides haptics,
                com.jlees.mibudget.ui.common.LocalSettings provides settings,
                com.jlees.mibudget.ui.common.LocalReducedMotion provides reducedMotion,
            ) {
                MiTheme(settings) {
                    AppNav(
                        sharedImage = sharedImage,
                        onSharedImageConsumed = { sharedImage = null },
                        sharedText = sharedText,
                        onSharedTextConsumed = { sharedText = null },
                        openSubscriptionId = openSubscriptionId,
                        onOpenSubscriptionConsumed = { openSubscriptionId = null },
                        openLibrary = openLibrary,
                        onOpenLibraryConsumed = { openLibrary = false },
                        addPurchase = addPurchase,
                        onAddPurchaseConsumed = { addPurchase = false },
                    )
                    com.jlees.mibudget.update.UpdateDialogs(container.updates)
                }
            }
        }
    }

    override fun onDestroy() {
        splashExitView?.animate()?.cancel()
        splashExitView = null
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        // Reopened from Recents: Android hands back the intent that first started us — don't replay
        // an old notification tap or share.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        // Anything malformed in an intent from another app is ignored rather than crashing start-up.
        runCatching {
            if (intent.action == ACTION_ADD_PURCHASE) { addPurchase = true; intent.action = null; return }
            if (intent.getBooleanExtra(EXTRA_OPEN_LIBRARY, false)) { openLibrary = true; intent.removeExtra(EXTRA_OPEN_LIBRARY); return }
            intent.getStringExtra(RenewalReminders.EXTRA_SUBSCRIPTION_ID)?.let {
                openSubscriptionId = it
                intent.removeExtra(RenewalReminders.EXTRA_SUBSCRIPTION_ID)
                return
            }
            // a text from Messages: read as a payment text (bounded: a payment text is short)
            if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
                sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.take(2_000)?.takeIf { it.isNotBlank() }
                intent.action = null
                return
            }
            if (intent.action != Intent.ACTION_SEND || intent.type?.startsWith("image/") != true) return
            val uri: Uri? = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri // some apps only fill clipData
            sharedImage = uri?.takeIf(::acceptableShare)?.toString()
            // Consumed: a later configuration change or onNewIntent won't bring it back.
            intent.action = null
        }
    }

    /**
     * Only content:// pictures from other apps. file:// would read our own private files with our
     * permissions, and our own FileProvider (including multi-user "0@authority" prefixes) could be used the same way.
     */
    private fun acceptableShare(uri: Uri): Boolean {
        val auth = uri.authority?.substringAfter('@') ?: return false
        return uri.scheme.equals("content", ignoreCase = true) && !auth.equals("$packageName.fileprovider", ignoreCase = true)
    }
}
