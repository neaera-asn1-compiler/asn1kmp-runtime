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

/** What reads and writes the values of a type in UPER: the generated codec of the type. */
interface UperType<T> {
    fun decodeUper(bits: BitBuffer): T
    fun encodeUper(bits: BitBuffer, value: T)
}

/** UPER (X.691, unaligned) with the generated codec of a type. */
object Uper {

    fun <T> decode(type: UperType<T>, bytes: ByteArray): T = type.decodeUper(BitBuffer.wrap(bytes))

    /** Decodes with a trace: the value, and where its parts are in the octets */
    fun <T> trace(type: UperType<T>, bytes: ByteArray): Pair<T, List<Trace.Span>> = Trace.of(bytes) { type.decodeUper(it) }

    fun <T> encode(type: UperType<T>, value: T): ByteArray {
        val bits = BitBuffer()
        type.encodeUper(bits, value)
        val bytes = bits.toByteArray()
        // An encoding with no bits is a single zero octet (X.691 11.1)
        return if (bytes.isEmpty()) ByteArray(1) else bytes
    }

    fun <T> decodeHex(type: UperType<T>, hex: String): T = decode(type, hex.hexToBytes())

    fun <T> encodeHex(type: UperType<T>, value: T): String = encode(type, value).toHex()
}

/** What generated UPER codecs call: the steps that are the same for every type. */
object UperRuntime {

    const val ONE_K = 1024L
    const val SIXTEEN_K = 16L * ONE_K
    const val SIXTY_FOUR_K = 64L * ONE_K

    // X.691 11.6: up to 63 in 6 bits, and past it a semi-constrained number in the fewest octets
    fun appendNormallySmallWholeNumber(bits: BitBuffer, number: Long) {
        require(number >= 0) { "normally small whole number $number < 0" }
        if (number < 64) {
            bits.append(0L, 1)
            bits.append(number, 6)
        } else {
            bits.append(1L, 1)
            val octets = Octets.unsigned(number)
            appendLengthDeterminant(bits, octets.size.toLong())
            bits.append(octets)
        }
    }

    fun consumeNormallySmallWholeNumber(bits: BitBuffer): Long =
        if (bits.consumeBit()) consumeSemiConstrainedWholeNumber(bits, 0L) else bits.consumeLong(6)

    // X.691 11.9.3.4: the count of the bits of the additions of a SEQUENCE, up to 64 in 6 bits
    fun appendNormallySmallLength(bits: BitBuffer, length: Long) {
        require(length >= 1) { "normally small length $length < 1" }
        if (length <= 64) {
            bits.append(0L, 1)
            bits.append(length - 1, 6)
        } else {
            bits.append(1L, 1)
            appendLengthDeterminant(bits, length)
        }
    }

    fun consumeNormallySmallLength(bits: BitBuffer): Long =
        if (bits.consumeBit()) consumeLengthDeterminant(bits) else bits.consumeLong(6) + 1

    // X.691 11.9.3.6 and 11.9.3.7
    fun appendLengthDeterminant(bits: BitBuffer, length: Long) {
        require(length >= 0) { "length $length < 0" }
        when {
            length < 128 -> bits.append(length, 8)
            length < SIXTEEN_K -> bits.append(length or 0x8000, 16)
            else -> throw IllegalArgumentException("length $length >= 16K not supported")
        }
    }

    fun consumeLengthDeterminant(bits: BitBuffer): Long {
        if (!bits.consumeBit()) {
            return bits.consumeLong(7)
        }
        if (!bits.consumeBit()) {
            return bits.consumeLong(14)
        }
        throw UnsupportedOperationException("length >= 16K not supported")
    }

    /**
     * The length of what is sent next of items that may be 16K or more, which are sent in
     * fragments (X.691 11.9.3.8): a fragment of one to four times 16K of them, or all of them
     * when they are fewer, which ends them.
     *
     * @param remaining The items that are still to send
     * @return The items to send after the length
     */
    fun appendFragmentLength(bits: BitBuffer, remaining: Long): Long {
        if (remaining < SIXTEEN_K) {
            appendLengthDeterminant(bits, remaining)
            return remaining
        }
        val multiple = minOf(4L, remaining / SIXTEEN_K)
        bits.append(0xC0L or multiple, 8)
        return multiple * SIXTEEN_K
    }

