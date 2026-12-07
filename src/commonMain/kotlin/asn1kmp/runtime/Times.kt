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
 * A value of TIME or of a useful time type (X.680 38): its value notation read into the time
 * components that the encodings need, and written back in the canonical form of X.690 11.9.  Years,
 * durations and recurrences are held in a Long.  A port of the TimeValue of the Java runtime.
 *
 * @property basic Date, Time, Date-Time, Interval or Rec-Interval
 * @property start The point of a date or time, or the start point of an interval
 * @property end The end point of an interval
 * @property intervalType SE, D, SD or DE for an interval, else null
 * @property recurrence The digits of the number of recurrences, "" for unlimited, or null if it doesn't recur
 */
class TimeValue(
    val basic: String,
    val start: Point?,
    val end: Point?,
    val duration: Duration?,
    val intervalType: String?,
    val recurrence: String?,
) {

    /**
     * A date (X.680 Table 7).  [year] is the century for the form C.
     *
     * @param form C, Y, YM, YMD, YD, YW or YWD
     */
    data class Date(val form: String, val year: Long, val month: Int, val week: Int, val day: Int)

    /**
     * A time of day.  [minutes] and [seconds] are -1 when absent, [fraction] is the digits after the
     * decimal sign or "", and [difference] the minutes added to UTC for the zone LD.
     *
     * @param zone L, Z or LD
     */
    data class Time(val hours: Int, val minutes: Int, val seconds: Int, val fraction: String, val zone: String,
                    val difference: Int) {
        /** The accuracy, as the Time property has it: H, HM or HMS, then Fn for n digits of fraction */
        fun accuracy(): String =
            (if (minutes < 0) "H" else if (seconds < 0) "HM" else "HMS") + (if (fraction.isEmpty()) "" else "F${fraction.length}")
    }

    /** A date, a time or both */
    data class Point(val date: Date?, val time: Time?) {
        fun basic(): String = if (date == null) "Time" else if (time == null) "Date" else "Date-Time"
    }

    /**
     * A duration: each component of [DURATION_PARTS], or -1 when absent, and the digits of the
     * fraction of the least significant one present, or "".
     */
    class Duration(val parts: LongArray, val fraction: String) {
        /** The index of the least significant component present */
        fun last(): Int = parts.indices.lastOrNull { parts[it] >= 0 } ?: -1
    }

    /** The canonical value notation (X.690 11.9.1), with no quotation marks */
    override fun toString(): String {
        val out = StringBuilder()
        if (recurrence != null) out.append('R').append(recurrence).append('/')
        when (intervalType) {
            "SE" -> {
                write(out, start!!, null)
                out.append('/')
                write(out, end!!, start)
            }
            "D" -> write(out, duration!!)
            "SD" -> {
                write(out, start!!, null)
                out.append('/')
                write(out, duration!!)
            }
            "DE" -> {
                write(out, duration!!)
                out.append('/')
                write(out, end!!, null)
            }
            else -> write(out, start!!, null)
        }
        return out.toString()
    }

    /** The property settings of the value, by property name */
    fun settings(): MutableMap<String, String> {
        val settings = LinkedHashMap<String, String>()
        val point = start ?: end
        if (intervalType == null) {
            settings[BASIC] = point!!.basic()
        } else {
            settings[BASIC] = basic
            settings[INTERVAL_TYPE] = intervalType
            if (point != null) settings[SE_POINT] = point.basic()
        }
        if (point != null) {
            point.date?.let {
                settings[DATE] = it.form
                settings[YEAR] = yearSetting(it)
            }
            point.time?.let {
                settings[TIME] = it.accuracy()
                settings[ZONE] = it.zone
            }
        }
        if (recurrence != null) settings[RECURRENCE] = if (recurrence.isEmpty()) "Unlimited" else "R${recurrence.length}"
        for (p in listOf(start, end)) {
            val midnight = p?.time?.let { midnight(it) } ?: continue
            settings[MIDNIGHT] = midnight
            break
        }
        return settings
    }

    /** Whether the value is in the subtype of SETTINGS with the list (X.680 51.10.5) */
    fun hasSettings(list: String): Boolean {
        val own = settings()
        return settings(list).all { (name, setting) -> own[name].let { it == null || it == setting } }
    }

    companion object {
        const val BASIC = "Basic"
        const val DATE = "Date"
        const val YEAR = "Year"
        const val TIME = "Time"
        const val ZONE = "Local-or-UTC"
        const val INTERVAL_TYPE = "Interval-type"
        const val SE_POINT = "SE-point"
        const val RECURRENCE = "Recurrence"
        const val MIDNIGHT = "Midnight"

        /** The names of the components of a duration, most significant first (X.680 38.4.4.2) */
        val DURATION_PARTS = listOf("years", "months", "weeks", "days", "hours", "minutes", "seconds")
        private const val DESIGNATORS = "YMWDHMS"
        private val DATE_FORMS = listOf("C", "Y", "YM", "YMD", "YD", "YW", "YWD")

        fun point(point: Point): TimeValue = TimeValue(point.basic(), point, null, null, null, null)

        /** Reads a value notation, without its quotation marks, or throws IllegalArgumentException */
        fun parse(text: String): TimeValue = try {
            Reader(text).value()
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("Not a time value: $text")
        } catch (e: IndexOutOfBoundsException) {
            throw IllegalArgumentException("Not a time value: $text")
        }

        /** The canonical form of a value notation (X.690 11.9) */
        fun canonical(text: String): String = parse(text).toString()

        private fun write(out: StringBuilder, point: Point, startPoint: Point?) {
            point.date?.let {
                write(out, it)
                if (point.time != null) out.append('T')
            }
            point.time?.let { write(out, it, startPoint?.time) }
        }

        private fun write(out: StringBuilder, date: Date) {
            val year = date.year
            val magnitude = if (year < 0) -year else year
            if (date.form == "C") {
                out.append(if (year < 0) "-" else if (magnitude >= 100) "+" else "").append(pad(magnitude, 2)).append('C')
                return
            }
            out.append(if (year < 0) "-" else if (year > 9999) "+" else "").append(pad(magnitude, 4))
            when (date.form) {
                "YM" -> out.append('-').append(pad(date.month.toLong(), 2))
                "YMD" -> out.append('-').append(pad(date.month.toLong(), 2)).append('-').append(pad(date.day.toLong(), 2))
                "YD" -> out.append('-').append(pad(date.day.toLong(), 3))
                "YW" -> out.append("-W").append(pad(date.week.toLong(), 2))
                "YWD" -> out.append("-W").append(pad(date.week.toLong(), 2)).append('-').append(date.day)
            }
        }

        // The time difference of an end point that is that of its start is left out (X.690 11.9.1 c)
        private fun write(out: StringBuilder, time: Time, startTime: Time?) {
            out.append(pad(time.hours.toLong(), 2))
            if (time.minutes >= 0) out.append(':').append(pad(time.minutes.toLong(), 2))
            if (time.seconds >= 0) out.append(':').append(pad(time.seconds.toLong(), 2))
            if (time.fraction.isNotEmpty()) out.append('.').append(time.fraction)
            if (time.zone == "Z") {
                out.append('Z')
            } else if (time.zone == "LD" && (startTime == null || startTime.difference != time.difference ||
                    startTime.zone != "LD")) {
                val difference = if (time.difference < 0) -time.difference else time.difference
                out.append(if (time.difference < 0) '-' else '+').append(pad((difference / 60).toLong(), 2))
                if (difference % 60 != 0) out.append(':').append(pad((difference % 60).toLong(), 2))
            }
        }

        // A component that is zero is left out unless it is the least significant (X.690 11.9.1 d)
        private fun write(out: StringBuilder, duration: Duration) {
            out.append('P')
            val last = duration.last()
            var inTime = false
            for (k in DURATION_PARTS.indices) {
                val part = duration.parts[k]
                if (part < 0 || part == 0L && k != last) continue
                if (k >= 4 && !inTime) {
                    out.append('T')
                    inTime = true
                }
                out.append(part)
                if (k == last && duration.fraction.isNotEmpty()) out.append('.').append(duration.fraction)
                out.append(DESIGNATORS[k])
            }
        }

        private fun pad(value: Long, width: Int): String = value.toString().padStart(width, '0')

        private fun yearSetting(date: Date): String {
            val year = date.year
            val digits = (if (year < 0) -year else year).toString().length + if (date.form == "C") 2 else 0
            if (digits > 4) return "L$digits"
            if (year < 0) return "Negative"
            return if (year >= (if (date.form == "C") 15 else 1582)) "Basic" else "Proleptic"
        }

        private fun midnight(time: Time): String? {
            val zero = time.minutes <= 0 && time.seconds <= 0 && time.fraction.all { it == '0' }
            if (!zero) return null
            return if (time.hours == 24) "End" else if (time.hours == 0) "Start" else null
        }

        /** Reads the "PropertySettingsList" of SETTINGS (X.680 51.10.2) */
        fun settings(list: String): Map<String, String> {
            val settings = LinkedHashMap<String, String>()
            for (pair in list.trim().split(Regex("\\s+"))) {
                if (pair.isEmpty()) continue
                val equals = pair.indexOf('=')
                require(equals > 0) { "Not a property setting: $pair" }
                settings[pair.substring(0, equals)] = pair.substring(equals + 1)
            }
            return settings
        }

        /** The row of X.691 Table 2 for the date and year settings, 1 to 14, or 0 if there is none */
        fun dateRow(settings: Map<String, String>): Int {
            val form = settings[DATE] ?: return 0
            val year = settings[YEAR] ?: return 0
            val k = DATE_FORMS.indexOf(form)
            return if (k < 0) 0 else 2 * k + if (year == "Basic") 1 else 2
        }

        /** The row of X.691 Table 2 for the time settings, 15 to 32, or 0 if there is none */
        fun timeRow(settings: Map<String, String>): Int {
            val accuracy = settings[TIME] ?: return 0
            val offset = when (settings[ZONE]) {
                "L" -> 0
                "Z" -> 1
                "LD" -> 2
                else -> return 0
            }
            val fraction = accuracy.indexOf('F')
            val first = when (if (fraction < 0) accuracy else accuracy.substring(0, fraction)) {
                "H" -> 15
                "HM" -> 18
                "HMS" -> 21
                else -> return 0
            }
            return first + (if (fraction < 0) 0 else 9) + offset
        }

        /** The number of digits of the fraction of the Time setting, or 0 */
        fun fractionDigits(settings: Map<String, String>): Int {
            val accuracy = settings[TIME] ?: return 0
            val fraction = accuracy.indexOf('F')
            return if (fraction < 0) 0 else accuracy.substring(fraction + 1).toInt()
        }

        /**
         * The main, date and time rows of X.691 Table 2 for the settings, with 0 for a row that is
         * not needed, or all 0 if no row applies.  For a type ([type]), rows 33, 36, 40, 43, 46, 50
         * and 53 take only the date rows 7 to 10, 13 and 14 (32.1.2); a value has every date row.
         */
        fun rows(settings: Map<String, String>, type: Boolean): IntArray {
            val nothing = intArrayOf(0, 0, 0)
            val basic = settings[BASIC] ?: return nothing
            val date = dateRow(settings)
            val time = timeRow(settings)
            val dateOfDateTime = date > 0 && (!type || date in 7..10 || date >= 13)
            return when (basic) {
                "Date" -> if (date > 0) intArrayOf(date, 0, 0) else nothing
                "Time" -> if (time > 0) intArrayOf(time, 0, 0) else nothing
                "Date-Time" -> if (dateOfDateTime && time > 0) intArrayOf(33, date, time) else nothing
                "Interval", "Rec-Interval" -> {
                    val intervalType = settings[INTERVAL_TYPE] ?: return nothing
                    val base = if (basic == "Interval") 34 else 44
                    if (intervalType == "D") return intArrayOf(base + 3, 0, 0)
                    val first = when (intervalType) {
                        "SE" -> base
                        "SD" -> base + 4
                        "DE" -> base + 7
                        else -> return nothing
                    }
                    when (settings[SE_POINT]) {
                        "Date" -> if (date > 0) intArrayOf(first, date, 0) else nothing
                        "Time" -> if (time > 0) intArrayOf(first + 1, 0, time) else nothing
                        "Date-Time" -> if (dateOfDateTime && time > 0) intArrayOf(first + 2, date, time) else nothing
                        else -> nothing
                    }
                }
                else -> nothing
            }
        }

        /** The Date setting of a date row of X.691 Table 2, 1 to 14 */
        fun dateForm(row: Int): String = DATE_FORMS[(row - 1) / 2]

        /** The accuracy H, HM or HMS of a time row of X.691 Table 2, 15 to 32 */
        fun timeAccuracy(row: Int): String = listOf("H", "HM", "HMS")[(row - 15) / 3 % 3]

        /** Whether the times of a row of X.691 Table 2, 15 to 32, have a fraction */
        fun timeFraction(row: Int): Boolean = row >= 24

        /** The Local-or-UTC setting of a time row of X.691 Table 2, 15 to 32 */
        fun timeZone(row: Int): String = listOf("L", "Z", "LD")[(row - 15) % 3]

        /** The date of a point, which has the form of the date row, or throws IllegalArgumentException */
        fun dateOf(point: Point?, row: Int, type: String): Date {
            val date = point?.date
            require(date != null && date.form == dateForm(row)) { "$type has a date of the form ${dateForm(row)}" }
            return date
        }

        /**
         * The time of a point, which has the accuracy and zone of the time row and [digits] digits of
         * fraction, or throws IllegalArgumentException
         */
        fun timeOf(point: Point?, row: Int, digits: Int, type: String): Time {
            val time = point?.time
            val accuracy = timeAccuracy(row) + if (timeFraction(row)) "F$digits" else ""
            require(time != null && time.accuracy() == accuracy && time.zone == timeZone(row)) {
                "$type has a time of the accuracy $accuracy and the zone ${timeZone(row)}"
            }
            return time
        }

        /** Whether the value is in the range of the two values, as a duration range or a time point range */
        fun inRange(value: TimeValue, lower: TimeValue, upper: TimeValue): Boolean {
            if (lower.intervalType == "D" && lower.recurrence == null) {
                return value.duration != null && value.intervalType == "D" && value.recurrence == null &&
                    durationInRange(value.duration, lower.duration!!, upper.duration!!)
            }
            val low = lower.start
            val point = value.start
            if (low == null || lower.intervalType != null || point == null || value.intervalType != null) return false
            val settings = value.settings()
            val bound = lower.settings()
            settings.remove(MIDNIGHT)
            bound.remove(MIDNIGHT)
            if (settings != bound) return false
            val time = point.time
            if (time != null && time.zone == "LD" && time.difference != low.time!!.difference) return false
            return compare(low, point) <= 0 && compare(point, upper.start!!) <= 0
        }

        // Two points with the same settings
        private fun compare(a: Point, b: Point): Int {
            if (a.date != null) {
                val x = longArrayOf(a.date.year, a.date.month.toLong(), a.date.week.toLong(), a.date.day.toLong())
                val y = longArrayOf(b.date!!.year, b.date.month.toLong(), b.date.week.toLong(), b.date.day.toLong())
                for (k in x.indices) if (x[k] != y[k]) return x[k].compareTo(y[k])
            }
            if (a.time != null) {
                val x = intArrayOf(a.time.hours, a.time.minutes, a.time.seconds)
                val y = intArrayOf(b.time!!.hours, b.time.minutes, b.time.seconds)
                for (k in x.indices) if (x[k] != y[k]) return x[k].compareTo(y[k])
                return a.time.fraction.compareTo(b.time.fraction)
            }
            return 0
        }

        private fun durationInRange(value: Duration, lower: Duration, upper: Duration): Boolean {
            val last = lower.last()
            if (value.last() != last || upper.last() != last || value.fraction.length != lower.fraction.length) return false
            for (k in 0 until last) if (value.parts[k] != lower.parts[k]) return false
            return compare(lower, value, last) <= 0 && compare(value, upper, last) <= 0
        }

        private fun compare(a: Duration, b: Duration, last: Int): Int =
            if (a.parts[last] != b.parts[last]) a.parts[last].compareTo(b.parts[last]) else a.fraction.compareTo(b.fraction)

        /** The value notation without the characters that the universal type of the tag leaves out (X.690 8.26) */
        fun contents(canonical: String, tag: Int): String {
            val removed = removed(tag)
            return canonical.filter { it !in removed }
        }

        /** The value notation of the contents octets of a type of the tag, with the characters put back */
        fun notation(contents: String, tag: Int): String {
            val text = when (tag) {
                31 -> if (contents.length == 8) contents.substring(0, 4) + "-" + contents.substring(4, 6) + "-" +
                    contents.substring(6) else null
                32 -> if (contents.length == 6) contents.substring(0, 2) + ":" + contents.substring(2, 4) + ":" +
                    contents.substring(4) else null
                33 -> if (contents.length == 14) notation(contents.substring(0, 8), 31) + "T" +
                    notation(contents.substring(8), 32) else null
                34 -> "P$contents"
                else -> contents
            } ?: throw IllegalArgumentException("Not a time value: $contents")
            parse(text)
            return text
        }

        private fun removed(tag: Int): String = when (tag) {
            31 -> "-"
            32 -> ":"
            33 -> "-:T"
            34 -> "P"
            else -> ""
        }
    }

    private class Reader(private val text: String) {
        private var i = 0

        fun value(): TimeValue {
            var recurrence: String? = null
            if (peek() == 'R') {
                i++
                recurrence = digits(0)
                expect('/')
            }
            val slash = text.indexOf('/', i)
            var value = if (slash < 0) {
                if (peek() == 'P') TimeValue("Interval", null, null, duration(), "D", null)
                else TimeValue.point(point(null))
            } else if (peek() == 'P') {
                val duration = duration()
                expect('/')
                TimeValue("Interval", null, point(null), duration, "DE", null)
            } else {
                val start = point(null)
                expect('/')
                if (peek() == 'P') TimeValue("Interval", start, null, duration(), "SD", null)
                else TimeValue("Interval", start, point(start), null, "SE", null)
            }
            require(i == text.length)
            if (recurrence != null) {
                require(value.basic == "Interval")
                value = TimeValue("Rec-Interval", value.start, value.end, value.duration, value.intervalType, recurrence)
            }
            val start = value.start
            val end = value.end
            require(start == null || end == null || start.basic() == end.basic())
            return value
        }

        // A point; an end point can leave out the time difference of the start (X.680 Table 7)
        fun point(startPoint: Point?): Point {
            val time = text.length >= i + 2 && isDigit(i) && isDigit(i + 1) &&
                (i + 2 == text.length || text[i + 2] in ":.,Z+-/")
            if (time) return Point(null, time(startPoint))
            val date = date()
            if (peek() == 'T') {
                i++
                return Point(date, time(startPoint))
            }
            return Point(date, null)
        }

        fun date(): Date {
            var sign = 0
            if (peek() == '+' || peek() == '-') {
                sign = if (peek() == '-') -1 else 1
                i++
            }
            val digits = digits(1)
            if (peek() == 'C') {
                i++
                require(if (sign == 0) digits.length == 2 else sign < 0 && digits.length == 2 || digits.length >= 3)
                return Date("C", (if (sign < 0) -1 else 1) * digits.toLong(), 0, 0, 0)
            }
            require(if (sign == 0) digits.length == 4 else sign < 0 && digits.length == 4 || digits.length >= 5)
            val year = (if (sign < 0) -1 else 1) * digits.toLong()
            require(!(sign != 0 && digits.length == 4 && year == 0L))
            if (peek() != '-') return Date("Y", year, 0, 0, 0)
            i++
            if (peek() == 'W') {
                i++
                val week = number(2, 1, 53)
                if (peek() != '-') return Date("YW", year, 0, week, 0)
                i++
                return Date("YWD", year, 0, week, number(1, 1, 7))
            }
            val part = digits(2)
            if (part.length == 3) return Date("YD", year, 0, 0, check(part.toInt(), 1, 366))
            require(part.length == 2)
            val month = check(part.toInt(), 1, 12)
            if (peek() != '-') return Date("YM", year, month, 0, 0)
            i++
            return Date("YMD", year, month, 0, number(2, 1, 31))
        }

        fun time(startPoint: Point?): Time {
            val hours = number(2, 0, 24)
            var minutes = -1
            var seconds = -1
            if (peek() == ':') {
                i++
                minutes = number(2, 0, 59)
                if (peek() == ':') {
                    i++
                    seconds = number(2, 0, 60)
                }
            }
            var fraction = ""
            if (peek() == '.' || peek() == ',') {
                i++
                fraction = digits(1)
            }
            require(!(hours == 24 && (minutes > 0 || seconds > 0 || !fraction.all { it == '0' })))
            var zone = "L"
            var difference = 0
            if (peek() == 'Z') {
                i++
                zone = "Z"
            } else if (peek() == '+' || peek() == '-') {
                val sign = if (peek() == '-') -1 else 1
                i++
                difference = number(2, 0, 15) * 60
                if (peek() == ':') {
                    i++
                    difference += number(2, 0, 59)
                }
                require(difference <= 15 * 60)
                difference *= sign
                zone = "LD"
            } else if (startPoint?.time?.zone == "LD") {
                zone = "LD"
                difference = startPoint.time.difference
            }
            return Time(hours, minutes, seconds, fraction, zone, difference)
        }

        fun duration(): Duration {
            expect('P')
            val parts = LongArray(7) { -1 }
            var fraction = ""
            var inTime = false
            var next = 0
            var any = false
            while (i < text.length && fraction.isEmpty()) {
                if (peek() == 'T') {
                    require(!inTime)
                    inTime = true
                    i++
                    next = maxOf(next, 4)
                    continue
                }
                if (!isDigit(i)) break
                val integral = digits(1)
                require(!(integral.length > 1 && integral[0] == '0'))
                if (peek() == '.' || peek() == ',') {
                    i++
                    fraction = digits(1)
                }
                val designator = text[i++]
                val index = (if (inTime) 4 until 7 else 0 until 4).firstOrNull { DESIGNATORS[it] == designator && it >= next }
                    ?: throw IllegalArgumentException()
                parts[index] = integral.toLong()
                next = index + 1
                any = true
            }
            require(any && !(inTime && parts[4] < 0 && parts[5] < 0 && parts[6] < 0))
            if (parts[2] >= 0) require(parts.indices.none { it != 2 && parts[it] >= 0 })
            return Duration(parts, fraction)
        }

        fun peek(): Char = if (i < text.length) text[i] else '\u0000'

        fun expect(c: Char) {
            require(peek() == c)
            i++
        }

        fun isDigit(at: Int): Boolean = at < text.length && text[at] in '0'..'9'

        fun digits(least: Int): String {
            val from = i
            while (isDigit(i)) i++
            require(i - from >= least)
            return text.substring(from, i)
        }

        fun number(count: Int, min: Int, max: Int): Int {
            val digits = digits(count)
            require(digits.length == count)
            return check(digits.toInt(), min, max)
        }

        fun check(value: Int, min: Int, max: Int): Int {
            require(value in min..max)
            return value
        }
    }
}
