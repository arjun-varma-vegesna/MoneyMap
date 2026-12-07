// Asking to read payment texts, as every mi. permission ask: mi. Budget's own plain question first, then Android's.
package com.jlees.mibudget.ui.sms

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import com.jlees.mibudget.ui.common.DialogAction
import com.jlees.mibudget.ui.common.DialogCard
import com.jlees.mibudget.ui.common.ModalFrame

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Returns what to call when the person asks for payment texts (turning the setting on, or From Messages): with the
 * permission already there, [onGranted] at once; otherwise "Read Payment Texts?", then Android's prompt. Refused for
 * good (Android answers without asking), it opens the app's settings, since the person just asked for this themselves.
 */
@Composable
fun rememberSmsAsk(onGranted: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val granted by rememberUpdatedState(onGranted)
    var rationaleBefore by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) granted()
        else {
            val activity = context.findActivity()
            val rationaleAfter = activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.READ_SMS)
            if (!rationaleBefore && !rationaleAfter) runCatching {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
    var asking by rememberSaveable { mutableStateOf(false) }
    if (asking) ModalFrame({ asking = false }) {
        DialogCard("Read Payment Texts?", actions = {
            DialogAction("Not Now") { asking = false }
            DialogAction("Allow") {
                asking = false
                val activity = context.findActivity()
                rationaleBefore = activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.READ_SMS)
                launcher.launch(Manifest.permission.READ_SMS)
            }
        }) { Text("Allow mi. Budget to read your texts? It looks for bank and payment texts on this phone and offers them as purchases. Nothing leaves your phone.") }
    }
    return {
        val has = androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (has) granted() else asking = true
    }
}
