/*
 * SPDX-License-Identifier: Apache-2.0 WITH LLVM-exception
 *
 * Copyright 2026 Neaera Consulting LLC
 *
 * Licensed under the Apache License, Version 2.0 (the "License") with the LLVM Exceptions; you may
 * not use this file except in compliance with them.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * and the exceptions are in the LICENSE file of this runtime and at
 * https://spdx.org/licenses/LLVM-exception.html.
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the License is
 * distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied.  See the License for the specific language governing permissions and limitations under the
 * License.
 */

package asn1kmp.runtime

/**
 * TIME and the useful time types in PER (X.691 32), UNALIGNED or ALIGNED: the types of Table 2,
 * written field by field, which is how PER would write those types, and MIXED-ENCODING (32.11).
 * The rows are those of Table 2, 1 to 53.
 */
internal class TimePer(private val aligned: Boolean) {

    // The value with the rows that a type has for every value, or with [main] 0 those of its own (32.11)
    fun append(bits: BitBuffer, text: String, main: Int, date: Int, time: Int, digits: Int, type: String) {
        val value = TimeValue.parse(text)
        val own = TimeValue.rows(value.settings(), false)
        if (main == 0) {
            require(own[0] > 0) { "$type has no row of X.691 Table 2 for $text" }
            int(bits, own[0] - 1L, 0, 52)
            row(bits, value, own[0], -1, -1, 0, type)
            return
        }
        require(own.contentEquals(intArrayOf(main, date, time))) { "$type can't be $text, which has other settings" }
        row(bits, value, main, date, time, digits, type)
    }

    fun consume(bits: BitBuffer, main: Int, date: Int, time: Int, digits: Int, type: String): String {
        if (main != 0) return consumeRow(bits, main, date, time, digits, type).toString()
        val row = consumeInt(bits, 0, 52).toInt() + 1
        return consumeRow(bits, row, -1, -1, 0, type).toString()
    }

    // The type of a main row.  [date] and [time] are -1 in MIXED-ENCODING, where DATE-TYPE and
    // TIME-TYPE say them, as FRACTIONAL-TIME and TIME-TYPE say the digits of a fraction
    private fun row(bits: BitBuffer, value: TimeValue, main: Int, date: Int, time: Int, digits: Int, type: String) {
        val mixed = date < 0
        val start = value.start
        when (main) {
            in 1..14 -> date(bits, TimeValue.dateOf(start, main, type), main)
            in 15..32 -> {
                val n = if (!mixed) digits else start?.time?.fraction?.length ?: 0
                if (mixed && main >= 24) semi(bits, n.toLong(), 1)
                time(bits, TimeValue.timeOf(start, main, n, type), main)
            }
            33 -> point(bits, start!!, 2, date, time, mixed, digits, type)
            37 -> duration(bits, value.duration!!)
            in 44..53 -> {
                val recurrence = value.recurrence!!
                bits.append(recurrence.isNotEmpty())
                if (recurrence.isNotEmpty()) big(bits, BigInt.parse(recurrence))
                interval(bits, value, main - 10, date, time, mixed, digits, type)
            }
            else -> interval(bits, value, main, date, time, mixed, digits, type)
        }
    }

    private fun interval(bits: BitBuffer, value: TimeValue, main: Int, date: Int, time: Int, mixed: Boolean, digits: Int,
                         type: String) {
        when (main) {
            in 34..36 -> {
                point(bits, value.start!!, main - 34, date, time, mixed, digits, type)
                point(bits, value.end!!, main - 34, date, time, mixed, digits, type)
            }
            37 -> duration(bits, value.duration!!)
            in 38..40 -> {
                point(bits, value.start!!, main - 38, date, time, mixed, digits, type)
                duration(bits, value.duration!!)
            }
            else -> {
                duration(bits, value.duration!!)
                point(bits, value.end!!, main - 41, date, time, mixed, digits, type)
            }
        }
    }

