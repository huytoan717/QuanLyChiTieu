package com.nhom9.quanlychitieu.model

import java.text.Normalizer
import java.util.Locale

/** Extracts a suggested amount in whole Vietnamese đồng for the user to review. */
internal object InputAmountParser {
    private const val currency = "(?:vnd|dong|d|₫)"
    private const val units = "(?:trieu|tr|nghin|ngan|k|$currency)"
    private const val number = "(?:[0-9]{1,3}(?: [0-9]{3})+|[0-9]+(?:[.,][0-9]+)*)"
    private const val numberStart = """(?<![\w./+#\-−])"""
    private const val numberEnd = """(?![\w/\-−]|[.,][0-9])"""
    private val suffixedSpeech = Regex("$numberStart($number) *($units)$numberEnd")
    private val bareSpeech = Regex("$numberStart($number)$numberEnd")
    private val moneyContext = Regex("""\b(?:mua|chi|tra|thanh toan|chuyen|nhan|thu|tien|an|uong|do xang)\b""")
    private val referenceContext = Regex(
        """(?:\b(?:ma|so)(?: (?:hoa don|giao dich|don hang|dien thoai|tai khoan|the))?|\b(?:ngay|thang|nam|luc|am)|[-−+#])\s*[:#]?\s*$"""
    )
    private val wholeVnd = Regex("""[0-9]+|[0-9]{1,3}(?:(?:\.[0-9]{3})+|(?:,[0-9]{3})+|(?: [0-9]{3})+)""")
    private val decimalZeros = Regex("""(.+)[.,]0{1,2}""")
    private val receiptAmount = Regex("^(?:$currency *)?($number)(?: *$currency)?$")
    private val totalLabels = listOf(
        "tong (?:cong(?: thanh toan)?|thanh toan|(?:so )?tien(?: thanh toan| phai tra)?|phai tra)" +
            "|grand total|total due|total amount|amount due|balance due|amount payable",
        "thanh tien|tong|total"
    ).map { labels -> Regex("""^(?:$labels)(?![a-z]) *(?:\($currency\))? *[:=.]? *(.*)$""") }
    private val marks = Regex("\\p{M}+")
    private val horizontalSpace = Regex("[\\p{Zs}\\t]+")

    fun fromSpeech(text: String): Long? {
        val speech = normalize(text).trimEnd('.', '!', '?')
        val explicit = suffixedSpeech.findAll(speech)
            .filterNot { referenceContext.containsMatchIn(speech.substring(0, it.range.first)) }
            .toList()
        if (explicit.isNotEmpty()) {
            val amounts = explicit.map {
                val raw = it.groupValues[1]
                when (it.groupValues[2]) {
                    "trieu", "tr" -> scaled(raw, 6)
                    "nghin", "ngan", "k" -> scaled(raw, 3)
                    else -> parseWholeVnd(raw)
                }
            }
            return amounts.distinct().singleOrNull()
        }
        parseWholeVnd(speech)?.let { return it }
        if (!moneyContext.containsMatchIn(speech)) return null
        val trailing = bareSpeech.findAll(speech).singleOrNull() ?: return null
        if (trailing.range.last != speech.lastIndex ||
            referenceContext.containsMatchIn(speech.substring(0, trailing.range.first))
        ) return null
        return parseWholeVnd(trailing.value)
    }

    fun fromReceipt(text: String): Long? {
        val lines = text.lineSequence().map(::normalize).filter(String::isNotBlank).toList()
        for (label in totalLabels) {
            val amounts = lines.mapIndexedNotNull { index, line ->
                val value = label.matchEntire(line)?.groupValues?.get(1) ?: return@mapIndexedNotNull null
                val amountLine = value.ifEmpty { lines.getOrNull(index + 1).orEmpty() }
                receiptAmount.matchEntire(amountLine)?.groupValues?.get(1)?.let(::parseWholeVnd)
            }.distinct()
            if (amounts.isNotEmpty()) return amounts.singleOrNull()
        }
        return null
    }

    private fun scaled(raw: String, decimalPlaces: Int): Long? {
        val value = raw.replace(',', '.').replace(" ", "").toBigDecimalOrNull() ?: return null
        return runCatching { value.movePointRight(decimalPlaces).longValueExact() }
            .getOrNull()?.takeIf { it > 0 }
    }

    private fun parseWholeVnd(raw: String): Long? {
        val integer = when {
            wholeVnd.matches(raw) -> raw
            else -> decimalZeros.matchEntire(raw)?.groupValues?.get(1)
                ?.takeIf(wholeVnd::matches) ?: return null
        }
        return VndAmount.parse(integer.replace(',', '.').replace(' ', '.'))
    }

    private fun normalize(text: String): String =
        Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(marks, "").replace('đ', 'd').replace(horizontalSpace, " ").trim()
}
