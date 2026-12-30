package com.lowdevco.fynzo.sync

import android.content.Context
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Mutex
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.lowdevco.fynzo.FynzoApp
import com.lowdevco.fynzo.data.BackupException
import com.lowdevco.fynzo.data.exportBackup
import com.lowdevco.fynzo.data.mergeSnapshot
import com.lowdevco.fynzo.data.now
import com.lowdevco.fynzo.work.alertSyncStopped
import com.lowdevco.fynzo.work.clearSyncAlert
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Two-way sync with the user's Drive: download the other phones' copy, merge it (newest edit wins),
 * upload the result. Runs only with internet; offline, Fynzo keeps working and WorkManager waits.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        syncLock.withLock { sync() }
    }

    private suspend fun sync(): Result {
        val app = applicationContext as FynzoApp
        val settings = app.settings
        val email = settings.profile.first()?.email
        if (email == null || !settings.syncOn.first()) return Result.success()
        suspend fun status(text: String) = settings.setSyncStatus(text, email)
        /** For failures that won't fix themselves by retrying. */
        suspend fun stopped(text: String) {
            status(text)
            alertSyncStopped(app, text)
        }
        return try {
            val token = GoogleAuth.tokenSilently(app) ?: throw SignInNeeded()
            val drive = Drive(token)
            if (!drive.profile().second.equals(settings.profile.first()?.email, ignoreCase = true)) throw SignInNeeded()
            val files = drive.findFiles()
            val id = files.firstOrNull()
            val revision = id?.let { drive.revision(it) }
            val replace = settings.forcePush.first()
            if (replace && files.size > 1) throw BackupException("Your Drive has more than one Fynzo sync copy, so the restore can't replace it. In Settings > Danger Zone, delete Fynzo data from Google Drive, then turn sync back on.")
            if (!replace) {
                // Concurrent first uploads may have created multiple files. Merge all
                // and write to the same deterministic primary without deleting any.
                for (file in files) mergeSnapshot(app.db, drive.download(file))
            }
            val snapshot = exportBackup(app.db)
            if (files != drive.findFiles() || (id != null && drive.revision(id) != revision)) throw DriveConflict()
            if (!settings.syncOn.first()) return Result.success()
            // Once uploading, finish and clear forcePush together: a cancel in between would leave
            // forcePush set and the next sync would overwrite other phones' changes.
            withContext(NonCancellable) {
                drive.upload(id, snapshot, revision)
                settings.synced(now(), email)
                clearSyncAlert(app)
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SignInNeeded) {
            stopped("Sign in again to keep syncing.")
            Result.success()
        } catch (e: BackupException) {
            stopped(e.message ?: "Sync stopped.")
            Result.success()
        } catch (e: DriveConflict) {
            status("Drive changed during sync. Will retry.")
            Result.retry()
        } catch (e: DriveRejected) {
            // A permanent refusal (e.g. 403 forbidden): retrying with backoff would never succeed.
            stopped("Google Drive refused the sync (error ${e.code}). It will try again on the next change.")
            Result.success()
        } catch (e: IOException) {
            // Network dropped or Google hiccuped: try again later with backoff.
            status("Couldn't reach Google Drive. Will retry.")
            Result.retry()
        } catch (e: Exception) {
            // Google Play services errors (e.g. sign-in revoked) arrive wrapped here.
            stopped("Sync stopped: ${e.cause?.message ?: e.message}")
            Result.success()
        }
    }

    companion object {
        internal val syncLock = Mutex()
        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /** Sync soon (after [delaySeconds], so a burst of edits becomes one sync), as soon as there's internet. */
        fun request(context: Context, delaySeconds: Long = 0) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "sync",
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<SyncWorker>()
                    .setConstraints(online)
                    .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                    .build(),
            )
        }

        /** A safety-net sync every 6 hours (online only), so other phones' changes arrive even without edits here. */
        fun schedulePeriodic(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "sync-periodic",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS).setConstraints(online).build(),
            )
        }

        fun stop(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork("sync")
            WorkManager.getInstance(context).cancelUniqueWork("sync-periodic")
        }
    }
}
