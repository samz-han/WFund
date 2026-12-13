package com.example

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.model.LoanEntity
import com.example.data.model.LoanStatus
import com.example.data.model.MemberEntity
import com.example.data.model.PaymentMethod
import com.example.ui.viewmodel.AmanahViewModel
import com.example.util.LoanDueCalculator
import com.example.util.LoanDueReminderReceiver
import com.example.util.LoanDueReminderScheduler
import com.example.util.LoanNotificationHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LoanNotificationTest {

    private lateinit var application: Application
    private lateinit var context: Context
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        context = application
        context.getSharedPreferences(LoanDueReminderScheduler.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancelAll()
    }

    @After
    fun tearDown() {
        db.close()
        AppDatabase.resetInstanceForTesting()
        context.getSharedPreferences(LoanDueReminderScheduler.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        context.deleteDatabase("amanah_circle.db")
    }

    private fun dateMillis(year: Int, monthZeroBased: Int, day: Int, hour: Int = 10): Long {
        return Calendar.getInstance().apply {
            set(year, monthZeroBased, day, hour, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun calculator_identifiesApproachingOverdueAndExcludesBeyondWindowOrCompleted() {
        val now = dateMillis(2026, Calendar.NOVEMBER, 20)

        val members = listOf(
            MemberEntity(id = 1L, fullName = "Bilal Ahmed", phoneNumber = "03001111111", monthlyContribution = 1_000L),
            MemberEntity(id = 2L, fullName = "Tariq Mahmood", phoneNumber = "03002222222", monthlyContribution = 1_000L),
            MemberEntity(id = 3L, fullName = "Usman Ali", phoneNumber = "03003333333", monthlyContribution = 1_000L),
            MemberEntity(id = 4L, fullName = "Zain Raza", phoneNumber = "03004444444", monthlyContribution = 1_000L),
            MemberEntity(id = 5L, fullName = "Saad Khan", phoneNumber = "03005555555", monthlyContribution = 1_000L),
            MemberEntity(id = 6L, fullName = "Hamza Noor", phoneNumber = "03006666666", monthlyContribution = 1_000L)
        )

        // Loan 1: Disbursed Oct 22 -> Installment #1 due Nov 22 (2 days away -> within leadDays=3)
        val approachingLoan = LoanEntity(
            id = 10L, memberId = 1L, loanAmount = 30_000L, monthlyInstallment = 5_000L,
            repaymentDurationMonths = 6, totalRepaid = 0L, loanDate = dateMillis(2026, Calendar.OCTOBER, 22),
            status = LoanStatus.ACTIVE.name
        )
        // Loan 2: Disbursed Oct 18, 2,000 partial repaid -> Installment #1 due Nov 18 (-2 days overdue), remaining due = 3,000
        val partialOverdueLoan = LoanEntity(
            id = 20L, memberId = 2L, loanAmount = 30_000L, monthlyInstallment = 5_000L,
            repaymentDurationMonths = 6, totalRepaid = 2_000L, loanDate = dateMillis(2026, Calendar.OCTOBER, 18),
            status = LoanStatus.ACTIVE.name
        )
        // Loan 3: Disbursed Sep 20, 1 full installment repaid (5,000) -> Installment #2 due Nov 20 (0 days = Due today)
        val dueTodayAfterInstallment1 = LoanEntity(
            id = 30L, memberId = 3L, loanAmount = 30_000L, monthlyInstallment = 5_000L,
            repaymentDurationMonths = 6, totalRepaid = 5_000L, loanDate = dateMillis(2026, Calendar.SEPTEMBER, 20),
            status = LoanStatus.ACTIVE.name
        )
        // Loan 4: Disbursed Oct 25 -> Due Nov 25 (5 days away -> excluded at leadDays=3, included at leadDays=7)
        val beyondThreeDaysLoan = LoanEntity(
            id = 40L, memberId = 4L, loanAmount = 20_000L, monthlyInstallment = 4_000L,
            repaymentDurationMonths = 5, totalRepaid = 0L, loanDate = dateMillis(2026, Calendar.OCTOBER, 25),
            status = LoanStatus.ACTIVE.name
        )
        // Loan 5: Completed loan must never alert
        val completedLoan = LoanEntity(
            id = 50L, memberId = 5L, loanAmount = 10_000L, monthlyInstallment = 5_000L,
            repaymentDurationMonths = 2, totalRepaid = 10_000L, loanDate = dateMillis(2026, Calendar.OCTOBER, 1),
            status = LoanStatus.COMPLETED.name
        )
        // Loan 6: Jan 31 disbursement -> Month 1 clamps cleanly to Feb 28
        val jan31Loan = LoanEntity(
            id = 60L, memberId = 6L, loanAmount = 12_000L, monthlyInstallment = 2_000L,
            repaymentDurationMonths = 6, totalRepaid = 0L, loanDate = dateMillis(2026, Calendar.JANUARY, 31),
            status = LoanStatus.ACTIVE.name
        )

        val loans = listOf(approachingLoan, partialOverdueLoan, dueTodayAfterInstallment1, beyondThreeDaysLoan, completedLoan)

        val alerts3Days = LoanDueCalculator.computeUpcomingAlerts(loans, members, nowMillis = now, leadDays = 3)
        assertEquals(3, alerts3Days.size)

        // Sorted most urgent first: -2 (Overdue), 0 (Today), +2 (In 2 days)
        assertEquals(20L, alerts3Days[0].loanId)
        assertEquals(-2, alerts3Days[0].daysUntilDue)
        assertEquals(3_000L, alerts3Days[0].installmentAmount)
        assertEquals(1, alerts3Days[0].installmentNumber)
        assertEquals("Overdue by 2 days", LoanDueCalculator.formatDueStatusLabel(alerts3Days[0].daysUntilDue))

        assertEquals(30L, alerts3Days[1].loanId)
        assertEquals(0, alerts3Days[1].daysUntilDue)
        assertEquals(2, alerts3Days[1].installmentNumber)
        assertEquals("Due today", LoanDueCalculator.formatDueStatusLabel(alerts3Days[1].daysUntilDue))

        assertEquals(10L, alerts3Days[2].loanId)
        assertEquals(2, alerts3Days[2].daysUntilDue)
        assertEquals("Due in 2 days", LoanDueCalculator.formatDueStatusLabel(alerts3Days[2].daysUntilDue))

        // With leadDays = 7, Loan 4 (+5 days) is now included
        val alerts7Days = LoanDueCalculator.computeUpcomingAlerts(loans, members, nowMillis = now, leadDays = 7)
        assertEquals(4, alerts7Days.size)
        assertTrue(alerts7Days.any { it.loanId == 40L && it.daysUntilDue == 5 })

        // Verify Jan 31 + 1 calendar month clamps to Feb 28
        val febNow = dateMillis(2026, Calendar.FEBRUARY, 27)
        val janAlert = LoanDueCalculator.computeAlertForLoan(jan31Loan, "Hamza Noor", nowMillis = febNow, leadDays = 3)
        assertNotNull(janAlert)
        assertEquals(1, janAlert!!.daysUntilDue)
        assertEquals("Due tomorrow", LoanDueCalculator.formatDueStatusLabel(janAlert.daysUntilDue))
    }

    @Test
    fun scheduler_postsLocalNotificationAndDeduplicatesSameDay() = runBlocking {
        Shadows.shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNotificationManager = Shadows.shadowOf(notificationManager)

        val now = dateMillis(2026, Calendar.NOVEMBER, 20)
        val m1 = db.memberDao().insertMember(MemberEntity(fullName = "Ayesha Siddiqa", phoneNumber = "03007777777", monthlyContribution = 1_000L))
        val m2 = db.memberDao().insertMember(MemberEntity(fullName = "Faisal Iqbal", phoneNumber = "03008888888", monthlyContribution = 1_000L))

        val loan1Id = db.loanDao().insertLoan(
            LoanEntity(
                memberId = m1,
                loanAmount = 40_000L,
                monthlyInstallment = 4_000L,
                repaymentDurationMonths = 10,
                totalRepaid = 0L,
                loanDate = dateMillis(2026, Calendar.OCTOBER, 22), // Due Nov 22 -> +2 days
                status = LoanStatus.ACTIVE.name
            )
        )

        // First check posts 1 notification
        val sentFirst = LoanDueReminderScheduler.checkAndNotify(context, db, nowMillis = now, forceNotify = false)
        assertEquals(1, sentFirst.size)
        assertEquals(1, shadowNotificationManager.allNotifications.size)

        val postedNotification = shadowNotificationManager.allNotifications.first()
        val extras = postedNotification.extras
        assertTrue(extras.getString(Notification.EXTRA_TITLE)!!.contains("Ayesha Siddiqa"))
        assertTrue(extras.getString(Notification.EXTRA_TEXT)!!.contains("Rs. 4,000"))
        assertEquals(Notification.VISIBILITY_PRIVATE, postedNotification.visibility)
        assertNotNull("Private financial notification must include redacted publicVersion", postedNotification.publicVersion)
        assertNotNull(postedNotification.contentIntent)

        // Same day re-check deduplicates and posts 0 new notifications
        val sentDuplicate = LoanDueReminderScheduler.checkAndNotify(context, db, nowMillis = now, forceNotify = false)
        assertTrue(sentDuplicate.isEmpty())
        assertEquals(1, shadowNotificationManager.allNotifications.size)

        // Adding a 2nd approaching loan triggers only the 2nd loan on normal check
        db.loanDao().insertLoan(
            LoanEntity(
                memberId = m2,
                loanAmount = 25_000L,
                monthlyInstallment = 5_000L,
                repaymentDurationMonths = 5,
                totalRepaid = 0L,
                loanDate = dateMillis(2026, Calendar.OCTOBER, 21), // Due Nov 21 -> +1 day
                status = LoanStatus.ACTIVE.name
            )
        )
        val sentSecond = LoanDueReminderScheduler.checkAndNotify(context, db, nowMillis = now, forceNotify = false)
        assertEquals(1, sentSecond.size)
        assertEquals("Faisal Iqbal", sentSecond.first().memberName)

        // Manual check (forceNotify = true) sends both alerts + grouped summary notification
        notificationManager.cancelAll()
        val forced = LoanDueReminderScheduler.checkAndNotify(context, db, nowMillis = now, forceNotify = true)
        assertEquals(2, forced.size)
        // 2 individual + 1 summary notification
        assertEquals(3, shadowNotificationManager.allNotifications.size)
        val summaryNotification = shadowNotificationManager.getNotification(LoanNotificationHelper.SUMMARY_NOTIFICATION_ID)
        assertNotNull(summaryNotification)
        val summaryText = summaryNotification!!.extras.getString(Notification.EXTRA_TEXT)!!
        assertTrue(summaryText.contains("installments"))
        assertFalse(summaryText.contains("Qarz-e-Hassana"))

        // Disabling reminders suppresses non-forced check
        LoanDueReminderScheduler.setRemindersEnabled(context, false)
        notificationManager.cancelAll()
        val disabledResult = LoanDueReminderScheduler.checkAndNotify(context, db, nowMillis = now, forceNotify = false)
        assertTrue(disabledResult.isEmpty())
        assertEquals(0, shadowNotificationManager.allNotifications.size)

        // Missing POST_NOTIFICATIONS permission skips gracefully without storing notified keys
        LoanDueReminderScheduler.setRemindersEnabled(context, true)
        LoanDueReminderScheduler.clearNotifiedHistory(context)
        Shadows.shadowOf(application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val noPermResult = LoanDueReminderScheduler.checkAndNotify(context, db, nowMillis = now, forceNotify = true)
        assertTrue(noPermResult.isEmpty())
        assertEquals(0, shadowNotificationManager.allNotifications.size)
        assertTrue(loan1Id > 0L)
    }

    @Test
    fun receiver_schedulesDailyAlarmAndHandlesBootCompleted() {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAlarmManager = Shadows.shadowOf(alarmManager)

        val receiver = LoanDueReminderReceiver()
        receiver.onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))

        val scheduled = shadowAlarmManager.scheduledAlarms.firstOrNull()
        assertNotNull("BOOT_COMPLETED should schedule daily reminder alarm", scheduled)
        assertEquals(AlarmManager.INTERVAL_DAY, scheduled!!.interval)

        val triggerCal = Calendar.getInstance().apply { timeInMillis = scheduled.triggerAtTime }
        assertEquals(9, triggerCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, triggerCal.get(Calendar.MINUTE))

        // Disabling reminders cancels scheduled alarm
        LoanDueReminderScheduler.setRemindersEnabled(context, false)
        assertTrue(shadowAlarmManager.scheduledAlarms.isEmpty())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun viewModel_upcomingLoanAlertsReactivelyUpdatesAndSettingsPersist() = runBlocking {
        val vmStore = ViewModelStore()
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            Shadows.shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
            val viewModel = ViewModelProvider(
                vmStore,
                object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T = AmanahViewModel(application) as T
                }
            )[AmanahViewModel::class.java]
            viewModel.repository.resetAllData()
            viewModel.repository.setOpeningBalances(100_000L, 100_000L)

            val memberId = viewModel.repository.addMember("Kamran Qureshi", "03009999999", null, 1_000L)
            // Disbursed 1 month minus 2 days ago -> due in 2 days (within default leadDays=3)
            val cal = Calendar.getInstance().apply {
                add(Calendar.MONTH, -1)
                add(Calendar.DAY_OF_YEAR, 2)
            }
            viewModel.repository.disburseLoan(
                memberId = memberId,
                loanAmount = 20_000L,
                loanDate = cal.timeInMillis,
                loanReason = "Medical",
                monthlyInstallment = 4_000L,
                durationMonths = 5,
                paymentMethod = PaymentMethod.CASH,
                remarks = null
            )

            val alerts = withTimeout(5_000L) {
                viewModel.upcomingLoanAlerts.first { it.isNotEmpty() }
            }
            assertEquals(1, alerts.size)
            assertEquals("Kamran Qureshi", alerts.first().memberName)
            assertEquals(4_000L, alerts.first().installmentAmount)

            // Lead days change persists
            viewModel.setLoanReminderLeadDays(7)
            assertEquals(7, viewModel.reminderLeadDays.value)
            assertEquals(7, LoanDueReminderScheduler.getLeadDays(context))

            // Toggling off disables reminders and clears active alerts flow
            viewModel.setLoanRemindersEnabled(false)
            assertFalse(viewModel.remindersEnabled.value)
            assertFalse(LoanDueReminderScheduler.isRemindersEnabled(context))
            val clearedAlerts = withTimeout(5_000L) {
                viewModel.upcomingLoanAlerts.first { it.isEmpty() }
            }
            assertTrue(clearedAlerts.isEmpty())

            // Re-enabling restores alerts & manual check works
            viewModel.setLoanRemindersEnabled(true)
            val restoredAlerts = withTimeout(5_000L) {
                viewModel.upcomingLoanAlerts.first { it.isNotEmpty() }
            }
            assertEquals(1, restoredAlerts.size)

            // Seed a notified key and verify clearNotifiedHistory clears history
            LoanDueReminderScheduler.checkAndNotify(
                context,
                AppDatabase.getDatabase(application),
                forceNotify = true
            )
            val prefs = context.getSharedPreferences(LoanDueReminderScheduler.PREFS_NAME, Context.MODE_PRIVATE)
            assertTrue(prefs.getStringSet(LoanDueReminderScheduler.KEY_NOTIFIED_KEYS, emptySet())!!.isNotEmpty())

            viewModel.repository.resetAllData()
            LoanDueReminderScheduler.clearNotifiedHistory(context)
            assertTrue(prefs.getStringSet(LoanDueReminderScheduler.KEY_NOTIFIED_KEYS, emptySet())!!.isEmpty())

            vmStore.clear()
            AppDatabase.resetInstanceForTesting()
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                Thread.sleep(100)
            }
        } finally {
            Dispatchers.resetMain()
        }
    }
}
