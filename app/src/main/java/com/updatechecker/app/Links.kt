package com.updatechecker.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

private fun Context.tryStart(intent: Intent): Boolean = try {
    startActivity(intent)
    true
} catch (e: ActivityNotFoundException) {
    false
} catch (e: SecurityException) {
    false
}

private fun Context.say(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

/** Opens a link in the default browser, not in an app that also handles the address. */
fun Context.openInBrowser(url: String) {
    val link = Intent(Intent.ACTION_VIEW, Uri.parse(url))
    val browser = Intent(link).apply {
        selector = Intent(Intent.ACTION_VIEW, Uri.fromParts("https", "", null)).addCategory(Intent.CATEGORY_BROWSABLE)
    }
    if (!tryStart(browser) && !tryStart(link)) say("No browser found")
}

/** The app's page in the Play Store app, or on the web when there is no Play Store. */
fun Context.openInPlay(packageName: String) {
    val page = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName")).setPackage(PLAY_STORE)
    if (!tryStart(page)) openInBrowser("https://play.google.com/store/apps/details?id=$packageName")
}

/** Store apps open in their store. The rest open their download page, or a Google search when none is known. */
fun Context.openUpdate(app: AppItem, latest: Latest?) {
    if (app.store?.packageName == PLAY_STORE) return openInPlay(app.packageName)
    if (app.store != null) {
        val page = Uri.parse("market://details?id=${app.packageName}")
        if (tryStart(Intent(Intent.ACTION_VIEW, page).setPackage(app.store.packageName))) return
    }
    // The Play Store often cannot update an app that came from an APK file, so its page is no use there.
    val url = if (latest == null || latest.source == PLAY_SOURCE) "" else latest.url
    openInBrowser(
        url.ifEmpty { "https://www.google.com/search?q=" + Uri.encode("${app.name} ${latest?.version.orEmpty()} apk download") }
    )
}

fun Context.launchApp(packageName: String) {
    val intent = packageManager.getLaunchIntentForPackage(packageName)
    if (intent == null || !tryStart(intent)) say("This app has no screen to open")
}

fun Context.uninstallApp(packageName: String) {
    if (!tryStart(Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName")))) say("Could not start uninstalling")
}

fun Context.openSystemUpdate() {
    if (!tryStart(Intent("android.settings.SYSTEM_UPDATE_SETTINGS")) &&
        !tryStart(Intent(android.provider.Settings.ACTION_DEVICE_INFO_SETTINGS))
    ) {
        tryStart(Intent(android.provider.Settings.ACTION_SETTINGS))
    }
}
