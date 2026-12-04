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

    companion object {
        /** The widget's heading: open the Library. */
        const val EXTRA_OPEN_LIBRARY = "open_library"
        /** The app icon's "Add Purchase" shortcut. */
        const val ACTION_ADD_PURCHASE = "com.jlees.mibudget.ADD_PURCHASE"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as MiApp).container
        if (savedInstanceState == null) handleIntent(intent)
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
            // Settings › Privacy & Security › Hide From Screenshots (also blanks the app's preview in Recents), applied
            // before this frame draws; then drawing may start
            androidx.compose.runtime.SideEffect {
                if (settings.hideFromScreenshots) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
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
            CompositionLocalProvider(
                LocalBrandCatalog provides container.brands,
                com.jlees.mibudget.ui.common.LocalHaptics provides haptics,
                com.jlees.mibudget.ui.common.LocalSettings provides settings,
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
     * permissions, and our own FileProvider could be used the same way.
     */
    private fun acceptableShare(uri: Uri): Boolean =
        uri.scheme.equals("content", ignoreCase = true) && uri.authority != "$packageName.fileprovider"
}
