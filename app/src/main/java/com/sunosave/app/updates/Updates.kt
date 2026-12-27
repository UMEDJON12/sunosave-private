package com.sunosave.app.updates

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.sunosave.app.AppLanguage
import com.sunosave.app.BuildConfig
import com.sunosave.app.ErrorCode
import com.sunosave.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

const val UPDATE_REPO = "https://github.com/UMEDJON12/sunosave-updates/releases/"
const val UPDATE_JSON_URL = UPDATE_REPO + "latest/download/update.json"
const val UPDATE_CERT_SHA256 = "574ebf818a026c27691234b71e75b6d9bd074134c470bdf3d750e227a05ad877"
const val MAX_UPDATE_APK = 128L * 1024 * 1024

data class UpdateInfo(
    val versionName: String,
    val versionCode: Long,
    val apkUrl: String,
    val sha256: String,
    val size: Long,
    val minSdk: Int,
    val changelog: String,
    val changelogs: Map<String, String>,
    val rawJson: String,
    val certificateSha256: String,
) {
    fun notes(language: AppLanguage): String {
        val code = when (language) {
            AppLanguage.RU -> "ru"
            AppLanguage.TG -> "tg"
            AppLanguage.EN -> "en"
            AppLanguage.SYSTEM -> Locale.getDefault().language
        }
        return changelogs[code]?.takeIf { it.isNotBlank() } ?: changelog
    }

    companion object {
        fun parse(json: String): UpdateInfo? {
            val root = JSONObject(json)
            require(root.getString("packageName") == BuildConfig.APPLICATION_ID)
            require(root.optBoolean("testOnly", false).not())
            val cert = root.getString("certificateSha256").lowercase(Locale.ROOT)
            require(cert == UPDATE_CERT_SHA256)
            val name = root.getString("versionName")
            val code = root.getLong("versionCode")
            val minSdk = root.optInt("minSdk", 26)
            require(name.matches(Regex("[0-9A-Za-z._-]{1,64}")))
            if (code <= BuildConfig.VERSION_CODE.toLong() || minSdk > Build.VERSION.SDK_INT) return null
            val apkUrl = root.getString("apkUrl")
            require(apkUrl == UPDATE_REPO + "download/v$name/SunoSave-$name.apk")
            val hash = root.getString("sha256").lowercase(Locale.ROOT)
            require(hash.matches(Regex("[0-9a-f]{64}")))
            val size = root.getLong("size")
            require(size in 1..MAX_UPDATE_APK)
            val fallback = root.optString("changelog")
            val map = mutableMapOf<String, String>()
            root.optJSONObject("changelogs")?.let { notes ->
                for (language in listOf("ru", "tg", "en")) {
                    val value = notes.optString(language).takeIf { it.isNotBlank() }
                    if (value != null) map[language] = value
                }
            }
            return UpdateInfo(
                versionName = name,
                versionCode = code,
                apkUrl = apkUrl,
                sha256 = hash,
                size = size,
                minSdk = minSdk,
                changelog = fallback,
                changelogs = map,
                rawJson = json,
                certificateSha256 = cert,
            )
        }
    }
}

enum class UpdateStage { PREPARING, DOWNLOADING, VERIFYING, WAITING }

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val versionName: String) : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Downloading(val info: UpdateInfo, val stage: UpdateStage, val percent: Int) : UpdateState
    data class Installing(val info: UpdateInfo?) : UpdateState
    data class Failed(val code: ErrorCode, val info: UpdateInfo? = null) : UpdateState
    data class Installed(val versionName: String) : UpdateState
}

internal object UpdateHttp {
    private val assetHosts = setOf(
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com",
        "github.com",
    )

    val client: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    fun trusted(url: HttpUrl, redirect: Boolean = false): Boolean {
        if (!url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty()) return false
        val host = url.host.lowercase(Locale.ROOT)
        if (host !in assetHosts) return false
        if (redirect) return true
        if (url.toString() == UPDATE_JSON_URL) return true
        return url.toString().startsWith(UPDATE_REPO + "download/")
    }

