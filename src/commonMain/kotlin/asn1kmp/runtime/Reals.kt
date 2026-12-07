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
 * A value of REAL (X.680 21.3).  0, -0, the special values and the base 2 values are the binary64
 * of IEEE 754 that is the value; a base 10 value is held exactly, as the digits of its mantissa and
 * its exponent of ten, since the values of base 2 and of base 10 are distinct abstract values: 0.1
 * of base 10 isn't the binary64 nearest it, and 0.5 of base 10 isn't 0.5 of base 2.
 */
class Asn1Real private constructor(
    /** The value, or the binary64 nearest a base 10 value, for its order among the values (X.680 51.4.2) */
    val double: Double,
    /** Of a base 10 value, the mantissa with no 0 at either end, with a minus if it is negative; else null */
    val mantissa: String?,
    /** Of a base 10 value, the exponent of ten that the mantissa is multiplied by */
    val exponent: Int
) {

    val isBase10: Boolean get() = mantissa != null

    override fun equals(other: Any?): Boolean = other is Asn1Real && mantissa == other.mantissa &&
        if (mantissa != null) exponent == other.exponent else Reals.same(double, other.double)

    override fun hashCode(): Int = mantissa?.let { it.hashCode() * 31 + exponent }
        ?: if (double.isNaN()) 0 else double.toRawBits().hashCode()

    override fun toString(): String = Reals.notation(this)

    companion object {
        /** A base 2 value, 0, -0 or a special value. */
        fun of(value: Double): Asn1Real = Asn1Real(value, null, 0)

        /** The base 10 value mantissa x 10^exponent, or 0 for a mantissa of 0. */
        fun base10(mantissa: Long, exponent: Int): Asn1Real = base10("${mantissa}E$exponent")

        /**
         * The base 10 value of a realnumber with or without a minus (X.680 12.9 and 21.8), a JSON
         * number or a number of ISO 6093, eg 0.1, -12.75, 6.02E23 or 125.E-2; 0 or -0 for a zero.
         */
        fun base10(text: String): Asn1Real {
            val match = NUMBER.matchEntire(text.trim()) ?: throw IllegalArgumentException("$text isn't a number")
            val (sign, whole, _, fraction, _, power) = match.destructured
            require(whole.isNotEmpty() || fraction.isNotEmpty()) { "$text has no digits" }
            val all = (whole + fraction).trimStart('0')
            val negative = sign == "-"
            if (all.isEmpty()) return of(if (negative) -0.0 else 0.0)
            val digits = all.trimEnd('0')
            val exponent = (power.removePrefix("+").toLongOrNull() ?: if (power.isEmpty()) 0L else Long.MAX_VALUE) -
                fraction.length + (all.length - digits.length)
            require(exponent in Int.MIN_VALUE..Int.MAX_VALUE) { "The exponent of $text is past what a REAL of base 10 holds" }
            val mantissa = (if (negative) "-" else "") + digits
            return Asn1Real("${mantissa}E$exponent".toDouble(), mantissa, exponent.toInt())
        }

        private val NUMBER = Regex("^([+-]?)([0-9]*)([.,]([0-9]*))?([eE]([+-]?[0-9]+))?$")
    }
}

/**
 * The values of REAL (X.680 clause 21) and their encodings: the contents octets of X.690 8.5,
 * which BER, PER and OER have, and the text of JER and XER.  A base 2 value is written as DER
 * writes it (X.690 11.3.1), and a base 10 value in the NR3 form (11.3.2); a value of base 8 or 16
 * that is read is the nearest binary64, and one of base 10 is held exactly (Asn1Real).  A finite value
 * of base 2, 8 or 16 past the largest binary64, or one that isn't 0 and is nearer to 0 than the
 * smallest, is refused, not read as an infinity or a zero, which are other values.
 */
object Reals {

    private const val PLUS_INFINITY = 0x40
    private const val MINUS_INFINITY = 0x41
    private const val NOT_A_NUMBER = 0x42
    private const val MINUS_ZERO = 0x43
    private const val NR3 = 0x03

