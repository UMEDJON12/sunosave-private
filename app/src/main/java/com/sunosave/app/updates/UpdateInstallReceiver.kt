package com.sunosave.app.updates

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.sunosave.app.ErrorCode

class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_INSTALL_STATUS) return
        val version = intent.getStringExtra(EXTRA_VERSION)
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                Updates.publish(UpdateState.Installing(Updates.cachedInfo(context)))
                val confirm = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(PackageInstaller.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(PackageInstaller.EXTRA_INTENT) as? Intent
                } ?: return
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(confirm) }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                Updates.publish(UpdateState.Installed(version.orEmpty()))
            }
            else -> {
                Updates.publish(UpdateState.Failed(ErrorCode.UPDATE_INSTALL, Updates.cachedInfo(context)))
            }
        }
    }

    companion object {
        const val ACTION_INSTALL_STATUS = "com.sunosave.app.action.INSTALL_STATUS"
        const val EXTRA_VERSION = "version"
    }
}
