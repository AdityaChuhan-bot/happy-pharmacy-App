package com.example.domain.model

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * Exact integer-paise financial formatting and parsing utilities.
 * Zero floating-point arithmetic is used anywhere in financial paths.
 */
object Money {

    private val HUNDRED = BigDecimal(100)

    /**
     * Parses a user-entered rupee string (e.g. "1237.50", "500", "1,052.5") into exact Long paise.
     * Returns null if blank, invalid, negative (unless allowNegative), or exceeds 2 decimal places.
     */
    fun parseRupeesToPaise(input: String, allowNegative: Boolean = false): Long? {
        val cleaned = input.trim().replace(",", "").replace("₹", "").trim()
        if (cleaned.isEmpty()) return null
        return try {
            val bd = BigDecimal(cleaned)
            if (!allowNegative && bd < BigDecimal.ZERO) return null
            if (bd.scale() > 2) return null
            bd.multiply(HUNDRED).setScale(0, RoundingMode.HALF_UP).longValueExact()
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Parses a percentage string (e.g., "15", "2.5", "12.50") into integer basis points
     * (1% = 100 bps, 2.50% = 250 bps, 15.00% = 1500 bps).
     */
    fun parsePercentToBps(input: String): Int? {
        val cleaned = input.trim().replace("%", "").trim()
        if (cleaned.isEmpty()) return 0
        return try {
            val bd = BigDecimal(cleaned)
            if (bd < BigDecimal.ZERO || bd > HUNDRED) return null
            bd.multiply(HUNDRED).setScale(0, RoundingMode.HALF_UP).intValueExact()
        } catch (_: Exception) {
            null
        }
    }

    /** Formats basis points (250 -> "2.50", 1500 -> "15.00") */
    fun formatBps(bps: Int): String {
        val whole = bps / 100
        val frac = abs(bps % 100)
        return String.format(Locale.US, "%d.%02d", whole, frac)
    }

    /** Formats basis points compactly (250 -> "2.5", 1500 -> "15", 0 -> "0") */
    fun formatBpsCompact(bps: Int): String {
        val whole = bps / 100
        val frac = abs(bps % 100)
        return when {
            frac == 0 -> whole.toString()
            frac % 10 == 0 -> "$whole.${frac / 10}"
            else -> String.format(Locale.US, "%d.%02d", whole, frac)
        }
    }

    /** Formats paise with Indian grouping and ₹ symbol (e.g., 105200 -> "₹1,052.00") */
    fun formatRupees(paise: Long, includeSymbol: Boolean = true, showPlus: Boolean = false): String {
        val isNegative = paise < 0
        val absPaise = abs(paise)
        val rupees = absPaise / 100
        val remPaise = absPaise % 100
        val formattedInt = formatIndianNumber(rupees)
        val sign = when {
            isNegative -> "-"
            showPlus && paise > 0 -> "+"
            else -> ""
        }
        val symbol = if (includeSymbol) "₹" else ""
        return String.format(Locale.US, "%s%s%s.%02d", sign, symbol, formattedInt, remPaise)
    }

    /** Formats plain decimal without comma grouping for tabular invoice columns (e.g. "1237.50") */
    fun formatPlainDecimal(paise: Long): String {
        val isNegative = paise < 0
        val absPaise = abs(paise)
        val rupees = absPaise / 100
        val remPaise = absPaise % 100
        val sign = if (isNegative) "-" else ""
        return String.format(Locale.US, "%s%d.%02d", sign, rupees, remPaise)
    }

    /** Formats integer with Indian numbering grouping (e.g., 1234567 -> "12,34,567") */
    fun formatIndianNumber(value: Long): String {
        val str = abs(value).toString()
        if (str.length <= 3) return str
        val lastThree = str.takeLast(3)
        val rest = str.dropLast(3)
        val groupedRest = rest.reversed().chunked(2).joinToString(",").reversed()
        return "$groupedRest,$lastThree"
    }

    /**
     * Converts an integer-paise amount to Indian currency words matching Happy Pharmacy invoices:
     * Example: 105200L -> "Rs. One Thousand and Fifty Two only"
     */
    fun toIndianRupeesWords(paise: Long): String {
        val absPaise = abs(paise)
        val rupees = absPaise / 100
        val remPaise = (absPaise % 100).toInt()

        if (rupees == 0L && remPaise == 0) {
            return "Rs. Zero only"
        }

        val rupeeWords = if (rupees > 0L) numberToIndianWords(rupees) else ""
        val paiseWords = if (remPaise > 0) "${numberToIndianWords(remPaise.toLong())} Paise" else ""

        return when {
            rupeeWords.isNotEmpty() && paiseWords.isNotEmpty() -> "Rs. $rupeeWords and $paiseWords only"
            rupeeWords.isNotEmpty() -> "Rs. $rupeeWords only"
            else -> "Rs. $paiseWords only"
        }
    }

    private val ONES = arrayOf(
        "", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine",
        "Ten", "Eleven", "Twelve", "Thirteen", "Fourteen", "Fifteen", "Sixteen",
        "Seventeen", "Eighteen", "Nineteen"
    )

    private val TENS = arrayOf(
        "", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety"
    )

    private fun twoDigits(n: Int): String = when {
        n == 0 -> ""
        n < 20 -> ONES[n]
        else -> {
            val t = TENS[n / 10]
            val o = ONES[n % 10]
            if (o.isEmpty()) t else "$t $o"
        }
    }

    private fun numberToIndianWords(number: Long): String {
        if (number == 0L) return "Zero"
        val parts = mutableListOf<String>()
        var remaining = number

        val crores = (remaining / 10_000_000L).toInt()
        remaining %= 10_000_000L
        if (crores > 0) {
            parts.add("${numberToIndianWords(crores.toLong())} Crore")
        }

        val lakhs = (remaining / 100_000L).toInt()
        remaining %= 100_000L
        if (lakhs > 0) {
            parts.add("${twoDigits(lakhs)} Lakh")
        }

        val thousands = (remaining / 1_000L).toInt()
        remaining %= 1_000L
        if (thousands > 0) {
            parts.add("${twoDigits(thousands)} Thousand")
        }

        val hundreds = (remaining / 100L).toInt()
        remaining %= 100L
        if (hundreds > 0) {
            parts.add("${ONES[hundreds]} Hundred")
        }

        val lastTwo = remaining.toInt()
        if (lastTwo > 0) {
            if (parts.isNotEmpty()) {
                parts.add("and ${twoDigits(lastTwo)}")
            } else {
                parts.add(twoDigits(lastTwo))
            }
        }

        return parts.joinToString(" ")
    }

    fun formatDateDdMmYyyy(epochMs: Long): String {
        val sdf = SimpleDateFormat("dd-MM-yyyy", Locale.US)
        return sdf.format(Date(epochMs))
    }

    fun formatDateTimeDisplay(epochMs: Long): String {
        val sdf = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US)
        return sdf.format(Date(epochMs))
    }

    fun formatShortDate(epochMs: Long): String {
        val sdf = SimpleDateFormat("dd MMM", Locale.US)
        return sdf.format(Date(epochMs))
    }
}