    /**
     * The contents octets of DER (X.690 11.3): for a base 10 value the NR3 form with no 0 at either
     * end of the mantissa, eg 125.E-2 (11.3.2), else as octets(Double) writes it.
     */
    fun octets(value: Asn1Real): ByteArray {
        val mantissa = value.mantissa ?: return octets(value.double)
        val text = "$mantissa.E" + (if (value.exponent == 0) "+0" else value.exponent.toString())
        return byteArrayOf(NR3.toByte()) + text.encodeToByteArray()
    }

    /** The contents octets of DER (X.690 11.3): base 2, a scaling factor of 0 and an odd mantissa. */
    fun octets(value: Double): ByteArray {
        when {
            value.isNaN() -> return byteArrayOf(NOT_A_NUMBER.toByte())
            value == Double.POSITIVE_INFINITY -> return byteArrayOf(PLUS_INFINITY.toByte())
            value == Double.NEGATIVE_INFINITY -> return byteArrayOf(MINUS_INFINITY.toByte())
            value == 0.0 -> return if (value.toRawBits() < 0) byteArrayOf(MINUS_ZERO.toByte()) else ByteArray(0)
        }
        val bits = value.toRawBits()
        val biased = ((bits ushr 52) and 0x7FF).toInt()
        val fraction = bits and 0xFFFFFFFFFFFFFL
        var mantissa = if (biased == 0) fraction else fraction or (1L shl 52)
        var exponent = if (biased == 0) -1074 else biased - 1075
        val zeros = mantissa.countTrailingZeroBits()
        mantissa = mantissa ushr zeros
        exponent += zeros
        val exponentOctets = if (exponent in -128..127) 1 else 2
        val mantissaOctets = (64 - mantissa.countLeadingZeroBits() + 7) / 8
        val octets = ByteArray(1 + exponentOctets + mantissaOctets)
        octets[0] = (0x80 or (if (bits < 0) 0x40 else 0) or (exponentOctets - 1)).toByte()
        for (i in 0 until exponentOctets) {
            octets[1 + i] = (exponent shr (8 * (exponentOctets - 1 - i))).toByte()
        }
        for (i in 0 until mantissaOctets) {
            octets[1 + exponentOctets + i] = (mantissa ushr (8 * (mantissaOctets - 1 - i))).toByte()
        }
        return octets
    }

    /**
     * The value of contents octets in any form of X.690 8.5: binary of base 2, 8 or 16 with a
     * scaling factor, decimal of ISO 6093, or a special value.
     *
     * @param strict Whether they have to be in the form of DER and CER (X.690 11.3)
     */
    fun value(octets: ByteArray, strict: Boolean = false): Asn1Real {
        if (octets.isEmpty()) return Asn1Real.of(0.0)
        val first = octets[0].toInt() and 0xFF
        if (first and 0x80 != 0) return Asn1Real.of(binary(octets, first, strict))
        if (first and 0x40 != 0) {
            require(octets.size == 1) { "A special value of REAL has one octet of contents, not ${octets.size}" }
            return Asn1Real.of(when (first) {
                PLUS_INFINITY -> Double.POSITIVE_INFINITY
                MINUS_INFINITY -> Double.NEGATIVE_INFINITY
                NOT_A_NUMBER -> Double.NaN
                MINUS_ZERO -> -0.0
                else -> throw IllegalArgumentException("The special value ${hex(first)} of REAL is reserved (X.690 8.5.9)")
            })
        }
        return decimal(octets, first, strict)
    }