    /** The items that follow the length: 16K or more for a fragment, which another length follows. */
    fun consumeFragmentLength(bits: BitBuffer): Long {
        if (!bits.consumeBit()) {
            return bits.consumeLong(7)
        }
        if (!bits.consumeBit()) {
            return bits.consumeLong(14)
        }
        val multiple = bits.consumeLong(6)
        require(multiple in 1..4) { "A fragment of $multiple times 16K" }
        return multiple * SIXTEEN_K
    }

    /**
     * Whether a number of items of the size is sent in fragments: it is 16K or more and its
     * length is a length determinant.
     */
    fun fragments(length: Long, size: Bounds): Boolean {
        val max = size.max
        return length >= SIXTEEN_K && (max == null || max >= SIXTY_FOUR_K || size.extensible && !size.contains(length))
    }

    // The extension bit of the size of what is sent in fragments
    internal fun appendFragmentedSize(bits: BitBuffer, length: Long, size: Bounds) {
        if (size.extensible) {
            bits.append(!size.contains(length))
        } else {
            require(size.contains(length)) { "size $length is not in (${size.min ?: 0}..${size.max ?: "MAX"})" }
        }
    }

    /**
     * The length of a list that may be sent in fragments: as appendLength, but for 16K items or
     * more it is that of the first fragment, and appendFragment is called after each item.
     */
    fun appendFragmentedLength(bits: BitBuffer, length: Long, size: Bounds) {
        if (!fragments(length, size)) {
            appendLength(bits, length, size)
            return
        }
        appendFragmentedSize(bits, length, size)
        appendFragmentLength(bits, length)
    }

    // Whether a fragment of a number of items ends with the one that was written: fragments of
    // 64K, then one of the 16Ks that are left, then what is left
    internal fun fragmentEnds(written: Long, total: Long): Boolean {
        val whole = total / SIXTY_FOUR_K * SIXTY_FOUR_K
        return if (written <= whole) written % SIXTY_FOUR_K == 0L
        else written == whole + (total - whole) / SIXTEEN_K * SIXTEEN_K
    }

    /**
     * After an item of a list whose length appendFragmentedLength wrote: the length of what
     * follows, if a fragment ends with the item.
     *
     * @param written The items written so far
     * @param total The items of the list
     */
    fun appendFragment(bits: BitBuffer, written: Long, total: Long) {
        if (total >= SIXTEEN_K && fragmentEnds(written, total)) {
            appendFragmentLength(bits, total - written)
        }
    }

    /**
     * The number of items of a list that may come in fragments: as consumeLength, but a length
     * of 16K or more is that of a fragment, and consumeFragment is called after each item.
     */
    fun consumeFragmentedLength(bits: BitBuffer, size: Bounds): Long {
        if (size.extensible && bits.consumeBit()) {
            return consumeFragmentLength(bits)
        }
        val max = size.max
        if (max != null && max < SIXTY_FOUR_K) {
            return consumeConstrainedWholeNumber(bits, size.min ?: 0L, max)
        }
        return consumeFragmentLength(bits)
    }

    /**
     * After an item of a list that may come in fragments: the items of the next fragment, if one
     * ended with the item.  A count that is a multiple of 16K is that of fragments, since no
     * other length of such a list is 16K or more.
     *
     * @param read The items read so far
     * @param count The items of the fragments so far
     * @return The items to add to the count
     */
    fun consumeFragment(bits: BitBuffer, read: Long, count: Long): Long =
        if (read == count && count % SIXTEEN_K == 0L) consumeFragmentLength(bits) else 0L

    /**
     * Appends items that are sent in fragments, with the extension bit of the size and the
     * length of each fragment.
     *
     * @param content The items
     * @param count Their number
     * @param unitBits The bits of an item
     */
    fun appendFragments(bits: BitBuffer, size: Bounds, content: BitBuffer, count: Long, unitBits: Int) {
        appendFragmentedSize(bits, count, size)
        var sent = 0L
        do {
            val fragment = appendFragmentLength(bits, count - sent)
            bits.append(content.consume(toIntExact(fragment * unitBits)))
            sent += fragment
        } while (fragment >= SIXTEEN_K)
    }

