package com.jlees.mibudget.reminders

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.jlees.mibudget.MiApp
import com.jlees.mibudget.MainActivity
import com.jlees.mibudget.R
import com.jlees.mibudget.domain.BudgetAlert
import com.jlees.mibudget.domain.BudgetForecast
import com.jlees.mibudget.domain.Budgets
import com.jlees.mibudget.domain.CategoryTree
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.domain.Reminder
import com.jlees.mibudget.data.db.cycle
import com.jlees.mibudget.domain.ReminderKind
import com.jlees.mibudget.domain.Reminders
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Renewal reminders run fully on-device: a JobScheduler job wakes once a day (around 9 AM),
 * auto-logs any subscription payments that came due, and posts notifications for upcoming
 * renewals and free trials that are about to end. No server, no push.
 */
object RenewalReminders {
    const val CHANNEL_ID = "renewals"
    const val EXTRA_SUBSCRIPTION_ID = "open_subscription_id"
    /** Two alternating daily job IDs so tomorrow's job can be booked BEFORE jobFinished() without cancelling this run. */
    private const val JOB_DAILY_A = 2001
    private const val JOB_DAILY_B = 2003
    /** A check right now (after editing a subscription, or from Settings). */
    private const val JOB_NOW = 2002
    private val REMIND_AT: LocalTime = LocalTime.of(9, 0)
    private val checkGate = Mutex()

    private fun jobs(context: Context) = context.getSystemService(android.app.job.JobScheduler::class.java)
    private fun job(context: Context, id: Int) =
        android.app.job.JobInfo.Builder(id, android.content.ComponentName(context, RenewalReminderJob::class.java))

    /**
     * Call on every app start: makes sure the next 9 AM check is booked (an existing booking is kept).
     * Each run books the next one for 9 AM the following day, so the time never drifts — a 24-hour
     * repeating job slowly slid later (Doze, reboots) and never came back. Jobs left by the WorkManager
     * this used before (its own service, gone now) are cancelled.
     */
    fun schedule(context: Context) {
        val js = jobs(context) ?: return
        runCatching {
            js.allPendingJobs.filter { it.service.packageName == context.packageName && it.service.className.startsWith("androidx.work") }
                .forEach { js.cancel(it.id) }
        }
        if (js.getPendingJob(JOB_DAILY_A) == null && js.getPendingJob(JOB_DAILY_B) == null) {
            scheduleNextDaily(context, JOB_DAILY_A)
        }
    }

    /** Books the check for the next 9 AM using ZonedDateTime so DST shifts don't drift the reminder hour. */
    internal fun scheduleNextDaily(context: Context, currentJobId: Int? = null) {
        val targetId = if (currentJobId == JOB_DAILY_A) JOB_DAILY_B else JOB_DAILY_A
        val now = ZonedDateTime.now()
        var next = now.toLocalDate().atTime(REMIND_AT).atZone(now.zone)
        if (!next.isAfter(now.plusMinutes(5))) next = now.toLocalDate().plusDays(1).atTime(REMIND_AT).atZone(now.zone)
        val delay = Duration.between(now, next).toMillis().coerceAtLeast(60_000L)
        runCatching {
            jobs(context)?.schedule(
                job(context, targetId).setMinimumLatency(delay).setOverrideDeadline(delay + TimeUnit.HOURS.toMillis(2)).build()
            )
        }
    }

    internal fun isDaily(jobId: Int) = jobId == JOB_DAILY_A || jobId == JOB_DAILY_B

    /**
     * Catches up strictly past billing dates (< today), sends any due reminders for today/upcoming,
     * then auto-logs payments due today. Serialized by [checkGate] so app startup and the daily job
     * never post duplicate notifications.
     */
    suspend fun runCheck(context: Context) = checkGate.withLock {
        val c = (context.applicationContext as MiApp).container
        val settings = c.settings.current()
        val today = LocalDate.now()
        // Advance stale past-due subscriptions (< today) first so today's/upcoming reminders aren't skipped.
        c.repository.processDueSubscriptions(today.minusDays(1))
        if (settings.renewalReminders && canNotify(context)) {
            val subs = c.repository.allSubscriptions()
            val due = Reminders.due(subs, today, settings.reminderDaysBefore, c.settings.sentReminders())
            val posted = due.filter { post(context, it) }
            c.settings.markRemindersSent(posted.map { it.key })
        }
        c.repository.processDueSubscriptions(today)
        if (settings.budgetAlerts && canNotify(context)) {
            val tree = CategoryTree(c.repository.allCategories())
            val purchases = c.repository.allPurchases()
            val statuses = Budgets.statuses(tree, purchases, today, settings.firstDayOfWeek)
            val alerts = BudgetForecast.dueAlerts(statuses, settings.budgetAlertThresholdPct, c.settings.sentBudgetAlerts())
            val postedAlerts = alerts.filter { postBudgetAlert(context, it, settings.hideAmounts) }
            c.settings.markBudgetAlertsSent(postedAlerts.map { it.key })
        }
        // the same daily job keeps the This Month widget current (a new month, a renewal logged)
        runCatching { com.jlees.mibudget.widget.MonthWidget.update(context) }
    }