    // A date (0), time (1) or date and time (2): in MIXED-ENCODING as DATE-TYPE and TIME-TYPE (32.11.7, 32.11.8)
    private fun point(bits: BitBuffer, point: TimeValue.Point, kind: Int, date: Int, time: Int, mixed: Boolean, digits: Int,
                      type: String) {
        if (kind != 1) {
            val row = if (mixed) TimeValue.dateRow(TimeValue.point(point).settings()) else date
            if (mixed) int(bits, row - 1L, 0, 13)
            date(bits, TimeValue.dateOf(point, row, type), row)
        }
        if (kind != 0) {
            val t = point.time
            val row = if (mixed) TimeValue.timeRow(TimeValue.point(point).settings()) else time
            val n = if (mixed) t?.fraction?.length ?: 0 else digits
            if (mixed) {
                bits.append(row >= 24)
                if (row >= 24) semi(bits, n.toLong(), 1)
                int(bits, row - 15L, 0, 17)
            }
            time(bits, TimeValue.timeOf(point, row, n, type), row)
        }
    }

    private fun consumeRow(bits: BitBuffer, main: Int, date: Int, time: Int, digits: Int, type: String): TimeValue {
        val mixed = date < 0
        return when (main) {
            in 1..14 -> TimeValue.point(TimeValue.Point(consumeDate(bits, main), null))
            in 15..32 -> {
                val n = if (main < 24) 0 else if (mixed) consumeSemi(bits, 1).toInt() else digits
                TimeValue.point(TimeValue.Point(null, consumeTime(bits, main, n, type)))
            }
            33 -> TimeValue.point(consumePoint(bits, 2, date, time, digits, type))
            37 -> TimeValue("Interval", null, null, consumeDuration(bits, type), "D", null)
            in 44..53 -> {
                val recurrence = if (bits.consumeBit()) consumeBig(bits).toString() else ""
                val interval = consumeInterval(bits, main - 10, date, time, digits, type)
                TimeValue("Rec-Interval", interval.start, interval.end, interval.duration, interval.intervalType, recurrence)
            }
            else -> consumeInterval(bits, main, date, time, digits, type)
        }
    }

    private fun consumeInterval(bits: BitBuffer, main: Int, date: Int, time: Int, digits: Int, type: String): TimeValue =
        when (main) {
            in 34..36 -> {
                val start = consumePoint(bits, main - 34, date, time, digits, type)
                TimeValue("Interval", start, consumePoint(bits, main - 34, date, time, digits, type), null, "SE", null)
            }
            37 -> TimeValue("Interval", null, null, consumeDuration(bits, type), "D", null)
            in 38..40 -> {
                val start = consumePoint(bits, main - 38, date, time, digits, type)
                TimeValue("Interval", start, null, consumeDuration(bits, type), "SD", null)
            }
            else -> {
                val duration = consumeDuration(bits, type)
                TimeValue("Interval", null, consumePoint(bits, main - 41, date, time, digits, type), duration, "DE", null)
            }
        }

    private fun consumePoint(bits: BitBuffer, kind: Int, date: Int, time: Int, digits: Int, type: String): TimeValue.Point {
        val mixed = date < 0
        val d = if (kind == 1) null else consumeDate(bits, if (mixed) consumeInt(bits, 0, 13).toInt() + 1 else date)
        val t = if (kind == 0) null else {
            if (mixed) {
                val fraction = bits.consumeBit()
                val n = if (fraction) consumeSemi(bits, 1).toInt() else 0
                val row = consumeInt(bits, 0, 17).toInt() + 15
                require((row >= 24) == fraction) { "$type has a TIME-TYPE whose number-of-digits doesn't fit its row" }
                consumeTime(bits, row, n, type)
            } else {
                consumeTime(bits, time, digits, type)
            }
        }
        return TimeValue.Point(d, t)
    }

    // The date types of 32.2: CENTURY, YEAR and the ANY- forms, with the month, day or week
    private fun date(bits: BitBuffer, date: TimeValue.Date, row: Int) {
        val basic = row % 2 == 1
        if (date.form == "C") {
            if (basic) int(bits, date.year, 0, 99) else unconstrained(bits, date.year)
            return
        }
        if (basic) year(bits, date.year) else unconstrained(bits, date.year)
        when (date.form) {
            "YM" -> int(bits, date.month.toLong(), 1, 12)
            "YMD" -> {
                int(bits, date.month.toLong(), 1, 12)
                int(bits, date.day.toLong(), 1, 31)
            }
            "YD" -> int(bits, date.day.toLong(), 1, 366)
            "YW" -> int(bits, date.week.toLong(), 1, 53)
            "YWD" -> {
                int(bits, date.week.toLong(), 1, 53)
                int(bits, date.day.toLong(), 1, 7)
            }
        }
    }