    /**
     * Reads the items that follow the length of a fragment, and the fragments after it.
     *
     * @param first The items of the first fragment, whose length has been read
     * @param unitBits The bits of an item
     */
    fun consumeFragments(bits: BitBuffer, first: Long, unitBits: Int): BitBuffer {
        val content = BitBuffer()
        var fragment = first
        while (true) {
            content.append(bits.consume(toIntExact(fragment * unitBits)))
            if (fragment < SIXTEEN_K) {
                return content.tracedAfter(bits)
            }
            fragment = consumeFragmentLength(bits)
        }
    }

    /**
     * Reads a string with its length, which may come in fragments.
     *
     * @param unitBits The bits of an item of the string: an octet, a bit or a character
     * @return The items
     */
    fun consumeSized(bits: BitBuffer, size: Bounds, unitBits: Int): BitBuffer {
        val max = size.max
        if (!(size.extensible && bits.consumeBit()) && max != null && max < SIXTY_FOUR_K) {
            val length = consumeConstrainedWholeNumber(bits, size.min ?: 0L, max)
            return bits.consume(toIntExact(length * unitBits))
        }
        val length = consumeFragmentLength(bits)
        return if (length < SIXTEEN_K) bits.consume(toIntExact(length * unitBits))
        else consumeFragments(bits, length, unitBits)
    }

    /**
     * The number of bits of a constrained whole number (X.691 11.5).  The difference of the bounds
     * is taken as an unsigned number, which one of up to 64 bits is, eg that of the whole range of
     * a Long.  The offset of a number from the lower bound wraps the same way.
     */
    fun constrainedBits(min: Long, max: Long): Int = 64 - (max - min).countLeadingZeroBits()

    fun appendConstrainedWholeNumber(bits: BitBuffer, number: Long, min: Long, max: Long) =
        bits.append(number - min, constrainedBits(min, max))

    fun consumeConstrainedWholeNumber(bits: BitBuffer, min: Long, max: Long): Long =
        bits.consumeLong(constrainedBits(min, max)) + min

    /**
     * The length of a string or SEQUENCE OF with a size constraint (X.691 11.9.4): the extension
     * bit if the size is extensible, then nothing for a fixed size, a constrained whole number
     * for a size range under 64K, or a length determinant.
     */
    fun appendLength(bits: BitBuffer, length: Long, size: Bounds) {
        if (size.extensible) {
            val inRoot = size.contains(length)
            bits.append(!inRoot)
            if (!inRoot) {
                appendLengthDeterminant(bits, length)
                return
            }
        } else {
            require(size.contains(length)) { "size $length is not in (${size.min ?: 0}..${size.max ?: "MAX"})" }
        }
        val max = size.max
        if (max != null && max < SIXTY_FOUR_K) {
            appendConstrainedWholeNumber(bits, length, size.min ?: 0L, max)
        } else {
            appendLengthDeterminant(bits, length)
        }
    }

    fun consumeLength(bits: BitBuffer, size: Bounds): Long {
        if (size.extensible && bits.consumeBit()) {
            return consumeLengthDeterminant(bits)
        }
        val max = size.max
        if (max != null && max < SIXTY_FOUR_K) {
            return consumeConstrainedWholeNumber(bits, size.min ?: 0L, max)
        }
        return consumeLengthDeterminant(bits)
    }

    // X.691 11.8: length in octets, then two's complement in the fewest octets
    fun appendUnconstrainedWholeNumber(bits: BitBuffer, number: Long) {
        val octets = Octets.signed(number)
        appendLengthDeterminant(bits, octets.size.toLong())
        bits.append(octets)
    }

    fun consumeUnconstrainedWholeNumber(bits: BitBuffer): Long {
        val octets = consumeOctets(bits, consumeLengthDeterminant(bits))
        require(octets.isNotEmpty()) { "A whole number has a length of 0" }
        return Octets.signedValue(octets)
    }