    fun getText(url: String, maxBytes: Long): String {
        var target = url.toHttpUrlOrNull() ?: throw SunoUpdateException()
        var redirects = 0
        while (true) {
            if (++redirects > 6 || !trusted(target, redirects > 1)) throw SunoUpdateException()
            val request = Request.Builder()
                .url(target)
                .header("User-Agent", "SunoSave/${BuildConfig.VERSION_NAME} (Android)")
                .header("Accept", "application/json,application/octet-stream")
                .header("Accept-Encoding", "identity")
                .header("Cache-Control", "no-cache")
                .build()
            val response = try {
                client.newCall(request).execute()
            } catch (error: IOException) {
                throw error
            }
            try {
                if (response.isRedirect) {
                    val location = response.header("Location") ?: throw SunoUpdateException()
                    target = target.resolve(location) ?: throw SunoUpdateException()
                    continue
                }
                if (!response.isSuccessful) throw SunoUpdateException()
                val body = response.body ?: throw SunoUpdateException()
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(16_384)
                var total = 0L
                body.byteStream().use { input ->
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > maxBytes) throw SunoUpdateException()
                        output.write(buffer, 0, count)
                    }
                }
                return output.toByteArray().toString(Charsets.UTF_8)
            } finally {
                response.close()
            }
        }
    }
}

class SunoUpdateException : Exception()

object Updates {
    private const val PREFS = "sunosave_updates"
    private const val KEY_INFO = "cached_info"
    private const val KEY_LAST_CHECK = "last_check"
    private val mutex = Mutex()
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()
    @Volatile
    private var initialized = false

    fun initialize(context: Context) {
        if (initialized) return
        initialized = true
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (_state.value !is UpdateState.Idle) return
        val cached = prefs.getString(KEY_INFO, null)
        if (!cached.isNullOrBlank()) {
            val info = runCatching { UpdateInfo.parse(cached) }.getOrNull()
            if (info != null) {
                _state.value = UpdateState.Available(info)
                return
            }
        }
        if (prefs.getLong(KEY_LAST_CHECK, 0L) > 0L) {
            _state.value = UpdateState.UpToDate(BuildConfig.VERSION_NAME)
        }
    }

    fun due(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return System.currentTimeMillis() - prefs.getLong(KEY_LAST_CHECK, 0L) >= 24L * 60L * 60L * 1000L
    }

    fun enqueueIfDue(context: Context) {
        if (!due(context)) return
        val request = OneTimeWorkRequestBuilder<UpdateCheckWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        runCatching {
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork("sunosave-update-check", ExistingWorkPolicy.KEEP, request)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun checkAsync(context: Context, manual: Boolean) {
        val app = context.applicationContext
        scope.launch { check(app, manual) }
    }

    suspend fun check(context: Context, manual: Boolean): UpdateState {
        val app = context.applicationContext
        if (!mutex.tryLock()) return _state.value
        return try {
            val current = _state.value
            if (current is UpdateState.Downloading || current is UpdateState.Installing) return current
            val previous = current
            _state.value = UpdateState.Checking
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            prefs.edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val json = UpdateHttp.getText(UPDATE_JSON_URL, 256L * 1024)
                    UpdateInfo.parse(json)
                }
            }
            val next = result.fold(
                onSuccess = { info ->
                    if (info == null) {
                        prefs.edit().remove(KEY_INFO).apply()
                        UpdateState.UpToDate(BuildConfig.VERSION_NAME)
                    } else {
                        prefs.edit().putString(KEY_INFO, info.rawJson).apply()
                        UpdateState.Available(info)
                    }
                },
                onFailure = {
                    if (manual || previous !is UpdateState.Available) {
                        UpdateState.Failed(ErrorCode.UPDATE_CHECK, (previous as? UpdateState.Available)?.info)
                    } else {
                        previous
                    }
                },
            )
            _state.value = next
            next
        } finally {
            mutex.unlock()
        }
    }

    fun download(context: Context, info: UpdateInfo? = null) {
        val current = _state.value
        if (current is UpdateState.Downloading || current is UpdateState.Installing) return
        val target = info ?: (current as? UpdateState.Available)?.info ?: return
        _state.value = UpdateState.Downloading(target, UpdateStage.PREPARING, -1)
        val intent = Intent(context, UpdateDownloadService::class.java)
            .setAction(UpdateDownloadService.ACTION_START)
            .putExtra(UpdateDownloadService.EXTRA_INFO, target.rawJson)
        runCatching {
            ContextCompat.startForegroundService(context.applicationContext, intent)
        }.onFailure {
            _state.value = UpdateState.Failed(ErrorCode.UPDATE_DOWNLOAD, target)
        }
    }

    fun retryDownload(context: Context) {
        val info = (_state.value as? UpdateState.Failed)?.info ?: return
        _state.value = UpdateState.Available(info)
        download(context, info)
    }

    fun cancelDownload() {
        UpdateDownloadService.cancelActive()
    }

    internal fun publish(state: UpdateState) {
        _state.value = state
    }

    internal fun cachedInfo(context: Context): UpdateInfo? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getString(KEY_INFO, null)?.let {
            runCatching { UpdateInfo.parse(it) }.getOrNull()
        }
    }
}

