package com.example.util

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.example.data.db.AppDatabase
import kotlinx.coroutines.flow.first
import java.util.Calendar

object LoanDueReminderScheduler {

    const val PREFS_NAME = "amanah_prefs"
    const val KEY_REMINDERS_ENABLED = "loan_reminders_enabled"
    const val KEY_REMINDER_LEAD_DAYS = "loan_reminder_lead_days"
    const val KEY_NOTIFIED_KEYS = "loan_reminder_notified_keys"
    const val ACTION_CHECK_LOAN_REMINDERS = "com.amanahcircle.app.ACTION_CHECK_LOAN_REMINDERS"
    private const val REQUEST_CODE_DAILY_CHECK = 4102

    fun isRemindersEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_REMINDERS_ENABLED, true)
    }

    fun setRemindersEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_REMINDERS_ENABLED, enabled)
            .apply()
        if (enabled) {
            scheduleDailyCheck(context)
        } else {
            cancelDailyCheck(context)
        }
    }

    fun getLeadDays(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_REMINDER_LEAD_DAYS, LoanDueCalculator.DEFAULT_LEAD_DAYS)
            .coerceIn(1, 30)
    }

    fun setLeadDays(context: Context, days: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_REMINDER_LEAD_DAYS, days.coerceIn(1, 30))
            .apply()
    }

    fun clearNotifiedHistory(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_NOTIFIED_KEYS)
            .apply()
    }

    private fun buildAlarmPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, LoanDueReminderReceiver::class.java).apply {
            action = ACTION_CHECK_LOAN_REMINDERS
        }
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_DAILY_CHECK,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun computeNextMorningTriggerMillis(nowMillis: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, 9)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= nowMillis) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    fun scheduleDailyCheck(context: Context, nowMillis: Long = System.currentTimeMillis()) {
        if (!isRemindersEnabled(context)) return
        try {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val triggerAt = computeNextMorningTriggerMillis(nowMillis)
            alarmManager.setInexactRepeating(
                AlarmManager.RTC_WAKEUP,
                triggerAt,
                AlarmManager.INTERVAL_DAY,
                buildAlarmPendingIntent(context)
            )
        } catch (_: SecurityException) {
            // Ignored gracefully if OEM restricts background alarms
        }
    }

    fun cancelDailyCheck(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        alarmManager.cancel(buildAlarmPendingIntent(context))
    }

    suspend fun checkAndNotify(
        context: Context,
        db: AppDatabase = AppDatabase.getDatabase(context),
        nowMillis: Long = System.currentTimeMillis(),
        forceNotify: Boolean = false
    ): List<LoanDueAlert> {
        if (!forceNotify && !isRemindersEnabled(context)) return emptyList()

        val leadDays = getLeadDays(context)
        val activeLoans = db.loanDao().getActiveLoans().first()
        val members = db.memberDao().getAllMembers().first()
        val allAlerts = LoanDueCalculator.computeUpcomingAlerts(
            loans = activeLoans,
            members = members,
            nowMillis = nowMillis,
            leadDays = leadDays
        )
        if (allAlerts.isEmpty()) return emptyList()

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val todayKey = LoanDueCalculator.epochDayKey(nowMillis).toString()
        val storedKeys = prefs.getStringSet(KEY_NOTIFIED_KEYS, emptySet())?.toMutableSet() ?: mutableSetOf()

        val alertsToSend = if (forceNotify) {
            allAlerts
        } else {
            allAlerts.filter { alert ->
                val alertKey = "${alert.loanId}:${alert.installmentNumber}:$todayKey"
                !storedKeys.contains(alertKey)
            }
        }
        if (alertsToSend.isEmpty()) return emptyList()

        val posted = LoanNotificationHelper.showLoanDueNotifications(context, alertsToSend)
        if (posted <= 0) return emptyList()

        // Keep only today's keys + newly recorded keys so prefs stay clean and bounded
        val updatedKeys = storedKeys.filter { it.endsWith(":$todayKey") }.toMutableSet()
        alertsToSend.forEach { alert ->
            updatedKeys.add("${alert.loanId}:${alert.installmentNumber}:$todayKey")
        }
        prefs.edit().putStringSet(KEY_NOTIFIED_KEYS, updatedKeys).apply()

        return alertsToSend
    }
}
