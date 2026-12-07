// The update offer and What's New, held app-wide (AppContainer) and shown by UpdateDialogs over the app.
package com.jlees.mibudget.update


import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.jlees.mibudget.AppContainer
import com.jlees.mibudget.BuildConfig
import com.jlees.mibudget.ui.common.DialogAction
import com.jlees.mibudget.ui.common.DialogCard
import com.jlees.mibudget.ui.common.ModalFrame
import com.jlees.mibudget.ui.common.Notices
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

class AppUpdates(private val c: AppContainer) {
    var offer by mutableStateOf<Release?>(null)
        private set
    var notes by mutableStateOf<ReleaseNotes?>(null)
        private set
    /** A plain message (title, text): "Up to Date", "Couldn't Check for Updates". */
    var message by mutableStateOf<Pair<String, String>?>(null)

    private val current get() = BuildConfig.VERSION_NAME.removeSuffix("-dev")
    @Volatile private var downloading = false

    /** At launch: What's New after an update, then a quiet update check (if it's on). Never in dev builds. */
    fun atLaunch() = c.appScope.launch {
        if (BuildConfig.DEBUG) return@launch
        val s = c.settings.current()
        when (Updates.whatsNewStep(s.lastWhatsNew, current, s.walkthroughDone)) {
            WhatsNewStep.NONE -> {}
            WhatsNewStep.RECORD -> record()
            WhatsNewStep.SHOW -> {
                // offline: try again next launch; no release for this version: nothing to show, ever
                val r = try { Result.success(Updates.notes(current)) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { Result.failure(e) }
                if (r.isSuccess) {
                    val found = r.getOrNull()?.takeIf { it.blocks.isNotEmpty() }
                    if (found != null) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { notes = found }
                    else record()
                }
            }
        }
        // at most every 12 hours once a check found nothing new; a found update is offered at every launch
        val now = System.currentTimeMillis()
        if (Updates.dueForCheck(now, s.lastUpdateCheck)) {
            val r = Updates.check(current)
            val found = r.getOrNull()
            if (found != null) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { offer = found }
            else if (r.isSuccess) c.settings.update { it.copy(lastUpdateCheck = now) }
        }
    }

    /** Settings › About › Check for Updates: says so when there's nothing new. */
    fun checkNow() = c.appScope.launch {
        if (BuildConfig.DEBUG) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                message = "Development Build" to "mi. Budget dev is a separate app for development and doesn't update from GitHub releases."
            }
            return@launch
        }
        val res = Updates.check(current)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
            res.onSuccess { r -> if (r != null) offer = r else message = "Up to Date" to "mi. Budget $current is the latest version." }
                .onFailure { message = "Couldn't Check for Updates" to "GitHub couldn't be reached. Check your connection and try again." }
        }
    }

    fun install() {
        if (downloading) {
            Notices.show("Update is already downloading…")
            return
        }
        val r = offer ?: return
        offer = null
        downloading = true
        Notices.show("Downloading update…")
        c.appScope.launch {
            try {
                val file = Updates.downloadApk(c.context, r)
                try {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { Updates.launchInstaller(c.context, file) }
                } catch (_: Exception) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        message = "Couldn't Open Installer" to "The update finished downloading, but Android couldn't open the installer. Try again from Settings › About."
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    message = "Update Failed" to "Couldn't download the update. Try again later."
                }
            } finally {
                downloading = false
            }
        }
    }

    fun dismissOffer() { offer = null }

    fun dismissNotes() { notes = null; c.appScope.launch { record() } }

    private suspend fun record() = c.settings.update { it.copy(lastWhatsNew = current) }
}

/** The update offer, What's New ("Got It") and update messages, over the whole app, as mi. dialogs. */
@Composable
fun UpdateDialogs(u: AppUpdates) {
    val cs = MaterialTheme.colorScheme
    u.offer?.let { r ->
        ModalFrame(u::dismissOffer) {
            DialogCard("Update Available", actions = {
                DialogAction("Not Now", onClick = u::dismissOffer)
                DialogAction("Install", onClick = u::install)
            }) { Text("mi. Budget ${r.version} is available. Your purchases, budgets and settings stay as they are.") }
        }
    }
    u.message?.let { (title, text) ->
        ModalFrame({ u.message = null }) {
            DialogCard(title, actions = { DialogAction("Done") { u.message = null } }) { Text(text) }
        }
    }
    u.notes?.let { n ->
        ModalFrame(u::dismissNotes) {
            DialogCard("What's New in ${n.version}", actions = { DialogAction("Got It", onClick = u::dismissNotes) }) {
                n.tagline?.let { Text(it.replaceFirstChar(Char::uppercase), Modifier.padding(bottom = 12.dp), color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp) }
                n.blocks.forEach { b ->
                    when (b) {
                        is NoteBlock.Heading -> Text(b.text, Modifier.padding(top = 14.dp, bottom = 4.dp), color = cs.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        is NoteBlock.Paragraph -> NoteText(b.text, Modifier.padding(bottom = 6.dp))
                        is NoteBlock.Bullet -> Row(Modifier.padding(vertical = 3.dp)) {
                            Text("•", Modifier.width(16.dp), color = cs.primary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            NoteText(b.text, Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

/** A line of the notes, its **bold** parts in bold. */
@Composable
private fun NoteText(text: String, modifier: Modifier = Modifier) {
    Text(
        buildAnnotatedString {
            text.split("**").forEachIndexed { i, part -> if (i % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)) { append(part) } else append(part) }
        },
        modifier, fontSize = 14.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