    private fun consumeDate(bits: BitBuffer, row: Int): TimeValue.Date {
        val form = TimeValue.dateForm(row)
        val basic = row % 2 == 1
        if (form == "C") return TimeValue.Date("C", if (basic) consumeInt(bits, 0, 99) else consumeUnconstrained(bits), 0, 0, 0)
        val year = if (basic) consumeYear(bits) else consumeUnconstrained(bits)
        return when (form) {
            "YM" -> TimeValue.Date(form, year, consumeInt(bits, 1, 12).toInt(), 0, 0)
            "YMD" -> {
                val month = consumeInt(bits, 1, 12).toInt()
                TimeValue.Date(form, year, month, 0, consumeInt(bits, 1, 31).toInt())
            }
            "YD" -> TimeValue.Date(form, year, 0, 0, consumeInt(bits, 1, 366).toInt())
            "YW" -> TimeValue.Date(form, year, 0, consumeInt(bits, 1, 53).toInt(), 0)
            "YWD" -> {
                val week = consumeInt(bits, 1, 53).toInt()
                TimeValue.Date(form, year, 0, week, consumeInt(bits, 1, 7).toInt())
            }
            else -> TimeValue.Date(form, year, 0, 0, 0)
        }
    }

    // YEAR-ENCODING (32.2.3)
    private fun year(bits: BitBuffer, year: Long) {
        val choice = YEARS.indexOfFirst { year in it }.let { if (it < 0) 3 else it }
        int(bits, choice.toLong(), 0, 3)
        if (choice == 3) unconstrained(bits, year) else int(bits, year, YEARS[choice].first, YEARS[choice].last)
    }

    private fun consumeYear(bits: BitBuffer): Long {
        val choice = consumeInt(bits, 0, 3).toInt()
        return if (choice == 3) consumeUnconstrained(bits) else consumeInt(bits, YEARS[choice].first, YEARS[choice].last)
    }

    // The time types of 32.3: hours, minutes, seconds, the fraction, then TIME-DIFFERENCE
    private fun time(bits: BitBuffer, time: TimeValue.Time, row: Int) {
        int(bits, time.hours.toLong(), 0, 24)
        if (time.minutes >= 0) int(bits, time.minutes.toLong(), 0, 59)
        if (time.seconds >= 0) int(bits, time.seconds.toLong(), 0, 60)
        if (row >= 24) fraction(bits, BigInt.parse(time.fraction))
        if (time.zone == "LD") {
            val minutes = if (time.difference < 0) -time.difference else time.difference
            bits.append(minutes % 60 != 0)
            bits.append(time.difference < 0)
            int(bits, minutes / 60L, 0, 15)
            if (minutes % 60 != 0) int(bits, minutes % 60L, 1, 59)
        }
    }

    private fun consumeTime(bits: BitBuffer, row: Int, digits: Int, type: String): TimeValue.Time {
        val accuracy = TimeValue.timeAccuracy(row)
        val hours = consumeInt(bits, 0, 24).toInt()
        val minutes = if (accuracy != "H") consumeInt(bits, 0, 59).toInt() else -1
        val seconds = if (accuracy == "HMS") consumeInt(bits, 0, 60).toInt() else -1
        var fraction = ""
        if (row >= 24) {
            fraction = consumeFraction(bits).toString().padStart(digits, '0')
            require(fraction.length == digits) { "$type has a fraction of more than $digits digits" }
        }
        val zone = TimeValue.timeZone(row)
        var difference = 0
        if (zone == "LD") {
            val withMinutes = bits.consumeBit()
            val negative = bits.consumeBit()
            difference = consumeInt(bits, 0, 15).toInt() * 60 + if (withMinutes) consumeInt(bits, 1, 59).toInt() else 0
            require(difference <= 900) { "$type has a time difference of more than 15 hours" }
            if (negative) difference = -difference
        }
        return TimeValue.Time(hours, minutes, seconds, fraction, zone, difference)
    }

