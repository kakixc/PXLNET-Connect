package io.nekohasekai.sfa.analytics

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.nekohasekai.sfa.BuildConfig
import java.io.IOException
import java.net.URL
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal object ConnectAnalytics {
    enum class Consent { Off, On }

    private class Credentials(val installationId: String, val secret: String)

    private const val PREFERENCES = "connect-installation-analytics"
    private const val ID = "installation_id"
    private const val SECRET = "installation_secret"
    private const val STATE = "consent"
    private const val PROMPTED = "prompted"
    private const val LAST_DAY = "last_activity_utc_day"
    private const val LAST_ATTEMPT = "last_activity_attempt"
    private const val ERASE_WORK = "EraseConnectAnalyticsInstallation"
    private const val PENDING_ERASE = "pending_erase:"

    private val requests = Mutex()
    private val mutableConsent = MutableStateFlow(Consent.Off)
    val consent = mutableConsent.asStateFlow()

    private fun preferences(context: Context) =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    private fun readConsent(context: Context): Consent =
        Consent.entries.firstOrNull { it.name == preferences(context).getString(STATE, null) } ?: Consent.Off

    @Synchronized
    fun restore(context: Context) {
        val prefs = preferences(context)
        if (prefs.getString(STATE, null) == "Erasing") {
            setDisabled(context)
        }
        mutableConsent.value = readConsent(context)
        prefs.all.keys.filter { it.startsWith(PENDING_ERASE) }.forEach {
            scheduleErase(context, it.removePrefix(PENDING_ERASE))
        }
    }

    @Synchronized
    fun takePrompt(context: Context): Boolean {
        val prefs = preferences(context)
        if (readConsent(context) != Consent.Off || prefs.getBoolean(PROMPTED, false)) return false
        return prefs.edit().putBoolean(PROMPTED, true).commit()
    }

    @Synchronized
    fun setEnabled(context: Context, enabled: Boolean) {
        if (enabled == (readConsent(context) == Consent.On)) return
        if (!enabled) {
            setDisabled(context)
            return
        }
        val secret = ByteArray(32).also(SecureRandom()::nextBytes)
        val saved = preferences(context).edit()
            .putString(STATE, Consent.On.name)
            .putBoolean(PROMPTED, true)
            .putString(ID, UUID.randomUUID().toString())
            .putString(SECRET, android.util.Base64.encodeToString(
                secret, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING,
            ))
            .remove(LAST_DAY)
            .remove(LAST_ATTEMPT)
            .commit()
        if (saved) mutableConsent.value = Consent.On
    }

    private fun setDisabled(context: Context) {
        val credentials = credentials(context)
        val editor = preferences(context).edit()
            .putString(STATE, Consent.Off.name)
            .putBoolean(PROMPTED, true)
            .remove(ID).remove(SECRET).remove(LAST_DAY).remove(LAST_ATTEMPT)
        if (credentials != null) {
            editor.putString(PENDING_ERASE + credentials.installationId, credentials.secret)
        }
        if (!editor.commit()) return
        mutableConsent.value = Consent.Off
        credentials?.let { scheduleErase(context, it.installationId) }
    }

    suspend fun reportForeground(context: Context) = withContext(Dispatchers.IO) {
        requests.withLock {
            val now = System.currentTimeMillis()
            val day = TimeUnit.MILLISECONDS.toDays(now)
            val prefs = preferences(context)
            val credentials = synchronized(this@ConnectAnalytics) {
                if (readConsent(context) != Consent.On || prefs.getLong(LAST_DAY, -1) == day) return@withLock
                if (now - prefs.getLong(LAST_ATTEMPT, 0L) in 0 until TimeUnit.MINUTES.toMillis(15)) return@withLock
                val active = credentials(context) ?: return@withLock
                prefs.edit().putLong(LAST_ATTEMPT, now).apply()
                active
            }
            val status = runCatching {
                post("activity", credentials, JSONObject().put("version", BuildConfig.VERSION_NAME))
            }.getOrNull()
            if (status == 202) synchronized(this@ConnectAnalytics) {
                if (prefs.getString(ID, null) == credentials.installationId) {
                    prefs.edit().putLong(LAST_DAY, day).apply()
                }
            }
        }
    }

    suspend fun erase(context: Context, installationId: String): Boolean = withContext(Dispatchers.IO) {
        val prefs = preferences(context)
        val pendingKey = PENDING_ERASE + installationId
        // Let any in-flight activity for the retired ID finish before deleting it.
        val secret = requests.withLock { prefs.getString(pendingKey, null) } ?: return@withContext true
        val status = runCatching { post("erase", Credentials(installationId, secret), JSONObject()) }.getOrNull()
        if (status != 204) return@withContext false
        synchronized(this@ConnectAnalytics) {
            prefs.edit().remove(pendingKey).commit()
        }
    }

    private fun credentials(context: Context): Credentials? {
        val prefs = preferences(context)
        val id = prefs.getString(ID, null) ?: return null
        val secret = prefs.getString(SECRET, null) ?: return null
        return Credentials(id, secret)
    }

    private fun scheduleErase(context: Context, installationId: String) {
        val request = OneTimeWorkRequestBuilder<ConnectAnalyticsEraseWorker>()
            .setInputData(workDataOf(ID to installationId))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("$ERASE_WORK:$installationId", ExistingWorkPolicy.KEEP, request)
    }

    private fun post(action: String, credentials: Credentials, data: JSONObject): Int {
        val endpoint = URL("${BuildConfig.PXL_API_BASE_URL.trimEnd('/')}/api/v1/connect/analytics/$action")
        if (endpoint.protocol != "https") throw IOException("Analytics requires HTTPS")
        val connection = endpoint.openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8_000
            connection.readTimeout = 8_000
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Authorization", "Bearer ${credentials.secret}")
            val payload = data.put("installation_id", credentials.installationId).toString().toByteArray()
            connection.setFixedLengthStreamingMode(payload.size)
            connection.outputStream.use { it.write(payload) }
            return connection.responseCode
        } finally {
            connection.disconnect()
        }
    }
}

class ConnectAnalyticsEraseWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val installationId = inputData.getString("installation_id")
        if (installationId == null) {
            // Work scheduled before deletion was tracked per installation.
            ConnectAnalytics.restore(applicationContext)
            return Result.success()
        }
        return if (ConnectAnalytics.erase(applicationContext, installationId)) Result.success() else Result.retry()
    }
}