    /**
     * X.691 11.7: length in octets, then the offset from the lower bound.  The offset is written
     * with a leading zero octet when its first bit is set, as asn1c does, which a reader of
     * either kind takes as the same number.  It is read as an unsigned number.
     */
    fun appendSemiConstrainedWholeNumber(bits: BitBuffer, number: Long, min: Long) {
        val offset = number - min
        if (((number xor min) and (number xor offset)) < 0) {
            throw ArithmeticException("$number is too far from the lower bound $min")
        }
        val octets = Octets.signed(offset)
        appendLengthDeterminant(bits, octets.size.toLong())
        bits.append(octets)
    }

    fun consumeSemiConstrainedWholeNumber(bits: BitBuffer, min: Long): Long {
        val octets = consumeOctets(bits, consumeLengthDeterminant(bits))
        require(octets.isNotEmpty()) { "A whole number has a length of 0" }
        val offset = Octets.unsignedValue(octets)
        val number = offset + min
        if (min > 0 && number < 0) {
            throw ArithmeticException("$offset is too far from the lower bound $min")
        }
        return number
    }

    /**
     * An INTEGER of any size with no upper bound: an unconstrained whole number (X.691 11.8), or
     * with a lower bound a semi-constrained one (11.7), written as appendSemiConstrainedWholeNumber
     * writes it.
     */
    fun appendBigInteger(bits: BitBuffer, number: BigInt, min: Long?, type: String) {
        val written = if (min == null) number else number - min
        require(min == null || !written.isNegative) { "$type value $number is below $min" }
        val octets = written.toByteArray()
        appendLengthDeterminant(bits, octets.size.toLong())
        bits.append(octets)
    }

    /**
     * A constrained whole number of a range of any size (X.691 11.5.6): the offset from the lower
     * bound in the bits that the range needs.
     */
    fun appendBigConstrained(bits: BitBuffer, number: BigInt, min: BigInt, max: BigInt, type: String) {
        require(number >= min && number <= max) { "$type value $number is not in ($min..$max)" }
        appendUnsigned(bits, number - min, (max - min).bitLength())
    }

    fun consumeBigConstrained(bits: BitBuffer, min: BigInt, max: BigInt): BigInt =
        consumeUnsigned(bits, (max - min).bitLength()) + min

    // A number from 0 in the bits given, which may be more than 64
    internal fun appendUnsigned(bits: BitBuffer, number: BigInt, width: Int) {
        // A range of one number takes no bits (X.691 11.5.4)
        if (width == 0) return
        val magnitude = number.toUnsignedByteArray()
        val count = (width + 7) / 8
        val octets = ByteArray(count)
        magnitude.copyInto(octets, destinationOffset = count - magnitude.size)
        bits.append(octets[0].toLong() and 0xFF, width - (count - 1) * 8)
        for (i in 1 until count) bits.append(octets[i].toLong() and 0xFF, 8)
    }

    internal fun consumeUnsigned(bits: BitBuffer, width: Int): BigInt {
        val count = (width + 7) / 8
        if (count == 0) return BigInt.ZERO
        val octets = ByteArray(count)
        octets[0] = bits.consumeLong(width - (count - 1) * 8).toByte()
        for (i in 1 until count) octets[i] = bits.consumeLong(8).toByte()
        return BigInt.fromUnsigned(octets)
    }

    fun consumeBigInteger(bits: BitBuffer, min: Long?): BigInt {
        val octets = consumeOctets(bits, consumeLengthDeterminant(bits))
        require(octets.isNotEmpty()) { "A whole number has a length of 0" }
        return if (min == null) BigInt.fromTwosComplement(octets) else BigInt.fromUnsigned(octets) + min
    }

    fun consumeOctets(bits: BitBuffer, count: Long): ByteArray = bits.consumeBytes(toIntExact(count))

