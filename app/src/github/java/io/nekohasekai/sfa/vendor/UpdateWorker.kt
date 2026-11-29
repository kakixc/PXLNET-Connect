package io.nekohasekai.sfa.vendor

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.Operation
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.nekohasekai.sfa.database.Settings
import io.nekohasekai.sfa.update.UpdateSource
import io.nekohasekai.sfa.update.UpdateState
import io.nekohasekai.sfa.update.UpdateTrack
import io.nekohasekai.sfa.update.checkFDroidUpdate
import java.util.concurrent.TimeUnit

class UpdateWorker(private val appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    companion object {
        internal const val WORK_NAME = "AutoUpdate"
        private const val UPDATE_INTERVAL_HOURS = 6L
        private const val TAG = "UpdateWorker"

        fun schedule(context: Context): Operation {
            val manager = WorkManager.getInstance(context)
            if (!Settings.autoUpdateEnabled) {
                Log.d(TAG, "Auto update disabled, cancelled scheduled work")
                return manager.cancelUniqueWork(WORK_NAME)
            }

            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()

            val workRequest = PeriodicWorkRequestBuilder<UpdateWorker>(
                UPDATE_INTERVAL_HOURS,
                TimeUnit.HOURS,
            )
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.HOURS)
                .build()

            return manager.enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                workRequest,
            )
        }
    }

    override suspend fun doWork(): Result {
        if (!Settings.autoUpdateEnabled) {
            Log.d(TAG, "Auto update disabled, skipping")
            return Result.success()
        }

        Log.d(TAG, "Checking for updates...")

        return try {
            val updateInfo = when (UpdateSource.fromString(Settings.updateSource)) {
                UpdateSource.FDROID -> checkFDroidUpdate(appContext)
                UpdateSource.GITHUB -> {
                    val track = UpdateTrack.fromString(Settings.updateTrack)
                    GitHubUpdateChecker().use { it.checkUpdate(track, Settings.githubToken, automatic = true) }
                }
            }

            if (updateInfo == null) {
                Log.d(TAG, "No update available")
                return Result.success()
            }

            Log.d(TAG, "Update available: ${updateInfo.versionName}")
            UpdateState.setUpdate(updateInfo)
            val willInstallSilently = Settings.silentInstallEnabled && ApkInstaller.canSilentInstall()
            if (UpdateSource.fromString(Settings.updateSource) == UpdateSource.GITHUB) {
                UpdateNotification.showIfDue(appContext, updateInfo)
                if (Settings.updatePreDownloadEnabled && !willInstallSilently) {
                    UpdateDownloadWorker.schedule(appContext, updateInfo)
                }
            }

            if (willInstallSilently) {
                Log.d(TAG, "Downloading update...")
                val apkFile = ApkDownloader().use { it.download(updateInfo) }

                Log.d(TAG, "Installing update...")
                ApkInstaller.install(appContext, apkFile)
                Log.d(TAG, "Update installed successfully")
            } else {
                Log.d(TAG, "Silent install not available, update will be shown on next app launch")
            }

            Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "Auto update failed", e)
            Result.retry()
        }
    }
}