    /** Runs the check immediately (e.g. after editing a subscription or from Settings). */
    fun checkNow(context: Context) {
        runCatching { jobs(context)?.schedule(job(context, JOB_NOW).setOverrideDeadline(0).build()) }
    }

    fun ensureChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID, context.getString(R.string.channel_renewals_name), NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { description = context.getString(R.string.channel_renewals_description) }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /** POST_NOTIFICATIONS is granted (always true before Android 13). */
    fun hasPermission(context: Context): Boolean = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Reminders can actually be seen: permission, app notifications on, and the reminders channel not off. */
    fun canNotify(context: Context): Boolean {
        val nm = NotificationManagerCompat.from(context)
        if (!hasPermission(context) || !nm.areNotificationsEnabled()) return false
        val channel = nm.getNotificationChannel(CHANNEL_ID) ?: return true // created on first use
        return channel.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun text(r: Reminder): Pair<String, String> {
        val s = r.subscription
        val price = Money.format(s.amountCents)
        val whenText = when (r.daysUntil) {
            0L -> "today"
            1L -> "tomorrow"
            else -> "in ${r.daysUntil} days"
        }
        return when (r.kind) {
            ReminderKind.RENEWAL -> "${s.name} renews $whenText" to "$price will be charged${if (s.paymentMethod.isNotBlank()) " to ${s.paymentMethod}" else ""}."
            ReminderKind.TRIAL_END -> "${s.name} free trial ends $whenText" to "After that it's $price. Cancel before then if you don't want it."
            ReminderKind.TRIAL_ENDED -> (if (r.daysUntil == 0L) "${s.name} free trial ends today" else "${s.name} free trial has ended") to
                "You're now being charged $price${s.cycle.shortSuffix}. Open mi. Budget to keep it or cancel it."
        }
    }

    fun post(context: Context, r: Reminder): Boolean {
        if (!canNotify(context)) return false
        ensureChannel(context)
        val (title, body) = text(r)
        val open = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_SUBSCRIPTION_ID, r.subscription.id)
        }
        val pi = PendingIntent.getActivity(
            context, r.key.hashCode(), open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_renewal)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        return try {
            NotificationManagerCompat.from(context).notify(r.key.hashCode(), n)
            true
        } catch (_: SecurityException) {
            // Permission revoked between the check and the post — nothing to do.
            false
        }
    }

    fun budgetAlertText(a: BudgetAlert, hideAmounts: Boolean = false): Pair<String, String> {
        val title = if (a.levelPct >= 100) "${a.categoryName} budget reached"
        else "${a.categoryName} budget at ${a.levelPct}%"
        val body = if (hideAmounts) {
            if (a.levelPct >= 100) "You've reached your ${a.categoryName} budget limit."
            else "You've used at least ${a.levelPct}% of your ${a.categoryName} budget."
        } else {
            val spent = Money.format(a.spentCents)
            val budget = Money.format(a.budgetCents)
            if (a.spentCents > a.budgetCents) "Spent $spent of your $budget budget (${Money.format(a.spentCents - a.budgetCents)} over)."
            else "Spent $spent of your $budget budget."
        }
        return title to body
    }

    fun postBudgetAlert(context: Context, a: BudgetAlert, hideAmounts: Boolean = false): Boolean {
        if (!canNotify(context)) return false
        ensureChannel(context)
        val (title, body) = budgetAlertText(a, hideAmounts)
        val open = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_LIBRARY, true)
        }
        val pi = PendingIntent.getActivity(
            context, a.key.hashCode(), open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_renewal)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        return try {
            NotificationManagerCompat.from(context).notify(a.key.hashCode(), n)
            true
        } catch (_: SecurityException) {
            false
        }
    }
}

/**
 * Runs the reminders check (RenewalReminders.runCheck). Tracks jobs per jobId and books tomorrow's
 * alternating job ID BEFORE calling jobFinished() so Android's cached-app freezer can't drop it.
 */
class RenewalReminderJob : android.app.job.JobService() {
    private val works = ConcurrentHashMap<Int, Job>()

    override fun onStartJob(params: android.app.job.JobParameters): Boolean {
        works.put(params.jobId, (application as MiApp).container.appScope.launch {
            try {
                try { RenewalReminders.runCheck(applicationContext) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { }
                // Schedule tomorrow's alternating job ID while we still hold Android's job wakelock.
                if (RenewalReminders.isDaily(params.jobId)) RenewalReminders.scheduleNextDaily(applicationContext, params.jobId)
                jobFinished(params, false)
            } finally {
                works.remove(params.jobId)
            }
        })?.cancel()
        return true
    }

    override fun onStopJob(params: android.app.job.JobParameters): Boolean {
        works.remove(params.jobId)?.cancel()
        // stopped early (Android needed the resources): try the day's check again
        return RenewalReminders.isDaily(params.jobId)
    }
}