    /**
     * An open type or extension addition (X.691 11.2): the encoding of the value padded to whole
     * octets, at least one, after its length.
     *
     * @param content The encoding of the value
     */
    fun appendOpenType(bits: BitBuffer, content: BitBuffer) {
        var octets = content.toByteArray()
        if (octets.isEmpty()) {
            octets = ByteArray(1)
        }
        if (octets.size >= SIXTEEN_K) {
            appendFragments(bits, Bounds(null, null), BitBuffer.wrap(octets), octets.size.toLong(), 8)
            return
        }
        appendLengthDeterminant(bits, octets.size.toLong())
        bits.append(octets)
    }

    /** The octets of an open type, as a buffer to read its value from. */
    fun consumeOpenType(bits: BitBuffer): BitBuffer = consumeSized(bits, Bounds(null, null), 8)

    /**
     * A BIT STRING that contains a value (X.682 11): the bits of its encoding after their number, or a
     * 0 bit if it has none (X.691 11.1.3.2).
     */
    fun appendContainedBits(bits: BitBuffer, content: BitBuffer) {
        if (content.length == 0) {
            appendLengthDeterminant(bits, 1L)
            bits.append(0L, 1)
            return
        }
        appendFragments(bits, Bounds(null, null), content, content.length.toLong(), 1)
    }

    /** The bits of a BIT STRING that contains a value, as a buffer to read the value from. */
    fun consumeContainedBits(bits: BitBuffer): BitBuffer = consumeSized(bits, Bounds(null, null), 1)

    // X.691 clause 13
    fun appendInteger(bits: BitBuffer, number: Long, range: Bounds, type: String) {
        if (range.extensible) {
            val inRoot = range.contains(number)
            bits.append(!inRoot)
            if (!inRoot) {
                appendUnconstrainedWholeNumber(bits, number)
                return
            }
        } else {
            require(range.contains(number)) {
                "$type value $number is not in (${range.min ?: "MIN"}..${range.max ?: "MAX"})"
            }
        }
        val min = range.min
        val max = range.max
        when {
            min == null -> appendUnconstrainedWholeNumber(bits, number)
            max == null -> appendSemiConstrainedWholeNumber(bits, number, min)
            else -> appendConstrainedWholeNumber(bits, number, min, max)
        }
    }

    fun consumeInteger(bits: BitBuffer, range: Bounds): Long {
        if (range.extensible && bits.consumeBit()) {
            return consumeUnconstrainedWholeNumber(bits)
        }
        val min = range.min
        val max = range.max
        return when {
            min == null -> consumeUnconstrainedWholeNumber(bits)
            max == null -> consumeSemiConstrainedWholeNumber(bits, min)
            else -> consumeConstrainedWholeNumber(bits, min, max)
        }
    }

    /** The item of an ENUMERATED with the number, among those of the root or the additions. */
    fun <T> item(items: List<T>, index: Long, type: String): T {
        if (index < 0 || index >= items.size) {
            throw IllegalArgumentException("$type has no item $index")
        }
        return items[index.toInt()]
    }

    // X.691 clause 17
    fun appendOctets(bits: BitBuffer, value: OctetString, size: Bounds) {
        val length = value.size.toLong()
        if (fragments(length, size)) {
            appendFragments(bits, size, BitBuffer.wrap(value.toByteArray()), length, 8)
            return
        }
        appendLength(bits, length, size)
        bits.append(value.toByteArray())
    }

    fun consumeOctetString(bits: BitBuffer, size: Bounds): OctetString =
        OctetString(consumeSized(bits, size, 8).toByteArray())

    // X.691 clause 16
    fun consumeBitString(bits: BitBuffer, size: Bounds): BitString {
        val content = consumeSized(bits, size, 1)
        return BitString(content.toByteArray(), content.length)
    }

    /**
     * @param named Whether the type has named bits, so that trailing zero bits aren't sent
     *     (X.691 16.2)
     */
    fun appendBitString(bits: BitBuffer, value: BitString, size: Bounds, named: Boolean) {
        val min = toIntExact(size.min ?: 0L)
        var length = value.size
        if (named) {
            while (length > min && !value[length - 1]) {
                length--
            }
        }
        if (length < min) {
            length = min
        }
        val octets = value.resized(length).toByteArray()
        if (fragments(length.toLong(), size)) {
            appendFragments(bits, size, BitBuffer.wrap(octets).consume(length), length.toLong(), 1)
            return
        }
        appendLength(bits, length.toLong(), size)
        bits.append(BitBuffer.wrap(octets).consume(length))
    }

