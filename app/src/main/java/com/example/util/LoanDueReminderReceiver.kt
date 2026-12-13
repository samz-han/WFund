package com.example.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class LoanDueReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != LoanDueReminderScheduler.ACTION_CHECK_LOAN_REMINDERS
        ) {
            return
        }

        val pendingResult: PendingResult? = goAsync()
        if (action == Intent.ACTION_BOOT_COMPLETED && LoanDueReminderScheduler.isRemindersEnabled(context)) {
            LoanDueReminderScheduler.scheduleDailyCheck(context)
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (LoanDueReminderScheduler.isRemindersEnabled(context)) {
                    LoanDueReminderScheduler.checkAndNotify(context)
                }
            } finally {
                pendingResult?.finish()
            }
        }
    }
}
