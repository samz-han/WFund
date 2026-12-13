package com.example.util

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object DateUtils {
    private fun createDateFormat() = SimpleDateFormat("dd MMM yyyy", Locale.US)
    private fun createSlashDateFormat() = SimpleDateFormat("dd/MM/yyyy", Locale.US)
    private fun createMonthYearFormat() = SimpleDateFormat("MMMM yyyy", Locale.US)
    private fun createYmFormat() = SimpleDateFormat("yyyy-MM", Locale.US)
    private fun createDateTimeFormat() = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US)

    fun formatDate(timestamp: Long): String {
        return createDateFormat().format(Date(timestamp))
    }

    fun formatSlashDate(timestamp: Long): String {
        return createSlashDateFormat().format(Date(timestamp))
    }

    fun formatDateTime(timestamp: Long): String {
        return createDateTimeFormat().format(Date(timestamp))
    }

    fun getCurrentYearMonth(): String {
        return createYmFormat().format(Date())
    }

    fun toYearMonth(timestamp: Long): String {
        return createYmFormat().format(Date(timestamp))
    }

    fun formatYearMonth(yearMonth: String): String {
        return try {
            val date = createYmFormat().parse(yearMonth) ?: Date()
            createMonthYearFormat().format(date)
        } catch (e: Exception) {
            yearMonth
        }
    }

    fun getPreviousMonth(yearMonth: String): String {
        return try {
            val date = createYmFormat().parse(yearMonth) ?: Date()
            val cal = Calendar.getInstance().apply {
                time = date
                add(Calendar.MONTH, -1)
            }
            createYmFormat().format(cal.time)
        } catch (e: Exception) {
            yearMonth
        }
    }

    fun getNextMonth(yearMonth: String): String {
        return try {
            val date = createYmFormat().parse(yearMonth) ?: Date()
            val cal = Calendar.getInstance().apply {
                time = date
                add(Calendar.MONTH, 1)
            }
            createYmFormat().format(cal.time)
        } catch (e: Exception) {
            yearMonth
        }
    }

    fun calculateExpectedCompletionDate(startDate: Long, durationMonths: Int): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = startDate
            add(Calendar.MONTH, durationMonths)
        }
        return cal.timeInMillis
    }

    /**
     * Returns noon on the 5th day of the month [monthsOffset] months after [baseMillis].
     */
    fun getFifthOfMonthMillis(baseMillis: Long, monthsOffset: Int): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = baseMillis
            add(Calendar.MONTH, monthsOffset)
            set(Calendar.DAY_OF_MONTH, 5)
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    fun getFirstInstallmentDueDateMillis(loanDate: Long): Long =
        getFifthOfMonthMillis(loanDate, 1)

    fun getFinalInstallmentDueDateMillis(loanDate: Long, durationMonths: Int): Long =
        getFifthOfMonthMillis(loanDate, durationMonths.coerceAtLeast(1))

    /**
     * Returns noon on the 5th of the given [yearMonth] (yyyy-MM) as the standard committee due date.
     */
    fun getMonthlyDueDateMillis(yearMonth: String): Long {
        return try {
            val date = createYmFormat().parse(yearMonth) ?: Date()
            val cal = Calendar.getInstance().apply {
                time = date
                set(Calendar.DAY_OF_MONTH, 5)
                set(Calendar.HOUR_OF_DAY, 12)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            cal.timeInMillis
        } catch (_: Exception) {
            System.currentTimeMillis()
        }
    }

    /**
     * Returns true if [yearMonth]'s 5th-of-month deadline (23:59:59.999) has passed and [isPaid] is false.
     */
    fun isContributionOverdue(
        yearMonth: String,
        isPaid: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        if (isPaid) return false
        return try {
            val date = createYmFormat().parse(yearMonth) ?: return false
            val deadlineCal = Calendar.getInstance().apply {
                time = date
                set(Calendar.DAY_OF_MONTH, 5)
                set(Calendar.HOUR_OF_DAY, 23)
                set(Calendar.MINUTE, 59)
                set(Calendar.SECOND, 59)
                set(Calendar.MILLISECOND, 999)
            }
            nowMillis > deadlineCal.timeInMillis
        } catch (_: Exception) {
            false
        }
    }

    fun isMonthAfterJoining(yearMonth: String, joiningDate: Long): Boolean {
        return try {
            val selectedDate = createYmFormat().parse(yearMonth) ?: return true
            val joinCal = Calendar.getInstance().apply {
                timeInMillis = joiningDate
                set(Calendar.DAY_OF_MONTH, 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            // Starts month after joining
            joinCal.add(Calendar.MONTH, 1)
            val firstPayableDate = joinCal.time
            !selectedDate.before(firstPayableDate)
        } catch (e: Exception) {
            true
        }
    }

    fun getMonthsBetween(startYearMonth: String, endYearMonth: String): List<String> {
        val result = mutableListOf<String>()
        var curr = startYearMonth
        var count = 0
        while (curr <= endYearMonth && count < 120) {
            result.add(curr)
            curr = getNextMonth(curr)
            count++
        }
        return result
    }
}
