package com.updatechecker.app

import android.content.Context
import android.os.Build
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The newest version a source knows. [code] is 0 when the source does not tell it. */
data class Latest(val version: String, val code: Long, val source: String, val url: String)

/** Asks the update APIs about one app. Everything here blocks: call it off the main thread. */
object Sources {

    /** Apps that are released on GitHub, by package name. */
    private val GITHUB = mapOf(
        "com.updatechecker.app" to "mostakim99m/UpdateChecker",
        "com.linkpilot.app" to "mostakim99m/LinkPilot-Android",
        "com.twinclip.app" to "mostakim99m/TwinClip",
        "com.pocketdesk.app" to "mostakim99m/PocketDesk",
        "com.stayout.app" to "mostakim99m/StayOut",
        "com.kutir.app" to "mostakim99m/Kutir",
        "com.mostakim.hibernator" to "mostakim99m/Hibernator",
        "com.easyvolume.app" to "mostakim99m/EasyVolume",
    )

    /** Null when no source knows the app. Throws [IOException] when a source could not be reached. */
    fun find(context: Context, app: AppItem, useAptoide: Boolean): Latest? {
        GITHUB[app.packageName]?.let { return github(it) }
        // Google has no public API for the newest version on Play, so store apps are looked up on Aptoide.
        val found = listOfNotNull(
            if (useAptoide) aptoide(context, app) else null,
            if (app.store?.packageName != PLAY_STORE) fdroid(app.packageName) else null,
        )
        return found.maxByOrNull { it.code }
    }

    private fun github(repo: String): Latest? {
        val release = get("https://api.github.com/repos/$repo/releases/latest") ?: return null
        val assets = release.optJSONArray("assets") ?: JSONArray()
        val apks = (0 until assets.length())
            .map { assets.getJSONObject(it).getString("browser_download_url") }
            .filter { it.endsWith(".apk", ignoreCase = true) }
        return Latest(
            version = release.getString("tag_name").removePrefix("v"),
            code = 0,
            source = "GitHub",
            url = apks.singleOrNull() ?: release.getString("html_url"),
        )
    }

    private fun fdroid(packageName: String): Latest? {
        val json = get("https://f-droid.org/api/v1/packages/$packageName") ?: return null
        val code = json.getLong("suggestedVersionCode")
        val versions = json.getJSONArray("packages")
        val name = (0 until versions.length()).map { versions.getJSONObject(it) }
            .firstOrNull { it.getLong("versionCode") == code }?.getString("versionName") ?: return null
        return Latest(name, code, "F-Droid", "https://f-droid.org/packages/$packageName/")
    }

    private fun aptoide(context: Context, app: AppItem): Latest? {
        val data = get("https://ws75.aptoide.com/api/7/app/getMeta?package_name=${app.packageName}")
            ?.optJSONObject("data") ?: return null
        val file = data.getJSONObject("file")
        // Only trust a file signed with the same key as the installed app: anything else is a different build.
        val key = file.optJSONObject("signature")?.optString("sha1").orEmpty().uppercase()
        if (key !in Apps.signatures(context, app.packageName)) return null
        val hardware = file.optJSONObject("hardware")
        if (hardware != null) {
            if (hardware.optInt("sdk") > Build.VERSION.SDK_INT) return null
            val cpus = hardware.optJSONArray("cpus") ?: JSONArray()
            if (cpus.length() > 0 && (0 until cpus.length()).none { cpus.getString(it) in Build.SUPPORTED_ABIS }) return null
        }
        return Latest(
            version = file.getString("vername"),
            code = file.getLong("vercode"),
            source = "Aptoide",
            url = data.optJSONObject("urls")?.optString("w").orEmpty(),
        )
    }

    /** Null when the source answers that it does not have the app. */
    private fun get(address: String): JSONObject? {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("User-Agent", "UpdateChecker/${BuildConfig.VERSION_NAME}")
            val code = connection.responseCode
            if (code == 400 || code == 404 || code == 410) return null
            if (code != 200) throw IOException("HTTP $code from ${connection.url.host}")
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            return JSONObject(body)
        } catch (e: JSONException) {
            throw IOException(e)
        } finally {
            connection.disconnect()
        }
    }
}