    /** A BIT STRING value of a number of bits. */
    fun consumeBits(bits: BitBuffer, length: Long): BitString {
        val count = toIntExact(length)
        return BitString(bits.consume(count).toByteArray(), count)
    }

    /**
     * The characters of a string of a known-multiplier type (X.691 30.5).
     *
     * @param permitted The permitted characters if a character is sent as its position among
     *     them, or null if it is sent as its own value
     */
    fun consumeCharacters(bits: BitBuffer, length: Long, bitsPerCharacter: Int, permitted: String?): String {
        val count = toIntExact(length)
        val text = StringBuilder(count)
        val points = if (pastBmp(permitted)) characters(permitted!!, 32) else null
        for (i in 0 until count) {
            val number = bits.consumeLong(bitsPerCharacter)
            when {
                // A character of UniversalString may be past the Basic Multilingual Plane
                permitted == null -> text.appendUcs(number)
                number >= (points?.size ?: permitted.length) ->
                    throw IllegalArgumentException("There is no permitted character $number")
                points != null -> text.appendUcs(points[number.toInt()].toLong())
                else -> text.append(permitted[number.toInt()])
            }
        }
        return text.toString()
    }

    // Whether some permitted characters are past 0xFFFF: they are the last, since the characters are in order
    private fun pastBmp(permitted: String?): Boolean = !permitted.isNullOrEmpty() && permitted.last().isLowSurrogate()

    /**
     * The characters of a string as PER counts and sends them: the code points for a type with
     * more than 16 bits to a character (UniversalString) or whose permitted characters are past the
     * Basic Multilingual Plane, which are fewer than 2^16 (X.691 30.5.3), and the UTF-16 units otherwise.
     */
    fun characters(text: String, bitsPerCharacter: Int, permitted: String? = null): IntArray {
        if (bitsPerCharacter <= 16 && !pastBmp(permitted)) return IntArray(text.length) { text[it].code }
        val points = ArrayList<Int>(text.length)
        var i = 0
        while (i < text.length) {
            val high = text[i].code
            val low = if (i + 1 < text.length) text[i + 1].code else 0
            if (high in 0xD800..0xDBFF && low in 0xDC00..0xDFFF) {
                points.add(0x10000 + ((high - 0xD800) shl 10) + (low - 0xDC00))
                i += 2
            } else {
                points.add(high)
                i++
            }
        }
        return points.toIntArray()
    }

    /** What generated code does for a type that no codec could be written for. */
    fun unsupported(reason: String): Nothing = throw UnsupportedOperationException(reason)

    // A string of a type that isn't a known-multiplier type: UTF-8 octets after their length, and
    // the size constraint doesn't count
    fun consumeUtf8(bits: BitBuffer): String =
        utf8Text(consumeSized(bits, Bounds(null, null), 8).toByteArray())

    fun appendUtf8(bits: BitBuffer, text: String) {
        val octets = text.encodeToByteArray()
        if (octets.size >= SIXTEEN_K) {
            appendFragments(bits, Bounds(null, null), BitBuffer.wrap(octets), octets.size.toLong(), 8)
            return
        }
        appendLengthDeterminant(bits, octets.size.toLong())
        bits.append(octets)
    }

    /**
     * A string of a known-multiplier type (X.691 30.5).
     *
     * @param permitted The permitted characters if a character is sent as its position among
     *     them, or null if it is sent as its own value
     */
    fun consumeKnownMultiplier(bits: BitBuffer, size: Bounds, bitsPerCharacter: Int, permitted: String?): String {
        // Characters with no bits aren't sent in fragments
        if (bitsPerCharacter == 0) {
            return consumeCharacters(bits, consumeLength(bits, size), 0, permitted)
        }
        val content = consumeSized(bits, size, bitsPerCharacter)
        return consumeCharacters(content, (content.length / bitsPerCharacter).toLong(), bitsPerCharacter, permitted)
    }

