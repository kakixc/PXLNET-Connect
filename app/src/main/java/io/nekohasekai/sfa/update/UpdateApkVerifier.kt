package io.nekohasekai.sfa.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import io.nekohasekai.sfa.BuildConfig
import java.io.File
import java.security.MessageDigest

/** Rejects stale, foreign or differently signed downloads before they enter the update cache. */
object UpdateApkVerifier {
    @Suppress("DEPRECATION")
    fun isValid(context: Context, file: File, update: UpdateInfo, verifyDigest: Boolean = true): Boolean = runCatching {
        if (!file.isFile || file.length() == 0L || update.versionCode <= BuildConfig.VERSION_CODE) {
            return@runCatching false
        }

        val packageManager = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val archive = packageManager.getPackageArchiveInfo(file.absolutePath, flags) ?: return@runCatching false
        val installed = packageManager.getPackageInfo(context.packageName, flags)
        val archiveVersion = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) archive.longVersionCode else archive.versionCode.toLong()
        val installedVersion = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) installed.longVersionCode else installed.versionCode.toLong()
        if (archive.packageName != context.packageName ||
            archiveVersion != update.versionCode.toLong() ||
            archiveVersion <= installedVersion
        ) {
            return@runCatching false
        }

        sameCurrentSigners(archive, installed) &&
            (!verifyDigest || update.sha256?.let { matchesSha256(file, it) } != false)
    }.getOrDefault(false)

    @Suppress("DEPRECATION")
    private fun sameCurrentSigners(archive: PackageInfo, installed: PackageInfo): Boolean {
        val archiveSigners = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archive.signingInfo?.apkContentsSigners?.toSet()
        } else {
            archive.signatures?.toSet()
        }
        val installedSigners = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            installed.signingInfo?.apkContentsSigners?.toSet()
        } else {
            installed.signatures?.toSet()
        }
        return !archiveSigners.isNullOrEmpty() && archiveSigners == installedSigners
    }

    private fun matchesSha256(file: File, expected: String): Boolean {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        return actual.equals(expected, ignoreCase = true)
    }
}
