package com.lowdevco.fynzo.work

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.lowdevco.fynzo.FynzoApp
import com.lowdevco.fynzo.data.Subscription
import com.lowdevco.fynzo.data.SubscriptionDao
import com.lowdevco.fynzo.data.TxnType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** The "Mark as paid" button on a reminder. */
class PaidReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as FynzoApp
        val id = intent.getStringExtra("id") ?: return
        val due = intent.getLongExtra("due", 0)
        val pending = goAsync()
        app.scope.launch {
            try {
                val message = payReminder(app.db.subscriptions(), id, due, LocalDate.now().toEpochDay())
                dropStaleReminders(app)
                withContext(Dispatchers.Main) { Toast.makeText(app, message, Toast.LENGTH_LONG).show() }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        fun intent(context: Context, tag: String, entry: Subscription): PendingIntent = PendingIntent.getBroadcast(
            context, 0,
            // The action makes each reminder's intent distinct.
            Intent(context, PaidReceiver::class.java).setAction(tag).putExtra("id", entry.id).putExtra("due", entry.nextDueDate),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

/** Records the payment due on [due], only if it is still the next one: a second tap must not pay the next bill too. Returns what to tell the user. */
suspend fun payReminder(dao: SubscriptionDao, id: String, due: Long, today: Long): String {
    val entry = dao.currentEntry(id)?.takeIf { it.deletedAt == null } ?: return "This entry was deleted."
    val word = if (entry.type == TxnType.INCOME) "received" else "paid"
    if (entry.nextDueDate != due) return "${entry.name} is already marked as $word."
    if (dao.pay(entry, today) == entry) return "Couldn't record ${entry.name}. Open it in Fynzo under Recurring."
    return "${entry.name} marked as $word."
}
