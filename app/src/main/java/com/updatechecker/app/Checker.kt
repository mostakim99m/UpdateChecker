package com.updatechecker.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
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
data class CheckResult(val latest: Latest?, val error: String? = null) {
    val failed: Boolean get() = error != null
}

enum class Status { Unchecked, Checking, Update, UpToDate, NotFound, Failed }

/** Checks apps and remembers the answers. Lives outside the activity, so rotating the phone does not stop a check. */
object Checker {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val results = mutableStateMapOf<String, CheckResult>()
    private val checking = mutableStateListOf<String>()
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
        val result = results[app.packageName] ?: return Status.Unchecked
        if (result.failed) return Status.Failed
        val latest = result.latest ?: return Status.NotFound
        return if (isNewer(app.version, app.versionCode, latest.version, latest.code)) Status.Update else Status.UpToDate
    }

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
        scope.launch {
            try {
                val answers = checkMany(appContext, apps, useAptoide) { app, result ->
                    withContext(Dispatchers.Main.immediate) {
                        results[app.packageName] = result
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
                running = false
            }
        }
    }

    fun checkOne(context: Context, app: AppItem, useAptoide: Boolean) {
        if (app.packageName in checking) return
        val appContext = context.applicationContext
        checking += app.packageName
        scope.launch {
            try {
                results[app.packageName] = checkMany(appContext, listOf(app), useAptoide).getValue(app.packageName)
                save(appContext, lastCheck)
            } finally {
                checking -= app.packageName
            }
        }
    }

    private suspend fun save(context: Context, time: Long?) {
        val copy = results.toMap()
        withContext(Dispatchers.IO) { Results.write(context, copy, time) }
    }

    /** Checks the apps in small groups and reports each answer as it comes. */
    suspend fun checkMany(
        context: Context,
        apps: List<AppItem>,
        useAptoide: Boolean,
        onResult: suspend (AppItem, CheckResult) -> Unit = { _, _ -> },
    ): Map<String, CheckResult> {
        val answers = ConcurrentHashMap<String, CheckResult>()
        val (own, others) = apps.partition { Sources.isOnGitHub(it) }
        val groups = own.chunked(1) + others.chunked(20)
        val slots = Semaphore(3)
        coroutineScope {
            groups.forEach { group ->
                launch(Dispatchers.IO) {
                    slots.withPermit {
                        var problem: Exception? = null
                        val aptoide: Map<String, Latest> = if (!useAptoide || Sources.isOnGitHub(group.first())) emptyMap() else try {
                            Sources.aptoide(context, group)
                        } catch (e: Exception) {
                            problem = e
                            emptyMap()
                        }
                        group.forEach { app ->
                            val result = check(app, aptoide[app.packageName], problem)
                            answers[app.packageName] = result
                            onResult(app, result)
                        }
                    }
                }
            }
        }
        return answers
    }

    /** One source being down must not hide the answer of the other. */
    private fun check(app: AppItem, aptoide: Latest?, aptoideProblem: Exception?): CheckResult {
        var problem = aptoideProblem
        val other = try {
            Sources.find(app)
        } catch (e: Exception) {
            problem = e
            null
        }
        val best = listOfNotNull(aptoide, other).maxByOrNull { it.code }
        return CheckResult(best, if (best == null) problem?.let { it.message ?: it.toString() } else null)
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
                else Latest(item.getString("version"), item.getLong("code"), item.getString("source"), item.getString("url"))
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
            apps.put(name, item)
        }
        runCatching {
            file(context).writeText(JSONObject().put("time", time ?: 0L).put("apps", apps).toString())
        }
    }
}
