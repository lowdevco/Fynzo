package com.lowdevco.fynzo.work

import android.app.NotificationManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.lowdevco.fynzo.FynzoApp
import com.lowdevco.fynzo.data.Cycle
import com.lowdevco.fynzo.data.Subscription
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** Runs the real worker against the app's database and checks the notification is posted. */
@RunWith(AndroidJUnit4::class)
class ReminderWorkerTest {
    @Test fun postsNotificationForBillDueTomorrow() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as FynzoApp
        instrumentation.uiAutomation.grantRuntimePermission(app.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        val sub = Subscription(name = "Test bill", amount = 4200, cycle = Cycle.MONTHLY, nextDueDate = LocalDate.now().toEpochDay() + 1)
        app.db.subscriptions().upsert(sub)
        try {
            val result = TestListenableWorkerBuilder<ReminderWorker>(app).build().doWork()
            assertEquals(ListenableWorker.Result.success(), result)
            // Android posts asynchronously, so give it a moment to appear.
            var texts = emptyList<String>()
            for (attempt in 1..50) {
                texts = app.getSystemService(NotificationManager::class.java).activeNotifications
                    .filter { it.tag?.contains(sub.id) == true }
                    .map { "${it.notification.extras.getCharSequence("android.title")} ${it.notification.extras.getCharSequence("android.bigText")} ${it.notification.actions?.firstOrNull()?.title}" }
                if (texts.isNotEmpty()) break
                kotlinx.coroutines.delay(100)
            }
            assertTrue(texts.toString(), texts.any { "Test bill" in it && "due tomorrow" in it && "Mark as paid" in it })

            // "Mark as paid": moves the due date once; a second tap must not pay the next bill too.
            val dao = app.db.subscriptions()
            val today = LocalDate.now().toEpochDay()
            assertEquals("Test bill marked as paid.", payReminder(dao, sub.id, sub.nextDueDate, today))
            val paid = dao.currentEntry(sub.id)
            assertTrue(paid!!.nextDueDate > sub.nextDueDate)
            assertEquals("Test bill is already marked as paid.", payReminder(dao, sub.id, sub.nextDueDate, today))
            assertEquals(paid, dao.currentEntry(sub.id))
        } finally {
            // Leave the user's data as it was.
            app.db.openHelper.writableDatabase.execSQL("DELETE FROM subscriptions WHERE id = ?", arrayOf(sub.id))
        }
    }
}