    /**
     * @param permitted The permitted characters, or null for the whole of IA5String
     * @param numbered Whether a character is sent as its position among the permitted ones
     */
    fun appendKnownMultiplier(
        bits: BitBuffer, text: String, size: Bounds, bitsPerCharacter: Int, permitted: String?, numbered: Boolean,
        type: String
    ) {
        val length = characters(text, bitsPerCharacter, permitted).size.toLong()
        if (fragments(length, size) && bitsPerCharacter > 0) {
            // What is sent in fragments is written to a buffer of its own first
            val content = BitBuffer()
            appendCharacters(content, text, bitsPerCharacter, permitted, numbered, type)
            appendFragments(bits, size, content, length, bitsPerCharacter)
            return
        }
        appendLength(bits, length, size)
        appendCharacters(bits, text, bitsPerCharacter, permitted, numbered, type)
    }

    /** The characters of a string of a known-multiplier type, without their length. */
    fun appendCharacters(
        bits: BitBuffer, text: String, bitsPerCharacter: Int, permitted: String?, numbered: Boolean, type: String
    ) {
        // The whole of a type is IA5String, or BMPString and UniversalString with 16 and 32 bits
        val wide = bitsPerCharacter >= 16
        val points = if (pastBmp(permitted)) characters(permitted!!, 32) else null
        for (ch in characters(text, bitsPerCharacter, permitted)) {
            val index = when {
                permitted == null -> if (wide || ch < 128) ch else -1
                points != null -> points.indexOf(ch)
                ch > 0xFFFF -> -1
                else -> permitted.indexOf(ch.toChar())
            }
            require(index >= 0) { "$type can't hold the character U+${ch.toString(16).uppercase()}" }
            bits.append((if (numbered) index else ch).toLong(), bitsPerCharacter)
        }
    }

    /**
     * OBJECT IDENTIFIER and RELATIVE-OID (X.691 clause 24 and 25): a length, then the contents
     * octets of BER.
     *
     * @return The arcs as numbers with dots, eg 2.999.12
     */
    fun consumeObjectIdentifier(bits: BitBuffer, relative: Boolean): String =
        ObjectIdentifiers.text(consumeOctets(bits, consumeLengthDeterminant(bits)), relative)

    fun appendObjectIdentifier(bits: BitBuffer, arcs: String, relative: Boolean) {
        val octets = ObjectIdentifiers.octets(arcs, relative)
        appendLengthDeterminant(bits, octets.size.toLong())
        bits.append(octets)
    }

    /** REAL (X.691 clause 15): a length, then the contents octets of DER (Reals). */
    fun consumeReal(bits: BitBuffer): Asn1Real = Reals.value(consumeOctets(bits, consumeLengthDeterminant(bits)))

    /**
     * TIME or a useful time type (X.691 32): as the type of the row [main] of Table 2, with [date]
     * and [time] the rows of its date and time, or with [main] 0 as MIXED-ENCODING (32.11).
     *
     * @param digits The digits of the fraction of a time with one
     */
    fun consumeTime(bits: BitBuffer, main: Int, date: Int, time: Int, digits: Int, type: String): String =
        TimePer(false).consume(bits, main, date, time, digits, type)

    fun appendTime(bits: BitBuffer, value: String, main: Int, date: Int, time: Int, digits: Int, type: String) =
        TimePer(false).append(bits, value, main, date, time, digits, type)

    fun appendReal(bits: BitBuffer, value: Asn1Real) {
        val octets = Reals.octets(value)
        appendLengthDeterminant(bits, octets.size.toLong())
        bits.append(octets)
    }

    /** Reads past the extension additions from the one with the index. */
    fun skipAdditions(bits: BitBuffer, bitmap: BitBuffer, from: Int, count: Int) {
        for (i in from until count) {
            if (bitmap[i]) {
                consumeOpenType(bits)
            }
        }
    }

    /** Reads past the extension additions of a SEQUENCE, none of which this version knows. */
    fun skipAdditions(bits: BitBuffer) {
        val count = consumeNormallySmallLength(bits).toInt()
        skipAdditions(bits, bits.consume(count), 0, count)
    }
}