    // X.690 8.5.7: M = S x N x 2^F, and the value M x B^E
    private fun binary(octets: ByteArray, first: Int, strict: Boolean): Double {
        val negative = first and 0x40 != 0
        val shift = when ((first ushr 4) and 3) {
            0 -> 1
            1 -> 3
            2 -> 4
            else -> throw IllegalArgumentException("The base of a REAL is reserved (X.690 8.5.7.2)")
        }
        val scale = (first ushr 2) and 3
        var at = 1
        val exponentOctets = when (first and 3) {
            0 -> 1
            1 -> 2
            2 -> 3
            else -> {
                require(octets.size > 1) { "A REAL ends before the length of its exponent" }
                at = 2
                (octets[1].toInt() and 0xFF).also { require(it >= 1) { "The exponent of a REAL has no octets (X.690 8.5.7.4)" } }
            }
        }
        require(octets.size >= at + exponentOctets + 1) { "A REAL ends before its mantissa" }
        if (exponentOctets > 1) {
            val nine = ((octets[at].toInt() and 0xFF) shl 1) or ((octets[at + 1].toInt() and 0x80) ushr 7)
            require(!strict || first and 3 != 3 || (nine != 0 && nine != 0x1FF)) {
                "The exponent of a REAL is in more octets than it needs (X.690 8.5.7.4)"
            }
        }
        // An exponent past what a Long holds makes the value 0 or an infinity, as one past MAX_EXPONENT does
        var exponent = if (octets[at] < 0) -1L else 0L
        for (i in at until at + exponentOctets) {
            if (exponent > MAX_EXPONENT || exponent < -MAX_EXPONENT) continue
            exponent = (exponent shl 8) or (octets[i].toLong() and 0xFF)
        }
        at += exponentOctets
        while (at < octets.size - 1 && octets[at].toInt() == 0) at++
        // The first 62 bits of N, and a bit for whether any after them is set
        val bitsOfN = (octets.size - at) * 8 - (octets[at].toInt() and 0xFF).countLeadingZeroBits() + 24
        var n = 0L
        var sticky = false
        var taken = 0
        for (i in at until octets.size) {
            for (bit in 7 downTo 0) {
                val set = (octets[i].toInt() ushr bit) and 1
                if (taken == 0 && set == 0) continue
                if (taken < 62) {
                    n = (n shl 1) or set.toLong()
                    taken++
                } else if (set != 0) {
                    sticky = true
                }
            }
        }
        val dropped = maxOf(0, bitsOfN - 62)
        if (dropped > 0) n = (n shl 1) or (if (sticky) 1L else 0L)
        val power = scale.toLong() + shift * exponent.coerceIn(-MAX_EXPONENT, MAX_EXPONENT) + maxOf(0, dropped - 1)
        val magnitude = scaled(n, power)
        inRange(magnitude, n != 0L)
        if (strict) {
            val value = if (negative) -magnitude else magnitude
            require(octets.contentEquals(octets(value))) { "A REAL isn't in the form of DER (X.690 11.3.1)" }
        }
        return if (negative) -magnitude else magnitude
    }

    // The nearest binary64 to n x 2^power, rounded once, to even on a tie
    private fun scaled(number: Long, power: Long): Double {
        if (number == 0L) return 0.0
        val length = 64 - number.countLeadingZeroBits()
        val top = length - 1 + power
        if (top > 1023) return Double.POSITIVE_INFINITY
        val keep = if (top >= -1022) 53L else 53L + (top + 1022)
        if (keep < 0) return 0.0
        var rounded = number
        var exponent = power
        val drop = length - keep
        if (drop > 0) {
            val d = drop.toInt()
            rounded = number ushr d
            val remainder = number and ((1L shl d) - 1)
            val half = 1L shl (d - 1)
            if (remainder > half || (remainder == half && (rounded and 1L) == 1L)) rounded++
            exponent += d
        }
        return times(rounded.toDouble(), exponent)
    }

    // x x 2^power, which is exact when the result is a binary64: x has at most 53 bits
    private fun times(x: Double, power: Long): Double {
        var result = x
        var left = power
        while (left > 1000) {
            result *= powerOfTwo(1000)
            left -= 1000
            if (result.isInfinite()) return result
        }
        // Down to the smallest normal number first, so that only the last step can be subnormal
        while (left < -1000) {
            result *= powerOfTwo(-1000)
            left += 1000
            if (result == 0.0) return result
        }
        return result * powerOfTwo(left.toInt())
    }

    private fun powerOfTwo(power: Int): Double = Double.fromBits((power + 1023).toLong() shl 52)

