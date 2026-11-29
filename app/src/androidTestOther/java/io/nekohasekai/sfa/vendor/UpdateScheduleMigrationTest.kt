package io.nekohasekai.sfa.vendor

import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import io.nekohasekai.sfa.database.Settings
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UpdateScheduleMigrationTest {
    @Test
    fun updatesExisting24HourWorkInPlace() {
        assumeTrue("Run in a disposable emulator", Build.HARDWARE in setOf("ranchu", "goldfish"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = WorkManager.getInstance(context)
        val previousSetting = Settings.autoUpdateEnabled
        val oldWork = PeriodicWorkRequestBuilder<UpdateWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(24, TimeUnit.HOURS)
            .build()

        try {
            manager.enqueueUniquePeriodicWork(
                UpdateWorker.WORK_NAME, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, oldWork,
            ).result.get(10, TimeUnit.SECONDS)
            assertEquals(
                TimeUnit.HOURS.toMillis(24),
                manager.getWorkInfoById(oldWork.id).get(10, TimeUnit.SECONDS)?.periodicityInfo?.repeatIntervalMillis,
            )

            Settings.autoUpdateEnabled = true
            UpdateWorker.schedule(context).result.get(10, TimeUnit.SECONDS)
            val active = manager.getWorkInfosForUniqueWork(UpdateWorker.WORK_NAME)
                .get(10, TimeUnit.SECONDS).single { !it.state.isFinished }
            assertEquals(oldWork.id, active.id)
            assertEquals(TimeUnit.HOURS.toMillis(6), active.periodicityInfo?.repeatIntervalMillis)
        } finally {
            Settings.autoUpdateEnabled = previousSetting
            manager.cancelUniqueWork(UpdateWorker.WORK_NAME).result.get(10, TimeUnit.SECONDS)
            if (previousSetting) UpdateWorker.schedule(context).result.get(10, TimeUnit.SECONDS)
        }
    }
}
