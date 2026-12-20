package com.lowdevco.fynzo

import android.app.Application
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.room.InvalidationTracker
import com.lowdevco.fynzo.data.FynzoDatabase
import com.lowdevco.fynzo.data.Settings
import com.lowdevco.fynzo.data.Tables
import com.lowdevco.fynzo.sync.SyncWorker
import com.lowdevco.fynzo.work.ReminderWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

class FynzoApp : Application() {
    val db by lazy { FynzoDatabase.build(this) }
    val settings by lazy { Settings(this) }
    /** For app-wide background work that outlives screens. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Call on IO with SyncWorker.syncLock held and sync disabled. */
    fun clearLocalRecords() {
        db.resetFinancialData()
        getSystemService(android.app.NotificationManager::class.java)
            .cancel(com.lowdevco.fynzo.work.NOTIFICATION_ID)
    }

    // Shared so reopening Settings or Profile cannot start a competing operation.
    val dataActionRunning = kotlinx.coroutines.flow.MutableStateFlow(false)

    val photoRevision = kotlinx.coroutines.flow.MutableStateFlow(0)

    @Volatile private var syncOn = false

    override fun onCreate() {
        super.onCreate()
        ReminderWorker.schedule(this)
        scope.launch {
            settings.syncOn.collect { on ->
                syncOn = on
                if (on) {
                    SyncWorker.request(this@FynzoApp)
                    SyncWorker.schedulePeriodic(this@FynzoApp)
                } else {
                    SyncWorker.stop(this@FynzoApp)
                }
            }
        }
        // Currency is a per-phone setting but synced/restored accounts carry it: follow them when another
        // phone (or a backup) switched it, so new entries don't use the old currency.
        scope.launch {
            db.accounts().observeWithBalance()
                .map { list -> list.map { it.account.currency }.distinct().singleOrNull() }
                .distinctUntilChanged()
                .collect { code -> if (code != null && code != settings.currency.first()) settings.setCurrency(code) }
        }
        // Any change to the data: sync 30 s later (a burst of edits becomes one sync), once online.
        scope.launch {
            db.invalidationTracker.addObserver(object : InvalidationTracker.Observer(Tables.toTypedArray()) {
                override fun onInvalidated(tables: Set<String>) {
                    // While a sync holds the lock these are its own merge writes: re-syncing would only re-upload,
                    // and REPLACE would cancel the running sync.
                    if (syncOn && !SyncWorker.syncLock.isLocked) SyncWorker.request(this@FynzoApp, delaySeconds = 30)
                }
            })
        }
    }
}

/** The app's database, for ViewModel factories. */
val CreationExtras.db: FynzoDatabase get() = (this[APPLICATION_KEY] as FynzoApp).db
