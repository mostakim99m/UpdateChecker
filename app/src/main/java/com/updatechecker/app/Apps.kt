package com.updatechecker.app

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

private const val OLD_AFTER_DAYS = 180L
const val PLAY_STORE = "com.android.vending"

/** The store that installed an app and can update it. */
data class Store(val packageName: String, val name: String)

data class AppItem(
    val name: String,
    val packageName: String,
    val version: String,
    val versionCode: Long,
    val updatedAt: Long,
    val installedAt: Long,
    val sizeBytes: Long,
    /** Null when the app came from a file manager, a browser or with the phone. */
    val store: Store?,
    /** Came with the phone and was never updated on its own. */
    val isSystem: Boolean,
    val canUninstall: Boolean,
    val permissionCount: Int,
) {
    val ageDays: Long
        get() = TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - updatedAt).coerceAtLeast(0)
    /** Installed from a file or a browser, like most mods. Android cannot tell a mod from the original. */
    val isApk: Boolean
        get() = store == null && canUninstall
    val origin: String
        get() = store?.name ?: if (canUninstall) "APK file" else "Built-in"
    val isOld: Boolean
        get() = !isSystem && ageDays > OLD_AFTER_DAYS
}

object Apps {

    /** Reads every installed app, sorted by name. Slow: call it off the main thread. */
    fun load(context: Context): List<AppItem> {
        val pm = context.packageManager
        val stores = HashMap<String, Store?>()
        return pm.getInstalledPackages(PackageManager.GET_PERMISSIONS).mapNotNull { p ->
            val info = p.applicationInfo ?: return@mapNotNull null
            val files = listOfNotNull(info.sourceDir) + (info.splitSourceDirs?.toList() ?: emptyList())
            val builtIn = info.flags and ApplicationInfo.FLAG_SYSTEM != 0
            val updated = info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0
            val installer = installerOf(pm, p.packageName)
            AppItem(
                name = info.loadLabel(pm).toString(),
                packageName = p.packageName,
                version = p.versionName ?: "?",
                versionCode = if (Build.VERSION.SDK_INT >= 28) p.longVersionCode
                else @Suppress("DEPRECATION") p.versionCode.toLong(),
                updatedAt = p.lastUpdateTime,
                installedAt = p.firstInstallTime,
                sizeBytes = files.sumOf { File(it).length() },
                store = installer?.let { stores.getOrPut(it) { storeOf(pm, it) } },
                isSystem = builtIn && !updated,
                canUninstall = !builtIn,
                permissionCount = p.requestedPermissions?.size ?: 0,
            )
        }.sortedBy { it.name.lowercase() }
    }

    private fun installerOf(pm: PackageManager, packageName: String): String? = try {
        if (Build.VERSION.SDK_INT >= 30) {
            pm.getInstallSourceInfo(packageName).installingPackageName
        } else {
            @Suppress("DEPRECATION")
            pm.getInstallerPackageName(packageName)
        }
    } catch (e: Exception) {
        null
    }

    /** An installer is a store when it can open an app's store page; file managers and browsers cannot. */
    private fun storeOf(pm: PackageManager, installer: String): Store? {
        val page = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$installer")).setPackage(installer)
        if (pm.resolveActivity(page, 0) == null) return null
        val name = if (installer == PLAY_STORE) "Play Store" else try {
            pm.getApplicationInfo(installer, 0).loadLabel(pm).toString()
        } catch (e: PackageManager.NameNotFoundException) {
            return null
        }
        return Store(installer, name)
    }

    /** SHA-1 of the key an app is signed with, written like "8B:0D:…". */
    fun signature(context: Context, packageName: String): String? = try {
        val pm = context.packageManager
        val key = if (Build.VERSION.SDK_INT >= 28) {
            pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
                ?.apkContentsSigners?.firstOrNull()
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES).signatures?.firstOrNull()
        }
        key?.let {
            MessageDigest.getInstance("SHA-1").digest(it.toByteArray())
                .joinToString(":") { b -> "%02X".format(Locale.US, b.toInt() and 0xFF) }
        }
    } catch (e: Exception) {
        null
    }
}

fun dateText(millis: Long, pattern: String = "d MMM yyyy"): String =
    SimpleDateFormat(pattern, Locale.ENGLISH).format(Date(millis))

fun ageText(days: Long): String = when {
    days < 1 -> "today"
    days == 1L -> "yesterday"
    days < 30 -> "$days days ago"
    days < 60 -> "1 month ago"
    else -> "${days / 30} months ago"
}

fun sizeText(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb < 1) "${bytes / 1024} KB" else String.format(Locale.US, "%.0f MB", mb)
}
