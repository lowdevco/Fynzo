package com.lowdevco.fynzo.data

import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

private fun digits(currency: String) = Currency.getInstance(currency).defaultFractionDigits.coerceAtLeast(0)

/** "12.50" -> 1250 for INR. Null if not a number or has more decimals than the currency allows. */
fun parseAmount(text: String, currency: String): Long? = try {
    BigDecimal(text.trim().replace(",", ""))
        .setScale(digits(currency)) // throws if decimals would be lost
        .unscaledValue()
        .longValueExact()
} catch (e: ArithmeticException) {
    null
} catch (e: NumberFormatException) {
    null
}

/** 1250 -> "12.50", for putting back into a text field. */
fun amountInputText(minor: Long, currency: String): String =
    BigDecimal.valueOf(minor, digits(currency)).toPlainString()

/** 123456 -> "₹1,234.56" */
fun formatAmount(minor: Long, currency: String, locale: Locale = Locale.getDefault()): String {
    val d = digits(currency)
    return NumberFormat.getCurrencyInstance(locale).apply {
        this.currency = Currency.getInstance(currency)
        minimumFractionDigits = d
        maximumFractionDigits = d
    }.format(BigDecimal.valueOf(minor, d))
}
