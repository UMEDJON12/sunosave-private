package com.sunosave.app.updates

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import com.android.apksig.ApkVerifier
import com.sunosave.app.BuildConfig
import com.sunosave.app.ErrorCode
import com.sunosave.app.MainActivity
import com.sunosave.app.R
import com.sunosave.app.SunoException
import com.sunosave.app.localizedBaseContext
import com.sunosave.app.messageRes
import com.sunosave.app.media.NotificationChannels
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

class UpdateDownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cancelled = AtomicBoolean(false)
    private var job: Job? = null
    private lateinit var info: UpdateInfo

    @Volatile
    private var currentCall: Call? = null

    @Volatile
    private var finished = false

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(localizedBaseContext(newBase))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    fun cancelDownload() {
        cancelled.set(true)
        currentCall?.cancel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            cancelDownload()
            return START_NOT_STICKY
        }
        if (job?.isActive == true) return START_NOT_STICKY
        val raw = intent?.getStringExtra(EXTRA_INFO) ?: run {
            stopSelf()
            return START_NOT_STICKY
        }
        info = try {
            UpdateInfo.parse(raw) ?: UpdateInfo(
                versionName = "",
                versionCode = 0,
                apkUrl = "",
                sha256 = "",
                size = 0,
                minSdk = 26,
                changelog = "",
                changelogs = emptyMap(),
                rawJson = raw,
                certificateSha256 = "",
            )
        } catch (error: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (info.versionName.isBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }
        NotificationChannels.ensure(this)
        active = this
        finished = false
        Updates.publish(UpdateState.Downloading(info, UpdateStage.PREPARING, -1))
        val started = runCatching {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildNotification(UpdateStage.PREPARING, -1),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        }.isSuccess
        if (!started) {
            Updates.publish(UpdateState.Failed(ErrorCode.UPDATE_DOWNLOAD, info))
            active = null
            stopSelf()
            return START_NOT_STICKY
        }
        job = scope.launch { runDownload() }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        cancelDownload()
        stopSelf()
    }

    override fun onDestroy() {
        if (!finished && job?.isActive == true && ::info.isInitialized) {
            cancelDownload()
            Updates.publish(UpdateState.Available(info))
        }
        if (active === this) active = null
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun runDownload() {
        val directory = File(cacheDir, "updates").apply { mkdirs() }
        val target = File(directory, "SunoSave-${info.versionName}.apk")
        val partial = File(directory, target.name + ".part")
        var failure: ErrorCode? = null
        try {
            partial.delete()
            target.delete()
            updateState(UpdateStage.PREPARING, -1)
            downloadPart(partial)
            checkActive()
            if (partial.length() != info.size) throw SunoUpdateException()
            updateState(UpdateStage.VERIFYING, -1)
            if (!sha256(partial).equals(info.sha256, ignoreCase = true)) throw SunoUpdateException()
            verifyApk(partial)
            if (target.exists()) target.delete()
            if (!partial.renameTo(target)) {
                partial.copyTo(target, overwrite = true)
                partial.delete()
            }
            checkActive()
            install(target)
            finished = true
            withContext(Dispatchers.Main) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            return
        } catch (error: Throwable) {
            failure = when (error) {
                is SunoUpdateException -> ErrorCode.UPDATE_VERIFY
                is SunoException -> error.code
                is CancellationException -> ErrorCode.CANCELLED
                else -> ErrorCode.UPDATE_DOWNLOAD
            }
        } finally {
            runCatching { partial.delete() }
        }
        val code = failure ?: ErrorCode.UPDATE_DOWNLOAD
        if (cancelled.get() || code == ErrorCode.CANCELLED) {
            Updates.publish(UpdateState.Available(info))
        } else {
            Updates.publish(UpdateState.Failed(code, info))
            postResultNotification(getString(R.string.notif_update_failed, getString(code.messageRes())))
        }
        finished = true
        withContext(Dispatchers.Main) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private suspend fun downloadPart(partial: File) {
        var url = info.apkUrl.toHttpUrlOrNull() ?: throw SunoUpdateException()
        var redirects = 0
        while (true) {
            if (++redirects > 6 || !UpdateHttp.trusted(url, redirects > 1)) throw SunoUpdateException()
            checkActive()
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "SunoSave/${BuildConfig.VERSION_NAME} (Android)")
                .header("Accept", "application/vnd.android.package-archive")
                .header("Accept-Encoding", "identity")
                .header("Cache-Control", "no-cache")
                .build()
            val call = UpdateHttp.client.newCall(request)
            currentCall = call
            val response = try {
                call.execute()
            } catch (error: IOException) {
                currentCall = null
                if (cancelled.get()) throw CancellationException("Cancelled")
                throw error
            }
            try {
                if (response.isRedirect) {
                    val location = response.header("Location") ?: throw SunoUpdateException()
                    url = url.resolve(location) ?: throw SunoUpdateException()
                    continue
                }
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                val body = response.body ?: throw SunoUpdateException()
                if (body.contentLength() > MAX_UPDATE_APK) throw SunoUpdateException()
                var written = 0L
                var lastPercent = -2
                partial.outputStream().use { output ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(65_536)
                        while (true) {
                            checkActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            written += count
                            if (written > MAX_UPDATE_APK) throw SunoUpdateException()
                            val percent = ((written * 100) / info.size).toInt().coerceIn(0, 100)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                updateState(UpdateStage.DOWNLOADING, percent)
                            }
                        }
                    }
                }
                if (written <= 0L) throw SunoUpdateException()
                if (body.contentLength() > 0 && written != body.contentLength()) throw SunoUpdateException()
                updateState(UpdateStage.DOWNLOADING, 100)
                return
            } catch (error: IOException) {
                if (cancelled.get()) throw CancellationException("Cancelled")
                throw error
            } finally {
                currentCall = null
                response.close()
            }
        }
    }

    private fun verifyApk(file: File) {
        val packageManager = packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val archive = packageManager.getPackageArchiveInfo(file.absolutePath, flags)
            ?: throw SunoUpdateException()
        if (archive.packageName != packageName) throw SunoUpdateException()
        val archiveCode = if (Build.VERSION.SDK_INT >= 28) {
            archive.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            archive.versionCode.toLong()
        }
        if (archiveCode != info.versionCode || archiveCode <= BuildConfig.VERSION_CODE.toLong()) {
            throw SunoUpdateException()
        }
        if (archive.versionName != info.versionName) throw SunoUpdateException()

        val verifier = ApkVerifier.Builder(file)
            .setMinCheckedPlatformVersion(26)
            .setMaxCheckedPlatformVersion(Build.VERSION.SDK_INT)
            .build()
            .verify()
        if (!verifier.isVerified) throw SunoUpdateException()
        val signer = verifier.signerCertificates.singleOrNull()?.encoded ?: throw SunoUpdateException()
        val digest = MessageDigest.getInstance("SHA-256").digest(signer)
            .joinToString("") { "%02x".format(it) }
        if (!digest.equals(info.certificateSha256, ignoreCase = true) ||
            !digest.equals(UPDATE_CERT_SHA256, ignoreCase = true)
        ) {
            throw SunoUpdateException()
        }
        val installed = if (Build.VERSION.SDK_INT >= 28) {
            packageManager.getPackageInfo(packageName, flags).signingInfo?.apkContentsSigners
                ?.map { it.toByteArray() }.orEmpty()
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, flags).signatures
                ?.map { it.toByteArray() }.orEmpty()
        }
        if (installed.size != 1 || !installed[0].contentEquals(signer)) throw SunoUpdateException()
    }

    private fun install(file: File) {
        if (!packageManager.canRequestPackageInstalls()) {
            throw SunoException(ErrorCode.UPDATE_PERMISSION)
        }
        val installer = packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(packageName)
        }
        val sessionId = installer.createSession(params)
        var committed = false
        try {
            installer.openSession(sessionId).use { session ->
                session.openWrite("base.apk", 0L, file.length()).use { output ->
                    file.inputStream().use { input -> input.copyTo(output, 65_536) }
                    session.fsync(output)
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                val statusIntent = Intent(this, UpdateInstallReceiver::class.java)
                    .setAction(UpdateInstallReceiver.ACTION_INSTALL_STATUS)
                    .putExtra(UpdateInstallReceiver.EXTRA_VERSION, info.versionName)
                val pending = PendingIntent.getBroadcast(this, sessionId, statusIntent, flags)
                session.commit(pending.intentSender)
                committed = true
            }
            Updates.publish(UpdateState.Installing(info))
            file.delete()
        } catch (error: Throwable) {
            if (!committed) runCatching { installer.abandonSession(sessionId) }
            throw error
        }
    }

    private fun updateState(stage: UpdateStage, percent: Int) {
        if (cancelled.get()) return
        Updates.publish(UpdateState.Downloading(info, stage, percent.coerceIn(-1, 100)))
        runCatching {
            NotificationManagerCompat.from(this).notify(
                NOTIFICATION_ID,
                buildNotification(stage, percent),
            )
        }
    }

    private fun buildNotification(stage: UpdateStage, percent: Int): Notification {
        val heading = when (stage) {
            UpdateStage.PREPARING, UpdateStage.DOWNLOADING ->
                getString(R.string.notif_update_downloading, info.versionName)
            UpdateStage.VERIFYING -> getString(R.string.notif_update_verify)
            UpdateStage.WAITING -> getString(R.string.notif_update_permission)
        }
        val detail = if (percent >= 0) getString(R.string.notif_update_percent, percent) else null
        val cancel = PendingIntent.getService(
            this,
            2,
            Intent(this, UpdateDownloadService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val open = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, NotificationChannels.UPDATES)
            .setSmallIcon(R.drawable.ic_stat_suno)
            .setContentTitle(heading)
            .setContentText(detail)
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setProgress(100, percent.coerceAtLeast(0), percent < 0)
            .addAction(R.drawable.ic_stat_cancel, getString(R.string.notif_update_cancel), cancel)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (detail != null) builder.setStyle(NotificationCompat.BigTextStyle().bigText(detail))
        return builder.build()
    }

    private fun postResultNotification(text: String) {
        val manager = NotificationManagerCompat.from(this)
        if (!manager.areNotificationsEnabled()) return
        val open = PendingIntent.getActivity(
            this,
            3,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, NotificationChannels.UPDATES)
            .setSmallIcon(R.drawable.ic_stat_suno)
            .setContentTitle(getString(R.string.updates_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(RESULT_ID, notification) }
    }

    private fun checkActive() {
        if (cancelled.get()) throw CancellationException("Cancelled")
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(65_536)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val ACTION_START = "com.sunosave.app.action.START_UPDATE"
        const val ACTION_CANCEL = "com.sunosave.app.action.CANCEL_UPDATE"
        const val EXTRA_INFO = "update_info"
        const val NOTIFICATION_ID = 51
        const val RESULT_ID = 52

        @Volatile
        private var active: UpdateDownloadService? = null

        fun cancelActive() {
            active?.cancelDownload()
        }
    }
}
