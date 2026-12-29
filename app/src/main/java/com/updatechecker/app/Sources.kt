package com.updatechecker.app

import android.content.Context
import android.os.Build
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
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
        // One source being down must not hide the answer of the other.
        var problem: Exception? = null
        fun ask(source: () -> Latest?): Latest? = try {
            source()
        } catch (e: Exception) {
            problem = e
            null
        }
        val found = listOfNotNull(
            if (useAptoide) ask { aptoide(context, app) } else null,
            if (app.store?.packageName != PLAY_STORE) ask { fdroid(app.packageName) } else null,
        )
        if (found.isEmpty()) problem?.let { throw it }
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

    /** Null when the source answers that it does not have the app. Busy sources are asked again after a pause. */
    private fun get(address: String): JSONObject? {
        val url = URL(address)
        var pause = 1_500L
        repeat(2) {
            val (code, body) = request(url)
            if (code != 429 && code < 500) return answer(url, code, body)
            Thread.sleep(pause)
            pause *= 3
        }
        val (code, body) = request(url)
        return answer(url, code, body)
    }

    private fun request(url: URL): Pair<Int, String> {
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 20_000
            connection.setRequestProperty("User-Agent", "UpdateChecker/${BuildConfig.VERSION_NAME}")
            connection.setRequestProperty("Accept", "application/json")
            val code = connection.responseCode
            val stream = if (code < 400) connection.inputStream else connection.errorStream
            return code to stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        } catch (e: UnknownHostException) {
            throw IOException("${url.host} was not found", e)
        } catch (e: SocketTimeoutException) {
            throw IOException("${url.host} did not answer in time", e)
        } finally {
            connection.disconnect()
        }
    }

    private fun answer(url: URL, code: Int, body: String): JSONObject? {
        val json = try {
            JSONObject(body)
        } catch (e: JSONException) {
            null
        }
        if (code == 200 && json != null) return json
        // "Not found" comes with different HTTP codes, so the text of the answer decides first.
        val aptoideError = json?.optJSONArray("errors")?.optJSONObject(0)?.optString("code").orEmpty()
        if (code == 404 || code == 410 || aptoideError.startsWith("APP-") || json?.optString("error") == "NOT_FOUND") return null
        throw IOException("${url.host} answered with error $code $aptoideError".trim())
    }
}
