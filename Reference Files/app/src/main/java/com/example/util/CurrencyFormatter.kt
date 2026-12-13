package com.example.util

import java.text.NumberFormat
import java.util.Locale

object CurrencyFormatter {
    private val numberFormat = NumberFormat.getNumberInstance(Locale.US).apply {
        maximumFractionDigits = 0
        minimumFractionDigits = 0
    }

    fun formatPkr(amount: Long): String {
        return "Rs. ${numberFormat.format(amount)}"
    }

    fun parsePkr(text: String): Long {
        var s = text.trim()
        if (s.isEmpty()) return 0L

        // Strip common prefixes
        if (s.startsWith("Rs.", ignoreCase = true)) {
            s = s.substring(3).trim()
        } else if (s.startsWith("Rs", ignoreCase = true)) {
            s = s.substring(2).trim()
        } else if (s.startsWith("PKR", ignoreCase = true)) {
            s = s.substring(3).trim()
        }

        // Reject decimals - whole rupees only
        if (s.contains(".")) {
            return 0L
        }

        // Remove thousand separator commas
        val clean = s.replace(",", "").trim()
        if (!clean.matches(Regex("^[0-9]+$"))) {
            return 0L
        }

        return clean.toLongOrNull() ?: 0L
    }

    private val ONES = arrayOf(
        "", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine",
        "Ten", "Eleven", "Twelve", "Thirteen", "Fourteen", "Fifteen", "Sixteen", "Seventeen", "Eighteen", "Nineteen"
    )
    private val TENS = arrayOf(
        "", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety"
    )
    private val SCALES = arrayOf("", "Thousand", "Million", "Billion", "Trillion")

    private fun convertBelowThousand(n: Int): String {
        val parts = mutableListOf<String>()
        val hundreds = n / 100
        val rem = n % 100
        if (hundreds > 0) {
            parts.add("${ONES[hundreds]} Hundred")
        }
        if (rem >= 20) {
            val tenWord = TENS[rem / 10]
            val one = rem % 10
            parts.add(if (one > 0) "$tenWord-${ONES[one]}" else tenWord)
        } else if (rem > 0) {
            parts.add(ONES[rem])
        }
        return parts.joinToString(" ")
    }

    fun amountToEnglishWords(amount: Long): String {
        if (amount <= 0L) return "Zero Rupees Only"
        var remaining = amount
        val chunks = mutableListOf<String>()
        var scaleIndex = 0
        while (remaining > 0L && scaleIndex < SCALES.size) {
            val part = (remaining % 1000L).toInt()
            if (part > 0) {
                val partWords = convertBelowThousand(part)
                val scale = SCALES[scaleIndex]
                chunks.add(0, if (scale.isNotEmpty()) "$partWords $scale" else partWords)
            }
            remaining /= 1000L
            scaleIndex++
        }
        return "${chunks.joinToString(" ")} Rupees Only"
    }
}
