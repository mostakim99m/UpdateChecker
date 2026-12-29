package com.updatechecker.app

import android.content.Context
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

const val PLAY_SOURCE = "Play Store"

/** The newest version a source knows. [code] is 0 when the source does not tell it. */
data class Latest(val version: String, val code: Long, val source: String, val url: String)

/**
 * The answer for one app. [onPlay] is true when the app has a Play Store page. [playDate] is the day of its
 * last update there, for pages that say "Varies with device" instead of a version.
 */
data class Found(val latest: Latest?, val onPlay: Boolean, val playDate: Long? = null)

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

    /**
     * GitHub for my own apps, F-Droid for apps that are not from Play, and the Play Store page for the rest.
     * An app that is not from Play is looked up there too, to know whether it has a page.
     */
    fun find(app: AppItem): Found {
        GITHUB[app.packageName]?.let { return Found(github(it), onPlay = false) }
        if (app.store?.packageName == PLAY_STORE) return play(app.packageName)
        var problem: Exception? = null
        val fdroid = try {
            fdroid(app.packageName)
        } catch (e: Exception) {
            problem = e
            null
        }
        val play = try {
            play(app.packageName)
        } catch (e: Exception) {
            problem = e
            Found(null, onPlay = false)
        }
        val latest = fdroid ?: play.latest
        if (latest == null && !play.onPlay) problem?.let { throw it }
        return Found(latest, play.onPlay, play.playDate)
    }

    fun isOnGitHub(app: AppItem) = app.packageName in GITHUB

    // In the page's data the version comes right before the target Android version: [[["6.38.12"]],[[[35,"15"]]
    private val PLAY_VERSION = Regex("""\[\[\["([^"]{1,60})"\]\],\[\[\[\d+""")
    private val PLAY_VERSION_LOOSE = Regex("""\[\[\["(\d+(?:\.\d+)+[^"]{0,30})"\]\]""")

    /** Google has no public API for the newest version, so it is read from the app's Play Store page. */
    private fun play(packageName: String): Found {
        val address = "https://play.google.com/store/apps/details?id=$packageName"
        val url = URL("$address&hl=en")
        val (code, page) = fetch(url)
        if (code == 404) return Found(null, onPlay = false)
        if (code != 200) throw IOException("${url.host} answered with error $code")
        // Some apps show "Varies with device" and have no version here.
        val version = (PLAY_VERSION.find(page) ?: PLAY_VERSION_LOOSE.find(page))?.groupValues?.get(1)
            ?.takeIf { compareVersions(it, it) != null }
        return Found(version?.let { Latest(it, 0, PLAY_SOURCE, address) }, onPlay = true, playDate = if (version == null) playDate(page) else null)
    }

    private val PLAY_DATE = Regex("""Updated on(?:\s*<[^>]*>)+\s*([A-Za-z]{3,9} \d{1,2}, \d{4}|\d{1,2} [A-Za-z]{3,9} \d{4})""")

    internal fun playDate(page: String): Long? {
        val text = PLAY_DATE.find(page)?.groupValues?.get(1) ?: return null
        val pattern = if (text[0].isDigit()) "d MMM yyyy" else "MMM d, yyyy"
        val format = SimpleDateFormat(pattern, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        return try {
            format.parse(text)?.time
        } catch (e: ParseException) {
            null
        }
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
     * An extra source, off by default because some networks cannot reach it. Many apps go in one request.
     * It only answers with files signed with the same key as the installed app. The version is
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

    /** Null when the source answers that it does not have the app. */
    private fun get(address: String): JSONObject? {
        val url = URL(address)
        val (code, body) = fetch(url)
        return answer(url, code, body)
    }

    /** Busy sources are asked again after a pause. */
    private fun fetch(url: URL): Pair<Int, String> {
        var pause = 1_500L
        repeat(2) {
            val result = request(url)
            if (result.first != 429 && result.first < 500) return result
            Thread.sleep(pause)
            pause *= 3
        }
        return request(url)
    }

    private fun request(url: URL): Pair<Int, String> {
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 20_000
            connection.setRequestProperty("User-Agent", "UpdateChecker/${BuildConfig.VERSION_NAME}")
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
