package com.lowdevco.fynzo.work

import com.lowdevco.fynzo.data.dueAmount
import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.lowdevco.fynzo.FynzoApp
import com.lowdevco.fynzo.data.AccountType
import com.lowdevco.fynzo.data.AccountWithBalance
import com.lowdevco.fynzo.data.AlertType
import com.lowdevco.fynzo.data.DebtDirection
import com.lowdevco.fynzo.data.DebtRow
import com.lowdevco.fynzo.data.Subscription
import com.lowdevco.fynzo.data.Txn
import com.lowdevco.fynzo.data.cardBills
import com.lowdevco.fynzo.data.dueLabel
import com.lowdevco.fynzo.data.fdValue
import com.lowdevco.fynzo.data.formatAmount
import com.lowdevco.fynzo.updateSummaryWidgets
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

internal const val NOTIFICATION_ID = 1

/** One thing to remind about. [entry] is set when it can be marked as paid from the notification. */
data class Reminder(val tag: String, val title: String, val text: String, val entry: Subscription? = null)

/**
 * Everything overdue or due by tomorrow: recurring entries, credit-card bills with money owed, open lend/borrow
 * amounts, FD maturities and jar deadlines (also a week ahead). E.g. "Netflix" / "₹199.00 is due tomorrow".
 */
fun reminders(
    recurring: List<Subscription>,
    accounts: List<AccountWithBalance>,
    debts: List<DebtRow>,
    today: Long,
    currency: String,
    recentTxns: List<Txn> = emptyList(),
    fdFlows: List<Txn> = emptyList(),
): List<Reminder> {
    fun money(v: Long) = formatAmount(v, currency)
    fun label(day: Long) = dueLabel(day, today).replaceFirstChar { it.uppercase() }
    val entries = recurring.map { Reminder("$DUE_TAG${it.id}:${it.nextDueDate}", it.name, "${money(it.dueAmount())} is ${dueLabel(it.nextDueDate, today)}", it) }
    val cards = accounts.flatMap { a ->
        cardBills(a, recentTxns, today).filter { it.due <= today + 1 }
            .map { Reminder("$DUE_TAG${a.account.id}:${it.due}", "${a.account.name} bill", "${money(it.amount)} is ${dueLabel(it.due, today)}") }
    }
    val fds = accounts.mapNotNull { (fd, balance) ->
        val matures = fd.maturityDate
        if (fd.type != AccountType.FD || balance <= 0 || matures == null || matures > today + 1) return@mapNotNull null
        val value = "about ${money(fdValue(fd, fdFlows, matures))}"
        Reminder("$DUE_TAG${fd.id}", fd.name, when (val days = today - matures) {
            -1L -> "Matures tomorrow ($value)"
            0L -> "Matures today ($value)"
            else -> "Matured $days ${if (days == 1L) "day" else "days"} ago ($value). Close it to move the money."
        })
    }
    val jars = accounts.mapNotNull { (jar, balance) ->
        val deadline = jar.deadline
        val toGo = jar.targetAmount?.let { it - balance }
        if (jar.type != AccountType.GOAL || deadline == null || deadline - today !in listOf(0L, 1L, 7L) || (toGo != null && toGo <= 0)) null
        else Reminder("$DUE_TAG${jar.id}", "${jar.name} jar", label(deadline) + (toGo?.let { ", ${money(it)} to go" } ?: ""))
    }
    val people = debts.map { (d, repaid) ->
        val left = money(d.amount - repaid)
        Reminder("$DUE_TAG${d.id}", if (d.direction == DebtDirection.LENT) "${d.person} owes you $left" else "Repay ${d.person} $left", label(d.dueDate ?: today))
    }
    return entries + cards + people + fds + jars
}

/** What the daily reminder would say right now, leaving out the types the user switched off. */
suspend fun currentReminders(app: FynzoApp): List<Reminder> {
    val today = LocalDate.now().toEpochDay()
    val on = app.settings.alertsOn.first()
    val bills = AlertType.BILLS in on
    return reminders(
        // From day 0: a missed day (phone off, Doze) must not drop overdue items.
        if (bills) app.db.subscriptions().dueBetween(0, today + 1) else emptyList(),
        app.db.accounts().observeWithBalance().first().filter { if (it.account.type == AccountType.CREDIT) bills else AlertType.SAVINGS in on },
        if (bills) app.db.debts().dueBetween(0, today + 1) else emptyList(),
        today,
        app.settings.currency.first(),
        app.db.txns().observe(today - 62, Long.MAX_VALUE, null, null).first().map { it.txn },
        app.db.txns().observeFdFlows().first(),
    )
}

/** The next time the clock shows [minute] (minutes after midnight), always after [now]. */
fun nextReminder(now: LocalDateTime, minute: Int): LocalDateTime =
    now.toLocalDate().atTime(minute / 60, minute % 60).let { if (it.isAfter(now)) it else it.plusDays(1) }

/** Runs daily: adds auto-add entries that came due, then reminds about what is overdue or due soon. */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as FynzoApp
        // A late run (phone off, Doze) must not make every later one late, so aim each at the chosen time.
        schedule(app, ExistingPeriodicWorkPolicy.UPDATE)
        runAutoAdd(app)
        checkAlerts(app)
        updateSummaryWidgets(app)
        dropStaleReminders(app)
        postReminders(app, currentReminders(app))
        return Result.success()
    }

    companion object {
        /**
         * Schedules the daily check at the user's reminder time. KEEP on app start (it's set once; moving it on
         * every launch could skip a day), UPDATE after a run or when the time changes.
         */
        suspend fun schedule(app: FynzoApp, policy: ExistingPeriodicWorkPolicy = ExistingPeriodicWorkPolicy.KEEP) {
            val next = nextReminder(LocalDateTime.now(), app.settings.reminderMinute.first())
            WorkManager.getInstance(app).enqueueUniquePeriodicWork(
                "bill_reminders_9am", // the original name: a new one would run beside it
                policy,
                PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.DAYS)
                    .setNextScheduleTimeOverride(next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
                    .build(),
            )
        }
    }
}
