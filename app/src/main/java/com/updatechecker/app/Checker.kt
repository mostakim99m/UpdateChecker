package com.updatechecker.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** What the last check of an app said. [latest] is null when no source knows the app, [error] tells why a check failed. */
data class CheckResult(
    val latest: Latest?,
    val error: String? = null,
    val onPlay: Boolean = false,
    val playDate: Long? = null,
) {
    val failed: Boolean get() = error != null

    fun statusFor(app: AppItem): Status = when {
        failed -> Status.Failed
        latest != null ->
            if (isNewer(app.version, app.versionCode, latest.version, latest.code)) Status.Update else Status.UpToDate
        playDate == null -> Status.NotFound
        // No version number on Play, only a date: anything put on the phone before that day is older.
        app.updatedAt < playDate -> Status.Update
        app.store?.packageName == PLAY_STORE -> Status.UpToDate
        // An APK file installed later can still be an old version.
        else -> Status.NotFound
    }
}

enum class Status { Unchecked, Checking, Update, UpToDate, NotFound, Failed }

/** Checks apps and remembers the answers. Lives outside the activity, so rotating the phone does not stop a check. */
object Checker {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val results = mutableStateMapOf<String, CheckResult>()
    private val checking = mutableStateMapOf<String, Boolean>()
    private var loaded = false

    var running by mutableStateOf(false)
        private set
    var done by mutableIntStateOf(0)
        private set
    var total by mutableIntStateOf(0)
        private set
    var lastCheck by mutableStateOf<Long?>(null)
        private set
    /** Why the last full check got no answer at all. */
    var problem by mutableStateOf<String?>(null)
        private set

    fun resultOf(app: AppItem): CheckResult? = results[app.packageName]

    fun statusOf(app: AppItem): Status {
        if (app.packageName in checking) return Status.Checking
        return results[app.packageName]?.statusFor(app) ?: Status.Unchecked
    }

    /** The answer so far, also while the app is being checked again. */
    fun knownStatusOf(app: AppItem): Status = results[app.packageName]?.statusFor(app) ?: Status.Unchecked

    /** Shows the answers of the last check, also those of the weekly check in the background. */
    fun restore(context: Context) {
        val time = Results.time(context)
        if (running || (loaded && time == lastCheck)) return
        loaded = true
        results.clear()
        results.putAll(Results.read(context))
        lastCheck = time
    }

    fun checkAll(context: Context, apps: List<AppItem>, useAptoide: Boolean) {
        if (running || apps.isEmpty()) return
        val appContext = context.applicationContext
        running = true
        problem = null
        done = 0
        total = apps.size
        apps.forEach { checking[it.packageName] = true }
        scope.launch {
            try {
                val answers = checkMany(appContext, apps, useAptoide) { app, result ->
                    withContext(Dispatchers.Main.immediate) {
                        results[app.packageName] = result
                        checking.remove(app.packageName)
                        done++
                    }
                }
                if (answers.values.all { it.failed }) {
                    problem = answers.values.firstNotNullOfOrNull { it.error }
                } else {
                    val now = System.currentTimeMillis()
                    lastCheck = now
                    save(appContext, now)
                }
            } finally {
                apps.forEach { checking.remove(it.packageName) }
                running = false
            }
        }
    }

    fun checkOne(context: Context, app: AppItem, useAptoide: Boolean) {
        if (app.packageName in checking) return
        val appContext = context.applicationContext
        checking[app.packageName] = true
        scope.launch {
            try {
                results[app.packageName] = checkMany(appContext, listOf(app), useAptoide).getValue(app.packageName)
                save(appContext, lastCheck)
            } finally {
                checking.remove(app.packageName)
            }
        }
    }

    private suspend fun save(context: Context, time: Long?) {
        val copy = results.toMap()
        withContext(Dispatchers.IO) { Results.write(context, copy, time) }
    }

    /** Checks a few apps at a time and reports each answer as it comes. */
    suspend fun checkMany(
        context: Context,
        apps: List<AppItem>,
        useAptoide: Boolean,
        onResult: suspend (AppItem, CheckResult) -> Unit = { _, _ -> },
    ): Map<String, CheckResult> {
        val answers = ConcurrentHashMap<String, CheckResult>()
        val aptoide = if (useAptoide) askAptoide(context, apps.filter { !Sources.isOnGitHub(it) }) else emptyMap()
        val slots = Semaphore(4)
        coroutineScope {
            apps.forEach { app ->
                launch(Dispatchers.IO) {
                    val result = slots.withPermit { check(app, aptoide[app.packageName]) }
                    answers[app.packageName] = result
                    onResult(app, result)
                }
            }
        }
        return answers
    }

    /** Aptoide is only an extra, so when it cannot be reached the other sources still answer. */
    private suspend fun askAptoide(context: Context, apps: List<AppItem>): Map<String, Latest> =
        withContext(Dispatchers.IO) {
            val found = HashMap<String, Latest>()
            try {
                apps.chunked(20).forEach { found.putAll(Sources.aptoide(context, it)) }
            } catch (e: Exception) {
                // Keep what came before the failure.
            }
            found
        }

    private fun check(app: AppItem, aptoide: Latest?): CheckResult {
        var problem: String? = null
        val found = try {
            Sources.find(app)
        } catch (e: Exception) {
            problem = e.message ?: e.toString()
            null
        }
        val other = found?.latest
        val best = when {
            other == null -> aptoide
            aptoide == null -> other
            else -> if ((compareVersions(aptoide.version, other.version) ?: 0) > 0) aptoide else other
        }
        return CheckResult(best, if (best == null) problem else null, found?.onPlay == true, found?.playDate)
    }
}

/** The answers of the last check, kept in a small file. */
object Results {
    private fun file(context: Context) = File(context.filesDir, "results.json")

    private fun json(context: Context): JSONObject? =
        runCatching { JSONObject(file(context).readText()) }.getOrNull()

    fun time(context: Context): Long? = json(context)?.optLong("time")?.takeIf { it > 0 }

    fun read(context: Context): Map<String, CheckResult> = runCatching {
        val apps = json(context)?.getJSONObject("apps") ?: return emptyMap()
        apps.keys().asSequence().associateWith { key ->
            val item = apps.getJSONObject(key)
            CheckResult(
                if (!item.has("version")) null
                else Latest(item.getString("version"), item.getLong("code"), item.getString("source"), item.getString("url")),
                onPlay = item.optBoolean("play"),
                playDate = item.optLong("playDate").takeIf { it > 0 },
            )
        }
    }.getOrDefault(emptyMap())

    @Synchronized
    fun write(context: Context, results: Map<String, CheckResult>, time: Long?) {
        val apps = JSONObject()
        results.filterValues { !it.failed }.forEach { (name, result) ->
            val item = JSONObject()
            result.latest?.let {
                item.put("version", it.version).put("code", it.code).put("source", it.source).put("url", it.url)
            }
            if (result.onPlay) item.put("play", true)
            result.playDate?.let { item.put("playDate", it) }
            apps.put(name, item)
        }
        runCatching {
            file(context).writeText(JSONObject().put("time", time ?: 0L).put("apps", apps).toString())
        }
    }
}
