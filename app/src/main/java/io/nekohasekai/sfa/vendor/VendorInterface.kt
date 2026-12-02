package io.nekohasekai.sfa.vendor

import android.app.Activity
import android.content.Context
import androidx.camera.core.ImageAnalysis
import io.nekohasekai.sfa.compose.screen.qrscan.QRCodeCropArea
import io.nekohasekai.sfa.update.UpdateInfo
import io.nekohasekai.sfa.update.UpdateSource

interface VendorInterface {
    fun checkUpdate(activity: Activity, byUser: Boolean)

    fun createQRCodeAnalyzer(
        onSuccess: (String) -> Unit,
        onFailure: (Exception) -> Unit,
        onCropArea: ((QRCodeCropArea?) -> Unit)? = null,
    ): ImageAnalysis.Analyzer?

    fun isPerAppProxyAvailable(): Boolean = true

    val hasCustomUpdate: Boolean get() = false

    val updateSources: List<UpdateSource> get() = listOf(UpdateSource.GITHUB)

    fun checkUpdateAsync(automatic: Boolean = false): UpdateInfo? = null

    fun scheduleAutoUpdate() {}

    fun scheduleUpdatePreDownload(context: Context, update: UpdateInfo?) {}

    suspend fun verifySilentInstallMethod(method: String): Boolean = false

    /** Returns false after opening Android's per-app install permission screen. */
    fun ensureUpdateInstallPermission(context: Context): Boolean = true

    suspend fun downloadAndInstall(context: android.content.Context, downloadUrl: String): Unit = throw UnsupportedOperationException("Not supported in this flavor")
}