    // DURATION-INTERVAL-ENCODING (32.6): a component that is zero is sent only if it is the least significant
    private fun duration(bits: BitBuffer, duration: TimeValue.Duration) {
        val last = duration.last()
        val sent = BooleanArray(7) { duration.parts[it] > 0 || it == last && duration.parts[it] == 0L }
        sent.forEach { bits.append(it) }
        bits.append(duration.fraction.isNotEmpty())
        for (k in 0 until 7) {
            if (sent[k]) int(bits, duration.parts[k], 0, PART_ROOTS[k], true)
        }
        if (duration.fraction.isNotEmpty()) {
            int(bits, duration.fraction.length.toLong(), 1, 3, true)
            fraction(bits, BigInt.parse(duration.fraction))
        }
    }

    private fun consumeDuration(bits: BitBuffer, type: String): TimeValue.Duration {
        val present = BooleanArray(8) { bits.consumeBit() }
        val parts = LongArray(7) { if (present[it]) consumeInt(bits, 0, PART_ROOTS[it], true) else -1L }
        var fraction = ""
        if (present[7]) {
            val digits = consumeInt(bits, 1, 3, true)
            require(digits in 1..1000) { "$type has a fraction of $digits digits" }
            fraction = consumeFraction(bits).toString().padStart(digits.toInt(), '0')
            require(fraction.length.toLong() == digits) { "$type has a fraction of more than $digits digits" }
        }
        require(parts.any { it >= 0 } && (parts[2] < 0 || parts.indices.all { it == 2 || parts[it] < 0 })) {
            "$type isn't a duration"
        }
        return TimeValue.Duration(parts, fraction)
    }

    // INTEGER (0..999, ..., 1000..MAX)
    private fun fraction(bits: BitBuffer, value: BigInt) {
        val small = value.toLongOrNull()?.takeIf { it in 0..999 }
        bits.append(small == null)
        if (small != null) int(bits, small, 0, 999) else big(bits, value)
    }

    private fun consumeFraction(bits: BitBuffer): BigInt =
        if (bits.consumeBit()) consumeBig(bits) else BigInt.of(consumeInt(bits, 0, 999))

    private fun int(bits: BitBuffer, number: Long, min: Long, max: Long, extensible: Boolean = false) =
        if (aligned) AperRuntime.appendInteger(bits, number, Bounds(min, max, extensible), "time")
        else UperRuntime.appendInteger(bits, number, Bounds(min, max, extensible), "time")

    private fun consumeInt(bits: BitBuffer, min: Long, max: Long, extensible: Boolean = false): Long =
        if (aligned) AperRuntime.consumeInteger(bits, Bounds(min, max, extensible))
        else UperRuntime.consumeInteger(bits, Bounds(min, max, extensible))

    private fun unconstrained(bits: BitBuffer, number: Long) =
        if (aligned) AperRuntime.appendUnconstrainedWholeNumber(bits, number) else UperRuntime.appendUnconstrainedWholeNumber(bits, number)

    private fun consumeUnconstrained(bits: BitBuffer): Long =
        if (aligned) AperRuntime.consumeUnconstrainedWholeNumber(bits) else UperRuntime.consumeUnconstrainedWholeNumber(bits)

    private fun semi(bits: BitBuffer, number: Long, min: Long) =
        if (aligned) AperRuntime.appendSemiConstrainedWholeNumber(bits, number, min)
        else UperRuntime.appendSemiConstrainedWholeNumber(bits, number, min)

    private fun consumeSemi(bits: BitBuffer, min: Long): Long =
        if (aligned) AperRuntime.consumeSemiConstrainedWholeNumber(bits, min)
        else UperRuntime.consumeSemiConstrainedWholeNumber(bits, min)

    private fun big(bits: BitBuffer, number: BigInt) =
        if (aligned) AperRuntime.appendBigInteger(bits, number, null, "time")
        else UperRuntime.appendBigInteger(bits, number, null, "time")

    private fun consumeBig(bits: BitBuffer): BigInt =
        if (aligned) AperRuntime.consumeBigInteger(bits, null) else UperRuntime.consumeBigInteger(bits, null)

    private companion object {
        // The alternatives immediate, near-future and near-past of YEAR-ENCODING
        val YEARS = listOf(2005L..2020L, 2021L..2276L, 1749L..2004L)

        // The upper bounds of the roots of the components of DURATION-INTERVAL-ENCODING
        val PART_ROOTS = longArrayOf(31, 15, 63, 31, 31, 63, 63)
    }
}
