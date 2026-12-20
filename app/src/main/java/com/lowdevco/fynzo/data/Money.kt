package com.lowdevco.fynzo.data

import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

private fun digits(currency: String) = Currency.getInstance(currency).defaultFractionDigits.coerceAtLeast(0)

private val amountPattern = Regex("""[+-]?(?:(?:[0-9]+|[0-9]{1,3}(?:,[0-9]{3})+|[0-9]{1,2}(?:,[0-9]{2})+,[0-9]{3})(?:[.][0-9]*)?|[.][0-9]+)""")

/** "12.50" -> 1250 for INR. Null if not a number or has more decimals than the currency allows. */
fun parseAmount(text: String, currency: String): Long? = try {
    text.trim().takeIf { amountPattern.matches(it) }?.let { BigDecimal(it.replace(",", "")) }
        ?.setScale(digits(currency))?.unscaledValue()?.longValueExact()
} catch (e: ArithmeticException) {
    null
} catch (e: NumberFormatException) {
    null
}

/** 1250 -> "12.50", for putting back into a text field. */
fun amountInputText(minor: Long, currency: String): String =
    BigDecimal.valueOf(minor, digits(currency)).toPlainString()

/** 123456 -> "₹1,234.56". Rupees use Indian grouping (₹1,00,000) whatever the phone's language. */
fun formatAmount(minor: Long, currency: String, locale: Locale = if (currency == "INR") Locale("en", "IN") else Locale.getDefault()): String {
    val d = digits(currency)
    return NumberFormat.getCurrencyInstance(locale).apply {
        this.currency = Currency.getInstance(currency)
        minimumFractionDigits = d
        maximumFractionDigits = d
    }.format(BigDecimal.valueOf(minor, d))
}
