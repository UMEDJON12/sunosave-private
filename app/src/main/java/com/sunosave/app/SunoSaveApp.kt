package com.sunosave.app

import android.app.Application
import com.sunosave.app.media.NotificationChannels
import com.sunosave.app.updates.UpdateScheduler
import com.sunosave.app.updates.Updates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class SunoSaveApp : Application() {
    lateinit var prefs: AppPreferences
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        prefs = AppPreferences(this)
        val initial = runCatching { runBlocking { prefs.flow.first() } }.getOrDefault(AppSettings())
        prefs.updateCache(initial)
        NotificationChannels.ensure(this)
        scope.launch {
            prefs.flow.collect { settings ->
                prefs.updateCache(settings)
                NotificationChannels.ensure(this@SunoSaveApp)
            }
        }
        Updates.initialize(this)
        UpdateScheduler.schedule(this)
    }
}
