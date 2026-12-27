package com.sunosave.app.media

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import com.sunosave.app.R
import com.sunosave.app.localized

object NotificationChannels {
    const val DOWNLOAD = "downloads"
    const val PLAYBACK = "playback"
    const val RESULT = "results"
    const val UPDATES = "updates"

    fun ensure(context: Context) {
        val local = context.localized()
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        fun create(id: String, name: Int, description: Int, importance: Int) {
            val channel = NotificationChannel(id, local.getString(name), importance)
            channel.description = local.getString(description)
            manager.createNotificationChannel(channel)
        }
        create(DOWNLOAD, R.string.channel_download, R.string.channel_download_desc, NotificationManager.IMPORTANCE_LOW)
        create(PLAYBACK, R.string.channel_playback, R.string.channel_playback_desc, NotificationManager.IMPORTANCE_LOW)
        create(RESULT, R.string.channel_result, R.string.channel_result_desc, NotificationManager.IMPORTANCE_DEFAULT)
        create(UPDATES, R.string.channel_updates, R.string.channel_updates_desc, NotificationManager.IMPORTANCE_LOW)
    }
}
