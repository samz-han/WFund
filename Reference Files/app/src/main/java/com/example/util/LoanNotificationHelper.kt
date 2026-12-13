package com.example.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

object LoanNotificationHelper {

    const val CHANNEL_ID = "amanah_loan_due_reminders"
    const val CHANNEL_NAME = "Loan Repayment Reminders"
    const val GROUP_KEY = "com.amanahcircle.app.LOAN_REMINDERS"
    const val EXTRA_NAVIGATE_TO = "extra_navigate_to"
    const val TARGET_LOANS = "LOANS"
    const val SUMMARY_NOTIFICATION_ID = 9_999
    private const val BASE_LOAN_NOTIFICATION_ID = 10_000
    private const val CHANNEL_COLOR = 0xFF006C4C.toInt()

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Alerts for administrators when a loan repayment due date is approaching or overdue."
                    enableVibration(true)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    fun showLoanDueNotifications(
        context: Context,
        alerts: List<LoanDueAlert>
    ): Int {
        if (alerts.isEmpty() || !hasNotificationPermission(context)) return 0
        ensureChannel(context)

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val openLoansIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_NAVIGATE_TO, TARGET_LOANS)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            2001,
            openLoansIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val publicPlaceholder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_loan)
            .setContentTitle("Amanah Circle")
            .setContentText("Loan repayment reminder available")
            .setColor(CHANNEL_COLOR)
            .build()

        val cappedAlerts = alerts.take(10)
        cappedAlerts.forEach { alert ->
            val statusText = LoanDueCalculator.formatDueStatusLabel(alert.daysUntilDue)
            val title = "$statusText — ${alert.memberName}"
            val dueDateStr = DateUtils.formatDate(alert.dueDateMillis)
            val installmentStr = CurrencyFormatter.formatPkr(alert.installmentAmount)
            val balanceStr = CurrencyFormatter.formatPkr(alert.outstandingBalance)
            val body = "Installment #${alert.installmentNumber}/${alert.totalInstallments}: $installmentStr due $dueDateStr (Balance: $balanceStr)"

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_loan)
                .setColor(CHANNEL_COLOR)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicPlaceholder)
                .setGroup(GROUP_KEY)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .build()

            val notifId = BASE_LOAN_NOTIFICATION_ID + (alert.loanId % 100_000L).toInt()
            manager.notify(notifId, notification)
        }

        if (cappedAlerts.size > 1) {
            val inboxStyle = NotificationCompat.InboxStyle()
                .setBigContentTitle("${alerts.size} Loan Repayments Due Soon")
            cappedAlerts.forEach { alert ->
                inboxStyle.addLine(
                    "${alert.memberName}: ${CurrencyFormatter.formatPkr(alert.installmentAmount)} (${LoanDueCalculator.formatDueStatusLabel(alert.daysUntilDue)})"
                )
            }
            if (alerts.size > cappedAlerts.size) {
                inboxStyle.setSummaryText("+${alerts.size - cappedAlerts.size} more")
            }

            val summary = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_loan)
                .setColor(CHANNEL_COLOR)
                .setContentTitle("${alerts.size} Loan Repayments Approaching")
                .setContentText("Tap to review upcoming installments.")
                .setStyle(inboxStyle)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicPlaceholder)
                .setGroup(GROUP_KEY)
                .setGroupSummary(true)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .build()

            manager.notify(SUMMARY_NOTIFICATION_ID, summary)
        }

        return cappedAlerts.size
    }
}
