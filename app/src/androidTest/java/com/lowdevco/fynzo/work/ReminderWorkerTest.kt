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
            val texts = app.getSystemService(NotificationManager::class.java).activeNotifications
                .map { it.notification.extras.getCharSequence("android.bigText").toString() }
            assertTrue(texts.toString(), texts.any { "Test bill" in it && "due tomorrow" in it })
        } finally {
            // Leave the user's data as it was.
            app.db.openHelper.writableDatabase.execSQL("DELETE FROM subscriptions WHERE id = ?", arrayOf(sub.id))
        }
    }
}
