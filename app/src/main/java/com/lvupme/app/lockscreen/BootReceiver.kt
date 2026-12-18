package com.lvupme.app.lockscreen

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.lvupme.app.LvUpMeApp
import com.lvupme.app.worker.LockScreenCardWorker
import com.lvupme.app.worker.WorkScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.time.LocalTime

/**
 * Restores user-enabled study workers and the lock screen learning card service
 * after a device reboot or in-place app update.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return

        val appCtx = context.applicationContext
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                withTimeout(8_000L) {
                    val container = (appCtx as LvUpMeApp).container
                    val settings = container.settingsRepository.getSettings()
                    WorkScheduler.ensureScheduled(appCtx, settings)
                    if (settings.lockScreenNotifEnabled &&
                        !LockScreenCardWorker.isWithinDnd(LocalTime.now().hour, settings.dndStartHour, settings.dndEndHour)
                    ) {
                        container.learningRepository.syncLockScreenNotification(forcePostIfEnabled = true)
                    }
                    if (settings.lockScreenOverlayEnabled && Settings.canDrawOverlays(appCtx)) {
                        LockScreenService.sync(appCtx, true)
                    }
                }
            } catch (_: Exception) {
                // Prevent broadcast ANR/crash under strict OEM background restrictions
            } finally {
                pending.finish()
            }
        }
    }
}
