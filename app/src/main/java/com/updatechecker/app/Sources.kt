package com.updatechecker.app

import android.content.Context
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The newest version a source knows. [code] is 0 when the source does not tell it. */
data class Latest(val version: String, val code: Long, val source: String, val url: String)

/** Asks the update APIs. Everything here blocks: call it off the main thread. */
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

    fun isOnGitHub(app: AppItem) = app.packageName in GITHUB

    /** GitHub for my own apps, F-Droid for apps that are not from Play. Null when the source does not have the app. */
    fun find(app: AppItem): Latest? {
        GITHUB[app.packageName]?.let { return github(it) }
        return if (app.store?.packageName != PLAY_STORE) fdroid(app.packageName) else null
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

    /**
     * Google has no public API for the newest version on Play, so store apps are looked up on Aptoide, many in
     * one request. It only answers with files signed with the same key as the installed app. The version is
     * sent as 1, so it also names apps that are already up to date. Apps it does not have are left out.
     */
    fun aptoide(context: Context, apps: List<AppItem>): Map<String, Latest> {
        val asked = JSONArray()
        for (app in apps) {
            val key = Apps.signature(context, app.packageName) ?: continue
            asked.put(JSONObject().put("package", app.packageName).put("vercode", 1).put("signature", key))
        }
        if (asked.length() == 0) return emptyMap()
        val list = get("https://ws75.aptoide.com/api/7/listAppsUpdates?apks_data=" + URLEncoder.encode(asked.toString(), "UTF-8"))
            ?.optJSONArray("list") ?: return emptyMap()
        return (0 until list.length()).map { list.getJSONObject(it) }.associate { item ->
            val file = item.getJSONObject("file")
            item.getString("package") to Latest(
                version = file.getString("vername"),
                code = file.getLong("vercode"),
                source = "Aptoide",
                url = item.optString("uname").let { if (it.isEmpty()) "" else "https://$it.en.aptoide.com/" },
            )
        }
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
