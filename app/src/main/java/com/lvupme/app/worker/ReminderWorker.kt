package com.lvupme.app.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.lvupme.app.LvUpMeApp
import com.lvupme.app.notification.NotificationHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

class ReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as LvUpMeApp).container
        val settings = runCatching { container.settingsRepository.getSettings() }.getOrNull()
            ?: return Result.success()
        if (!settings.reminderEnabled) return Result.success()

        var cancelled = false
        try {
            val todayCount = container.learningRepository.observeTodayCount().first()
            val streakDays = container.learningRepository.observeStreakDays().first()

            if (todayCount < settings.dailyGoalQuestions) {
                NotificationHelper.showDailyReminder(
                    context = applicationContext,
                    todayCount = todayCount,
                    dailyGoal = settings.dailyGoalQuestions,
                    streakDays = streakDays
                )
            }
        } catch (ce: CancellationException) {
            cancelled = true
            throw ce
        } catch (_: Exception) {
            // Keep daily reminder chain alive even if DB read fails transiently
        } finally {
            if (!cancelled && !isStopped) {
                runCatching {
                    val latestSettings = container.settingsRepository.getSettings()
                    WorkScheduler.syncDailyReminder(
                        context = applicationContext,
                        settings = latestSettings,
                        replaceExisting = true,
                        fromTriggeredWorker = true
                    )
                }
            }
        }
        return Result.success()
    }
}