    // X.690 8.5.8: the NR1, NR2 or NR3 form of ISO 6093, a value of base 10, or 0 or -0
    private fun decimal(octets: ByteArray, first: Int, strict: Boolean): Asn1Real {
        val form = first and 0x3F
        require(form in 1..3) { "The decimal form ${hex(first)} of REAL is reserved (X.690 8.5.8)" }
        val text = CharArray(octets.size - 1) { (octets[it + 1].toInt() and 0xFF).toChar() }.concatToString()
        val match = ISO_6093.matchEntire(text) ?: throw IllegalArgumentException("A REAL isn't a number of ISO 6093: $text")
        val (_, whole, _, fraction, _, _) = match.destructured
        require(whole.isNotEmpty() || fraction.isNotEmpty()) { "A REAL has no digits: $text" }
        if (strict) {
            require(form == 3 && CANONICAL_NR3.matches(text)) {
                "A REAL of base 10 isn't in the NR3 form of DER (X.690 11.3.2): $text"
            }
        }
        return Asn1Real.base10(text)
    }

    // A number that isn't 0 and that a binary64 can't hold
    private fun inRange(value: Double, nonZero: Boolean) {
        require(!value.isInfinite()) { "A REAL is larger than a binary64 holds" }
        require(!nonZero || value != 0.0) { "A REAL is nearer to 0 than a binary64 holds" }
    }

    /**
     * The value as a JSON number of JER (X.697 23.3), with the fewest digits that read back as it,
     * written as JavaScript writes a number: 1.5, 100, 1e+21 or 5e-7.  The special values and
     * minus zero are JSON strings (23.2), which jer gives.
     */
    fun number(value: Double): String {
        require(!value.isNaN() && !value.isInfinite() && !(value == 0.0 && value.toRawBits() < 0)) {
            "${notation(value)} is a special value of REAL, not a number"
        }
        if (value == 0.0) return "0"
        val (digits, point) = shortest(value)
        return formatted(if (value < 0) "-" else "", digits, point)
    }

    /** A number of JER as number(Double) writes it, of a base 10 value: its mantissa and exponent exactly. */
    fun number(value: Asn1Real): String {
        val mantissa = value.mantissa ?: return number(value.double)
        val digits = mantissa.removePrefix("-")
        return formatted(if (mantissa.startsWith("-")) "-" else "", digits, digits.length + value.exponent)
    }

    // The number 0.digits x 10^point as JavaScript writes it
    private fun formatted(sign: String, digits: String, point: Int): String {
        val k = digits.length
        return sign + when {
            point in k..21 -> digits + "0".repeat(point - k)
            point in 1..21 -> digits.substring(0, point) + "." + digits.substring(point)
            point in -5..0 -> "0." + "0".repeat(-point) + digits
            else -> {
                val e = point - 1
                val exponent = if (e >= 0) "+$e" else "$e"
                (if (k == 1) digits else digits[0] + "." + digits.substring(1)) + "e" + exponent
            }
        }
    }

    /** The value in ASN.1 notation, for a message: 1.5, -0 or PLUS-INFINITY. */
    fun notation(value: Double): String = when {
        value.isNaN() -> "NOT-A-NUMBER"
        value == Double.POSITIVE_INFINITY -> "PLUS-INFINITY"
        value == Double.NEGATIVE_INFINITY -> "MINUS-INFINITY"
        value == 0.0 && value.toRawBits() < 0 -> "-0"
        else -> number(value)
    }

    /** The value in ASN.1 notation, for a message: a base 10 value as its realnumber, eg 0.1. */
    fun notation(value: Asn1Real): String = if (value.isBase10) number(value) else notation(value.double)

    /** The text of XER of a value as xerText(Double) writes it, of a base 10 value exactly, eg 1.0E-1. */
    fun xerText(value: Asn1Real): String {
        val mantissa = value.mantissa ?: return xerText(value.double)
        val digits = mantissa.removePrefix("-")
        return (if (mantissa.startsWith("-")) "-" else "") + digits[0] + "." + digits.substring(1).ifEmpty { "0" } +
            "E" + (value.exponent + digits.length - 1)
    }

    /**
     * The value as the text of XER, in the form of CANONICAL-XER (X.693 9.2): 0, -0, or one digit
     * before the point, eg 1.5E2 or -2.0E-3.  The special values are elements, which xer gives.
     */
    fun xerText(value: Double): String {
        require(!value.isNaN() && !value.isInfinite()) { "$value is a special value of REAL, which is an element in XER" }
        if (value == 0.0) return if (value.toRawBits() < 0) "-0" else "0"
        val (digits, point) = shortest(value)
        return (if (value < 0) "-" else "") + digits[0] + "." + digits.substring(1).ifEmpty { "0" } + "E" + (point - 1)
    }

