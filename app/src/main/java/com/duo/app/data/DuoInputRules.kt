package com.duo.app.data

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

/** Pure input validation shared by UI and unit tests. */
internal object DuoInputRules {
    private val eventFormatter = DateTimeFormatter
        .ofPattern("uuuu-MM-dd HH:mm")
        .withResolverStyle(ResolverStyle.STRICT)

    fun sanitizeInviteCode(input: String): String =
        input.uppercase().filter { it in 'A'..'F' || it in '0'..'9' }.take(10)

    fun isValidInviteCode(input: String): Boolean =
        input.length == 10 && input.all { it in 'A'..'F' || it in '0'..'9' }

    fun parseAmountMinor(input: String): Long? = runCatching {
        val normalized = input.trim().replace(',', '.')
        if (normalized.isEmpty()) {
            null
        } else {
            BigDecimal(normalized)
                .setScale(2, RoundingMode.HALF_UP)
                .movePointRight(2)
                .longValueExact()
                .takeIf { it > 0L }
        }
    }.getOrNull()

    fun isValidIsoDate(input: String): Boolean =
        runCatching { LocalDate.parse(input) }.isSuccess

    fun parseEventStart(input: String, zoneId: ZoneId = ZoneId.systemDefault()): String? =
        runCatching {
            val localDateTime = LocalDateTime.parse(input, eventFormatter)
            val zonedDateTime = localDateTime.atZone(zoneId)
            // atZone() silently shifts times inside a daylight-saving gap.
            // Reject those values instead of saving a different wall-clock time.
            require(zonedDateTime.toLocalDateTime() == localDateTime)
            zonedDateTime.toInstant().toString()
        }.getOrNull()
}
