package com.lowdevco.fynzo.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.lowdevco.fynzo.FynzoApp
import com.lowdevco.fynzo.R
import com.lowdevco.fynzo.data.AccountType
import com.lowdevco.fynzo.data.AccountWithBalance
import com.lowdevco.fynzo.data.AlertType
import com.lowdevco.fynzo.data.BudgetRow
import com.lowdevco.fynzo.data.Subscription
import com.lowdevco.fynzo.data.TxnType
import com.lowdevco.fynzo.data.formatAmount
import com.lowdevco.fynzo.data.rolloverCarry
import com.lowdevco.fynzo.openApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.YearMonth

internal const val BILLS_CHANNEL = "bill_reminders"
private const val ALERTS_CHANNEL = "alerts"
private const val SYNC_TAG = "sync"
/** Starts the tag of every daily reminder, and names their bundle. */
internal const val DUE_TAG = "due:"

fun createNotificationChannels(context: Context) =
    context.getSystemService(NotificationManager::class.java).createNotificationChannels(
        listOf(
            NotificationChannel(BILLS_CHANNEL, "Bill reminders", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(ALERTS_CHANNEL, "Budget, savings and sync alerts", NotificationManager.IMPORTANCE_DEFAULT),
        ),
    )

/** True when Android won't show Fynzo's reminders, whatever Fynzo's own settings say. */
fun remindersBlocked(context: Context): Boolean {
    val manager = NotificationManagerCompat.from(context)
    return !manager.areNotificationsEnabled() ||
        manager.getNotificationChannel(BILLS_CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE
}

/** Shows a notification that opens [route]; [tag] replaces an earlier one with the same tag. Does nothing without permission. */
internal fun notifyUser(
    context: Context, channel: String, tag: String?, title: String, text: String, route: String,
    extra: NotificationCompat.Builder.() -> Unit = {},
) {
    val manager = NotificationManagerCompat.from(context)
    if (!manager.areNotificationsEnabled()) return
    val notification = NotificationCompat.Builder(context, channel)
        .setSmallIcon(R.drawable.ic_notification)
        .setColor(0xFF007D32.toInt())
        .setContentTitle(title)
        .setContentText(text.lineSequence().first())
        .setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .setContentIntent(openApp(context, route))
        .setAutoCancel(true)
        .apply(extra)
        .build()
    try {
        manager.notify(tag, NOTIFICATION_ID, notification)
    } catch (e: SecurityException) {
        // Permission was revoked between the check and the post; skip it.
    }
}

/** One notification per reminder, so each bill gets its own button, bundled under a summary that alone makes a sound. */
internal fun postReminders(context: Context, reminders: List<Reminder>) {
    if (reminders.isEmpty()) return
    fun NotificationCompat.Builder.bundle() = setGroup(DUE_TAG).setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
    for (r in reminders) notifyUser(context, BILLS_CHANNEL, r.tag, r.title, r.text, "upcoming") {
        bundle()
        if (r.entry != null) addAction(
            NotificationCompat.Action.Builder(0, if (r.entry.type == TxnType.INCOME) "Mark as received" else "Mark as paid", PaidReceiver.intent(context, r.tag, r.entry))
                .setAuthenticationRequired(true) // not from the phone's lock screen without unlocking
                .build(),
        )
    }
    notifyUser(context, BILLS_CHANNEL, null, if (reminders.size == 1) "Fynzo reminder" else "${reminders.size} things due soon",
        reminders.joinToString("\n") { "${it.title}: ${it.text}" }, "upcoming") { bundle().setGroupSummary(true) }
}

/** Removes reminders that no longer apply, e.g. the bill was paid here, in the app or on another phone. */
suspend fun dropStaleReminders(app: FynzoApp) {
    val shown = app.getSystemService(NotificationManager::class.java).activeNotifications.mapNotNull { it.tag }.filter { it.startsWith(DUE_TAG) }
    val current = currentReminders(app).map { it.tag }.toSet()
    val manager = NotificationManagerCompat.from(app)
    shown.filter { it !in current }.forEach { manager.cancel(it, NOTIFICATION_ID) }
    if (shown.none { it in current }) manager.cancel(NOTIFICATION_ID)
}

/** Something true right now, sent once when it becomes true. [text] is null when a stronger alert covers it. */
data class Alert(val key: String, val type: AlertType, val title: String, val text: String?)

/** Budgets from 80% used or over their limit ([carry] is last month's unused amount), and jars that reached their target. */
fun currentAlerts(budgets: List<BudgetRow>, carry: Map<String, Long>, accounts: List<AccountWithBalance>, currency: String): List<Alert> {
    val spending = budgets.flatMap { row ->
        val limit = row.budget.amount + (carry[row.budget.categoryId] ?: 0)
        val key = "budget:${row.budget.id}:${row.budget.amount}"
        val over = row.spent > limit
        listOfNotNull(
            // Kept while over the limit too, so dropping back under it isn't announced as "nearly used".
            if (limit > 0 && row.spent * 100 >= limit * 80) Alert("$key:80", AlertType.BUDGETS, "${row.categoryName} budget nearly used",
                if (over) null else "${row.spent * 100 / limit}% used, ${formatAmount(limit - row.spent, currency)} left this month.") else null,
            if (over) Alert("$key:over", AlertType.BUDGETS, "${row.categoryName} budget is over",
                "You've spent ${formatAmount(row.spent - limit, currency)} more than this month's limit.") else null,
        )
    }
    val jars = accounts.mapNotNull { (a, balance) ->
        val target = a.targetAmount ?: return@mapNotNull null
        if (a.type != AccountType.GOAL || target <= 0 || balance < target) null
        else Alert("jar:${a.id}:$target", AlertType.SAVINGS, "${a.name} reached its target", "You've saved ${formatAmount(balance, currency)}. Well done!")
    }
    return spending + jars
}

private val alertLock = Mutex()

/** Compares the records with what was already announced and sends anything new. */
suspend fun checkAlerts(app: FynzoApp) = alertLock.withLock {
    val month = YearMonth.now()
    suspend fun budgets(m: YearMonth) = app.db.budgets().observe(m.toString(), m.atDay(1).toEpochDay(), m.atEndOfMonth().toEpochDay()).first()
    val alerts = currentAlerts(
        budgets(month),
        if (app.settings.rollover.first()) rolloverCarry(budgets(month.minusMonths(1))) else emptyMap(),
        app.db.accounts().observeWithBalance().first(),
        app.settings.currency.first(),
    )
    val fresh = app.settings.newAlerts(alerts.mapTo(mutableSetOf()) { it.key })
    val on = app.settings.alertsOn.first()
    for (a in alerts) if (a.key in fresh && a.type in on && a.text != null) {
        // Tagged by budget or jar id alone, so a newer alert replaces the older one about the same thing.
        notifyUser(app, ALERTS_CHANNEL, a.key.split(':').take(2).joinToString(":"), a.title, a.text, if (a.type == AlertType.BUDGETS) "budgets" else "goals")
    }
}

/** One line per entry, e.g. "Rent: ₹10,000.00 recorded" or, after missed days, "Milk: ₹300.00 recorded (3 payments)". */
fun autoAddLines(added: List<Pair<Subscription, Long>>, currency: String): List<String> =
    added.groupBy { it.first.id }.values.map { payments ->
        "${payments.first().first.name}: ${formatAmount(payments.sumOf { it.second }, currency)} recorded" +
            if (payments.size > 1) " (${payments.size} payments)" else ""
    }

/** Records auto-add entries that came due and tells the user, since it happens without them. */
suspend fun runAutoAdd(app: FynzoApp) {
    val added = app.db.subscriptions().runAutoAdd(LocalDate.now().toEpochDay())
    if (added.isEmpty() || AlertType.AUTO_ADD !in app.settings.alertsOn.first()) return
    val lines = autoAddLines(added, app.settings.currency.first())
    notifyUser(app, ALERTS_CHANNEL, "auto-add", if (lines.size == 1) "Added automatically" else "${lines.size} entries added automatically", lines.joinToString("\n"), "transactions")
}

/** Sync gave up until the user does something: say so once, not on every attempt. */
suspend fun alertSyncStopped(app: FynzoApp, reason: String) {
    if (AlertType.SYNC !in app.settings.alertsOn.first() || !app.settings.claimSyncAlert()) return
    notifyUser(app, ALERTS_CHANNEL, SYNC_TAG, "Google Drive sync stopped", "$reason\nNew changes aren't backed up. Tap to fix it.", "profile")
}

fun clearSyncAlert(context: Context) = NotificationManagerCompat.from(context).cancel(SYNC_TAG, NOTIFICATION_ID)