    /**
     * A realnumber with or without a minus (X.680 12.9), or a number of JSON, as a value.
     *
     * @return The value, or null if the text isn't one
     * @throws IllegalArgumentException If a binary64 can't hold it
     */
    fun parse(text: String): Double? {
        if (!isNumber(text)) return null
        return text.toDouble().also { inRange(it, !text.substringBefore('e').substringBefore('E').all { c -> c == '-' || c == '0' || c == '.' }) }
    }

    /** Whether the text is a realnumber with or without a minus (X.680 12.9), or a number of JSON. */
    fun isNumber(text: String): Boolean = REALNUMBER.matches(text)

    /** The values of REAL in order for a range (X.680 51.4.2): -0 below 0, and NOT-A-NUMBER above all. */
    fun compare(a: Double, b: Double): Int = when {
        a.isNaN() -> if (b.isNaN()) 0 else 1
        b.isNaN() -> -1
        a < b -> -1
        a > b -> 1
        else -> (a.toRawBits() < 0).compareTo(b.toRawBits() < 0).let { -it }
    }

    /** Whether two values are the same value of REAL: NOT-A-NUMBER is one value, and -0 isn't 0. */
    fun same(a: Double, b: Double): Boolean = compare(a, b) == 0

    // The fewest decimal digits that read back as the value, with no zeros at either end, and the
    // place of the point: the value is 0.digits x 10^point
    private fun shortest(value: Double): Pair<String, Int> {
        val text = (if (value < 0) -value else value).toString()
        val mark = text.indexOfFirst { it == 'e' || it == 'E' }
        val mantissa = if (mark < 0) text else text.substring(0, mark)
        val exponent = if (mark < 0) 0 else text.substring(mark + 1).removePrefix("+").toInt()
        val dot = mantissa.indexOf('.')
        val whole = if (dot < 0) mantissa else mantissa.substring(0, dot)
        val fraction = if (dot < 0) "" else mantissa.substring(dot + 1)
        val all = whole + fraction
        val leading = all.indexOfFirst { it != '0' }
        val digits = all.substring(leading).trimEnd('0')
        val point = whole.length - leading + exponent
        // Fewer digits where they read back too: the JVM writes 4.9E-324 for 5e-324, where two digits
        // are nearer, and one before Java 19 more digits than it needs
        val magnitude = if (value < 0) -value else value
        for (length in 1 until digits.length) {
            val down = Pair(digits.substring(0, length), point)
            val (raised, carry) = increment(down.first)
            val up = Pair(raised, point + carry)
            val nearer = if (digits[length] >= '5') listOf(up, down) else listOf(down, up)
            for ((candidate, at) in nearer) {
                if ("0.${candidate}E$at".toDouble() == magnitude) return Pair(candidate.trimEnd('0'), at)
            }
        }
        return Pair(digits, point)
    }

    // The digits plus one in the last place, and 1 if that carries past the first, eg 1 for 999 (1000)
    private fun increment(digits: String): Pair<String, Int> {
        val chars = digits.toCharArray()
        var i = chars.size - 1
        while (i >= 0 && chars[i] == '9') {
            chars[i] = '0'
            i--
        }
        if (i < 0) return Pair("1", 1)
        chars[i] = chars[i] + 1
        return Pair(chars.concatToString(), 0)
    }

    private fun hex(octet: Int): String = octet.toString(16).uppercase().padStart(2, '0')

    private const val MAX_EXPONENT = 100_000L
    private val ISO_6093 = Regex("^ *([+-]?)([0-9]*)([.,]([0-9]*))?([eE]([+-]?[0-9]+))?$")
    // X.690 11.3.2: no space, a minus or a digit first, no 0 at either end of the mantissa, a point and
    // E after it, and an exponent of +0 or one with no 0 first and no plus
    private val CANONICAL_NR3 = Regex("^-?[1-9]([0-9]*[1-9])?\\.E(\\+0|-?[1-9][0-9]*)$")
    private val REALNUMBER = Regex("^-?[0-9]+(\\.[0-9]*)?([eE][+-]?[0-9]+)?$")
}
