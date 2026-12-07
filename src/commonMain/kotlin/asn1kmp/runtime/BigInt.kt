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
 * A whole number of any size, which is what an INTEGER with no lower or no upper bound is, eg a
 * serial number of 20 octets.  It is held as the encodings have it: in two's complement, the
 * most significant octet first, in the fewest octets.
 *
 * It does what the encodings and the constraints need (text, comparing, adding), and isn't a
 * library for arithmetic.
 */
class BigInt private constructor(private val octets: ByteArray) : Comparable<BigInt> {

    val isNegative: Boolean get() = octets[0] < 0

    /** The number in two's complement in the fewest octets. */
    fun toByteArray(): ByteArray = octets.copyOf()

    /** The octets of a number that isn't negative, without the octet that only holds its sign. */
    fun toUnsignedByteArray(): ByteArray {
        require(!isNegative) { "$this is negative" }
        return if (octets.size > 1 && octets[0] == 0.toByte()) octets.copyOfRange(1, octets.size) else octets.copyOf()
    }

    fun toLongOrNull(): Long? = if (octets.size <= 8) Octets.signedValue(octets) else null

    /** The bits of a number that isn't negative, without leading zeros: 0 for 0. */
    fun bitLength(): Int {
        val magnitude = toUnsignedByteArray()
        val first = magnitude[0].toInt() and 0xFF
        return (magnitude.size - 1) * 8 + (32 - first.countLeadingZeroBits())
    }

    /** @throws ArithmeticException if the number doesn't fit a Long */
    fun toLong(): Long = toLongOrNull() ?: throw ArithmeticException("$this doesn't fit a Long")

    operator fun plus(other: BigInt): BigInt {
        val size = maxOf(octets.size, other.octets.size) + 1
        val sum = ByteArray(size)
        var carry = 0
        for (i in 0 until size) {
            val total = octet(octets, i) + octet(other.octets, i) + carry
            sum[size - 1 - i] = total.toByte()
            carry = total shr 8
        }
        return fromTwosComplement(sum)
    }

    operator fun plus(other: Long): BigInt = this + of(other)

    operator fun minus(other: BigInt): BigInt = this + -other

    operator fun minus(other: Long): BigInt = this + -of(other)

    operator fun unaryMinus(): BigInt {
        // One octet more, for the least number of a size, which has no opposite in it
        val inverted = ByteArray(octets.size + 1) { (octet(octets, octets.size - it).inv() and 0xFF).toByte() }
        return fromTwosComplement(inverted) + ONE
    }

    override fun compareTo(other: BigInt): Int {
        if (isNegative != other.isNegative) return if (isNegative) -1 else 1
        if (octets.size != other.octets.size) {
            // Of two numbers in the fewest octets, the one with more is further from zero
            return if ((octets.size > other.octets.size) != isNegative) 1 else -1
        }
        for (i in octets.indices) {
            val difference = (octets[i].toInt() and 0xFF) - (other.octets[i].toInt() and 0xFF)
            if (difference != 0) return difference
        }
        return 0
    }

    override fun equals(other: Any?): Boolean = other is BigInt && octets.contentEquals(other.octets)

    override fun hashCode(): Int = octets.contentHashCode()

    /** The number in decimal digits. */
    override fun toString(): String {
        toLongOrNull()?.let { return it.toString() }
        val magnitude = (if (isNegative) -this else this).toUnsignedByteArray()
        // Digits in groups of nine, the least significant group first
        val groups = ArrayList<Long>()
        for (octet in magnitude) {
            var carry = (octet.toInt() and 0xFF).toLong()
            for (i in groups.indices) {
                val total = groups[i] * 256 + carry
                groups[i] = total % GROUP
                carry = total / GROUP
            }
            if (carry != 0L) groups.add(carry)
        }
        val text = StringBuilder(if (isNegative) "-" else "")
        text.append(groups.last())
        for (i in groups.size - 2 downTo 0) {
            text.append(groups[i].toString().padStart(9, '0'))
        }
        return text.toString()
    }

    companion object {
        private const val GROUP = 1_000_000_000L

        val ZERO: BigInt = of(0L)
        val ONE: BigInt = of(1L)

        // The octet that is i places from the least significant one, with the sign past the last
        private fun octet(octets: ByteArray, i: Int): Int =
            if (i < octets.size) octets[octets.size - 1 - i].toInt() and 0xFF else if (octets[0] < 0) 0xFF else 0

        fun of(number: Long): BigInt = BigInt(Octets.signed(number))

        fun of(number: Int): BigInt = of(number.toLong())

        fun of(number: ULong): BigInt = fromUnsigned(ByteArray(8) { (number shr ((7 - it) * 8)).toByte() })

        /** A number from its octets in two's complement, which needn't be the fewest. */
        fun fromTwosComplement(octets: ByteArray): BigInt {
            require(octets.isNotEmpty()) { "A number has at least one octet" }
            var start = 0
            while (start < octets.size - 1 &&
                ((octets[start] == 0.toByte() && octets[start + 1] >= 0) || (octets[start] == (-1).toByte() && octets[start + 1] < 0))) {
                start++
            }
            return BigInt(octets.copyOfRange(start, octets.size))
        }

        /** A number that isn't negative from its octets, none of which is for the sign. */
        fun fromUnsigned(octets: ByteArray): BigInt = fromTwosComplement(byteArrayOf(0) + octets)

        /** A number from decimal digits, with a minus sign before them if it is negative, or null. */
        fun parseOrNull(text: String): BigInt? {
            val negative = text.startsWith("-")
            val digits = if (negative) text.substring(1) else text
            if (digits.isEmpty() || digits.any { it !in '0'..'9' }) return null
            digits.toLongOrNull()?.let { return of(if (negative) -it else it) }
            // Octets, the least significant first
            val octets = ArrayList<Int>()
            for (digit in digits) {
                var carry = digit - '0'
                for (i in octets.indices) {
                    val total = octets[i] * 10 + carry
                    octets[i] = total and 0xFF
                    carry = total shr 8
                }
                if (carry != 0) octets.add(carry)
            }
            val magnitude = fromUnsigned(ByteArray(octets.size) { octets[octets.size - 1 - it].toByte() })
            return if (negative) -magnitude else magnitude
        }

        fun parse(text: String): BigInt = parseOrNull(text) ?: throw NumberFormatException("$text isn't a whole number")
    }
}
