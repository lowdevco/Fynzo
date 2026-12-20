package com.lowdevco.fynzo.work

import com.lowdevco.fynzo.data.dueAmount
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.lowdevco.fynzo.FynzoApp
import com.lowdevco.fynzo.MainActivity
import com.lowdevco.fynzo.data.AccountType
import com.lowdevco.fynzo.data.AccountWithBalance
import com.lowdevco.fynzo.data.DebtDirection
import com.lowdevco.fynzo.data.DebtRow
import com.lowdevco.fynzo.data.Subscription
import com.lowdevco.fynzo.data.nextCardDueDate
import com.lowdevco.fynzo.data.dueLabel
import com.lowdevco.fynzo.data.formatAmount
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

private const val CHANNEL_ID = "bill_reminders"
internal const val NOTIFICATION_ID = 1

/**
 * One line per thing due today or tomorrow: recurring entries, credit-card bills with money owed,
 * and open lend/borrow amounts. E.g. "Netflix (₹199.00) is due tomorrow".
 */
fun reminderLines(
    recurring: List<Subscription>,
    accounts: List<AccountWithBalance>,
    debts: List<DebtRow>,
    today: Long,
    currency: String,
): List<String> {
    fun money(v: Long) = formatAmount(v, currency)
    val cards = accounts.mapNotNull { a ->
        val dueDay = a.account.dueDay ?: return@mapNotNull null
        val due = nextCardDueDate(dueDay, today)
        if (a.account.type != AccountType.CREDIT || a.balance >= 0 || due > today + 1) null
        else "${a.account.name} bill (${money(-a.balance)}) is ${dueLabel(due, today)}"
    }
    val people = debts.map { (d, repaid) ->
        val left = money(d.amount - repaid)
        val due = dueLabel(d.dueDate ?: today, today)
        if (d.direction == DebtDirection.LENT) "${d.person} owes you $left, $due" else "Repay ${d.person} $left, $due"
    }
    return recurring.map { "${it.name} (${money(it.dueAmount())}) is ${dueLabel(it.nextDueDate, today)}" } + cards + people
}

/** Runs about once a day: adds auto-add entries that came due, then posts one notification for what is due today or tomorrow. */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val today = LocalDate.now().toEpochDay()
        val app = applicationContext as FynzoApp
        app.db.subscriptions().runAutoAdd(today)
        val lines = reminderLines(
            // From day 0: a missed day (phone off, Doze) must not drop overdue items.
            app.db.subscriptions().dueBetween(0, today + 1),
            app.db.accounts().observeWithBalance().first(),
            app.db.debts().dueBetween(0, today + 1),
            today,
            app.settings.currency.first(),
        )
        val manager = NotificationManagerCompat.from(applicationContext)
        if (lines.isEmpty()) {
            manager.cancel(NOTIFICATION_ID) // everything was paid: drop yesterday's reminder
            return Result.success()
        }
        val text = lines.joinToString("\n")
        if (!manager.areNotificationsEnabled()) return Result.success()

        val open = PendingIntent.getActivity(
            applicationContext, 0, Intent(applicationContext, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder) // shortcut: system icon until Fynzo has its own
            .setContentTitle(if (lines.size == 1) "Fynzo reminder" else "${lines.size} things due soon")
            .setContentText(text.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            // Permission was revoked between the check and the post; skip this reminder.
        }
        return Result.success()
    }

    companion object {
        /** Creates the channel and schedules the daily check; safe to call on every app start. */
        fun schedule(context: Context) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Bill reminders", NotificationManager.IMPORTANCE_DEFAULT),
            )
            // First run at the next 9 AM, then daily; Android may shift it a little to save battery.
            val now = LocalDateTime.now()
            val nine = now.toLocalDate().atTime(9, 0).let { if (it.isAfter(now)) it else it.plusDays(1) }
            val work = WorkManager.getInstance(context)
            // The old name was rescheduled on every launch (pushing runs a day out); the 9 AM one is set once.
            work.cancelUniqueWork("bill_reminders")
            work.enqueueUniquePeriodicWork(
                "bill_reminders_9am",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.DAYS)
                    .setInitialDelay(Duration.between(now, nine))
                    .build(),
            )
        }
    }
}
