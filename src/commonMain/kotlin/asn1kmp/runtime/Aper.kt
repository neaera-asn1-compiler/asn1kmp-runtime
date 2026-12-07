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

/** What reads and writes the values of a type in aligned PER: the generated codec of the type. */
interface AperType<T> {
    fun decodeAper(bits: BitBuffer): T
    fun encodeAper(bits: BitBuffer, value: T)
}

/** Aligned PER (X.691, the ALIGNED variant) with the generated codec of a type. */
object Aper {

    fun <T> decode(type: AperType<T>, bytes: ByteArray): T = type.decodeAper(BitBuffer.wrap(bytes))

    /** Decodes with a trace: the value, and where its parts are in the octets */
    fun <T> trace(type: AperType<T>, bytes: ByteArray): Pair<T, List<Trace.Span>> = Trace.of(bytes) { type.decodeAper(it) }

    fun <T> encode(type: AperType<T>, value: T): ByteArray {
        val bits = BitBuffer()
        type.encodeAper(bits, value)
        val bytes = bits.toByteArray()
        // An encoding with no bits is a single zero octet (X.691 11.1)
        return if (bytes.isEmpty()) ByteArray(1) else bytes
    }

    fun <T> decodeHex(type: AperType<T>, hex: String): T = decode(type, hex.hexToBytes())

    fun <T> encodeHex(type: AperType<T>, value: T): String = encode(type, value).toHex()
}

/**
 * What generated aligned PER codecs call: the steps that are the same for every type.  They have
 * the names of those of the unaligned variant in UperRuntime, and differ in the fields that begin
 * at an octet.  A string is read and written with its length, since whether it begins at an octet
 * depends on its size (X.691 clauses 16, 17 and 30).
 */
object AperRuntime {

    const val SIXTEEN_K = UperRuntime.SIXTEEN_K
    const val SIXTY_FOUR_K = UperRuntime.SIXTY_FOUR_K

    // X.691 11.6: past 63 a semi-constrained number, at an octet
    fun appendNormallySmallWholeNumber(bits: BitBuffer, number: Long) {
        require(number >= 0) { "normally small whole number $number < 0" }
        if (number < 64) {
            UperRuntime.appendNormallySmallWholeNumber(bits, number)
        } else {
            bits.append(1L, 1)
            appendSemiConstrainedWholeNumber(bits, number, 0L)
        }
    }

    fun consumeNormallySmallWholeNumber(bits: BitBuffer): Long =
        if (bits.consumeBit()) consumeSemiConstrainedWholeNumber(bits, 0L) else bits.consumeLong(6)

    // X.691 11.9.3.4: past 64 an unconstrained length, at an octet
    fun appendNormallySmallLength(bits: BitBuffer, length: Long) {
        if (length <= 64) {
            UperRuntime.appendNormallySmallLength(bits, length)
        } else {
            bits.append(1L, 1)
            appendLengthDeterminant(bits, length)
        }
    }

    fun consumeNormallySmallLength(bits: BitBuffer): Long =
        if (bits.consumeBit()) consumeLengthDeterminant(bits) else bits.consumeLong(6) + 1

    // X.691 11.9.3.6 and 11.9.3.7: at an octet
    fun appendLengthDeterminant(bits: BitBuffer, length: Long) {
        bits.padToOctet()
        UperRuntime.appendLengthDeterminant(bits, length)
    }

    fun consumeLengthDeterminant(bits: BitBuffer): Long {
        bits.skipToOctet()
        return UperRuntime.consumeLengthDeterminant(bits)
    }

    /**
     * The length of what is sent next of items that may be 16K or more, which are sent in
     * fragments (X.691 11.9.3.8): a fragment of one to four times 16K of them, or all of them
     * when they are fewer, which ends them.  It is at an octet, and so is what follows it.
     *
     * @param remaining The items that are still to send
     * @return The items to send after the length
     */
    fun appendFragmentLength(bits: BitBuffer, remaining: Long): Long {
        bits.padToOctet()
        return UperRuntime.appendFragmentLength(bits, remaining)
    }

    /** The items that follow the length: 16K or more for a fragment, which another length follows. */
    fun consumeFragmentLength(bits: BitBuffer): Long {
        bits.skipToOctet()
        return UperRuntime.consumeFragmentLength(bits)
    }

    /**
     * Whether a number of items of the size is sent in fragments: it is 16K or more and its
     * length is a length determinant.
     */
    fun fragments(length: Long, size: Bounds): Boolean = UperRuntime.fragments(length, size)

    /**
     * The length of a list that may be sent in fragments: as appendLength, but for 16K items or
     * more it is that of the first fragment, and appendFragment is called after each item.
     */
    fun appendFragmentedLength(bits: BitBuffer, length: Long, size: Bounds) {
        if (!fragments(length, size)) {
            appendLength(bits, length, size)
            return
        }
        UperRuntime.appendFragmentedSize(bits, length, size)
        appendFragmentLength(bits, length)
    }

    /**
     * After an item of a list whose length appendFragmentedLength wrote: the length of what
     * follows, if a fragment ends with the item.
     *
     * @param written The items written so far
     * @param total The items of the list
     */
    fun appendFragment(bits: BitBuffer, written: Long, total: Long) {
        if (total >= SIXTEEN_K && UperRuntime.fragmentEnds(written, total)) {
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
     * ended with the item.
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
        UperRuntime.appendFragmentedSize(bits, count, size)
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

    // The bits of a number from 0 to the difference, which is taken as unsigned
    private fun bitsOf(difference: Long): Int = 64 - difference.countLeadingZeroBits()

    // The octets that hold a number from 0 to the difference, at least one
    private fun octetsOf(difference: Long): Int = maxOf(1, (bitsOf(difference) + 7) / 8)

    /**
     * X.691 11.5.7: a bit-field for a range up to 255, an octet for one of 256, two octets up to
     * 64K, and otherwise the fewest octets after their number.
     */
    fun appendConstrainedWholeNumber(bits: BitBuffer, number: Long, min: Long, max: Long) {
        val difference = max - min
        val offset = number - min
        when {
            difference.toULong() < 255uL -> bits.append(offset, bitsOf(difference))
            difference == 255L -> {
                bits.padToOctet()
                bits.append(offset, 8)
            }
            difference.toULong() < SIXTY_FOUR_K.toULong() -> {
                bits.padToOctet()
                bits.append(offset, 16)
            }
            else -> appendWideWholeNumber(bits, offset, octetsOf(difference))
        }
    }

    fun consumeConstrainedWholeNumber(bits: BitBuffer, min: Long, max: Long): Long {
        val difference = max - min
        return when {
            difference.toULong() < 255uL -> bits.consumeLong(bitsOf(difference)) + min
            difference == 255L -> {
                bits.skipToOctet()
                bits.consumeLong(8) + min
            }
            difference.toULong() < SIXTY_FOUR_K.toULong() -> {
                bits.skipToOctet()
                bits.consumeLong(16) + min
            }
            else -> consumeWideWholeNumber(bits, min, octetsOf(difference))
        }
    }

    /**
     * X.691 11.5.7.4 and 13.2.6 a: a number of a range of more than 64K, in the fewest octets
     * after their number, which is a constrained whole number from 1.
     *
     * @param offset The number less the lower bound, as an unsigned number
     * @param octets The octets that hold the difference of the bounds
     */
    fun appendWideWholeNumber(bits: BitBuffer, offset: Long, octets: Int) {
        val count = octetsOf(offset)
        bits.append(count - 1L, bitsOf(octets - 1L))
        bits.padToOctet()
        bits.append(offset, count * 8)
    }

    /** The number, which wraps if it is past a Long. */
    fun consumeWideWholeNumber(bits: BitBuffer, min: Long, octets: Int): Long {
        val count = bits.consumeLong(bitsOf(octets - 1L)).toInt() + 1
        require(count <= 8) { "A number of $count octets is too large" }
        bits.skipToOctet()
        return bits.consumeLong(count * 8) + min
    }

    /**
     * The length of a string or SEQUENCE OF with a size constraint (X.691 11.9.3): the extension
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

    // X.691 11.7: length in octets, then the offset from the lower bound in the fewest octets
    fun appendSemiConstrainedWholeNumber(bits: BitBuffer, number: Long, min: Long) {
        val offset = number - min
        if (((number xor min) and (number xor offset)) < 0) {
            throw ArithmeticException("$number is too far from the lower bound $min")
        }
        val octets = Octets.unsigned(offset)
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
     * with a lower bound a semi-constrained one (11.7).
     */
    fun appendBigInteger(bits: BitBuffer, number: BigInt, min: Long?, type: String) {
        val written = if (min == null) number else number - min
        require(min == null || !written.isNegative) { "$type value $number is below $min" }
        var octets = written.toByteArray()
        // The offset from a lower bound has no sign, so no octet of zeros before a set bit
        if (min != null && octets.size > 1 && octets[0] == 0.toByte()) {
            octets = octets.copyOfRange(1, octets.size)
        }
        appendLengthDeterminant(bits, octets.size.toLong())
        bits.append(octets)
    }

    /**
     * A constrained whole number of a range of any size (X.691 11.5.7): as one of a Long when the
     * difference of the bounds fits one, and otherwise the fewest octets of the offset from the
     * lower bound after their number (11.5.7.4).
     */
    fun appendBigConstrained(bits: BitBuffer, number: BigInt, min: BigInt, max: BigInt, type: String) {
        require(number >= min && number <= max) { "$type value $number is not in ($min..$max)" }
        val difference = max - min
        val offset = number - min
        if (difference.bitLength() < 63) {
            appendConstrainedWholeNumber(bits, offset.toLong(), 0L, difference.toLong())
            return
        }
        val octets = offset.toUnsignedByteArray()
        bits.append(octets.size - 1L, bitsOf(difference.toUnsignedByteArray().size - 1L))
        bits.padToOctet()
        bits.append(octets)
    }

    fun consumeBigConstrained(bits: BitBuffer, min: BigInt, max: BigInt): BigInt {
        val difference = max - min
        if (difference.bitLength() < 63) {
            return BigInt.of(consumeConstrainedWholeNumber(bits, 0L, difference.toLong())) + min
        }
        val count = bits.consumeLong(bitsOf(difference.toUnsignedByteArray().size - 1L)).toInt() + 1
        bits.skipToOctet()
        return BigInt.fromUnsigned(consumeOctets(bits, count.toLong())) + min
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
    fun consumeOpenType(bits: BitBuffer): BitBuffer {
        val length = consumeFragmentLength(bits)
        return if (length < SIXTEEN_K) bits.consume(toIntExact(length * 8)) else consumeFragments(bits, length, 8)
    }

    /**
     * A BIT STRING that contains a value (X.682 11): the octets of its encoding, at least one, after
     * their number of bits (X.691 11.1.3.1).
     */
    fun appendContainedBits(bits: BitBuffer, content: BitBuffer) {
        var octets = content.toByteArray()
        if (octets.isEmpty()) {
            octets = ByteArray(1)
        }
        appendFragments(bits, Bounds(null, null), BitBuffer.wrap(octets), octets.size * 8L, 1)
    }

    /** The bits of a BIT STRING that contains a value, as a buffer to read the value from. */
    fun consumeContainedBits(bits: BitBuffer): BitBuffer {
        val length = consumeFragmentLength(bits)
        return if (length < SIXTEEN_K) bits.consume(toIntExact(length)) else consumeFragments(bits, length, 1)
    }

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
    fun <T> item(items: List<T>, index: Long, type: String): T = UperRuntime.item(items, index, type)

    // Whether every value of the root has the size, which is then not sent
    private fun fixed(size: Bounds): Boolean {
        val max = size.max
        return max != null && max == size.min && max < SIXTY_FOUR_K
    }

    // The size that a length is read with: that of the root, or none when the extension bit, which
    // is read here, says that the value is outside it
    private fun rooted(bits: BitBuffer, size: Bounds): Bounds = when {
        !size.extensible -> size
        bits.consumeBit() -> Bounds(null, null)
        else -> Bounds(size.min, size.max)
    }

    /**
     * Appends the extension bit of an extensible size, and the length unless the root has one size
     * and the value is of it.
     *
     * @return Whether the length was written
     */
    private fun appendSize(bits: BitBuffer, length: Long, size: Bounds): Boolean {
        if (size.contains(length) && fixed(size)) {
            if (size.extensible) {
                bits.append(false)
            }
            return false
        }
        appendLength(bits, length, size)
        return true
    }

    // The length that is read, and whether the field after it begins at an octet: one of a fixed
    // size if it is past the bits that may be where they fall, one with a length unless it is empty
    private inline fun consumeSize(bits: BitBuffer, size: Bounds, unaligned: Long, more: (Bounds) -> Boolean): Long {
        val root = rooted(bits, size)
        val length: Long
        if (fixed(root)) {
            length = root.max!!
            if (length > unaligned) {
                bits.skipToOctet()
            }
        } else {
            length = consumeLength(bits, root)
            if (length > 0 && more(root)) {
                bits.skipToOctet()
            }
        }
        return length
    }

    // The items of a string, which is read with its length and may come in fragments
    private inline fun consumeItems(
        bits: BitBuffer, size: Bounds, unitBits: Int, unaligned: Long, more: (Bounds) -> Boolean
    ): BitBuffer {
        val root = rooted(bits, size)
        val length: Long
        if (fixed(root)) {
            length = root.max!!
            if (length > unaligned) {
                bits.skipToOctet()
            }
        } else {
            length = consumeFragmentedLength(bits, root)
            if (fragments(length, root)) {
                return consumeFragments(bits, length, unitBits)
            }
            if (length > 0 && more(root)) {
                bits.skipToOctet()
            }
        }
        return bits.consume(toIntExact(length * unitBits))
    }

    // X.691 clause 17: an OCTET STRING of a fixed size of up to two octets is where it falls
    fun appendOctets(bits: BitBuffer, value: OctetString, size: Bounds) {
        val length = value.size.toLong()
        if (fragments(length, size)) {
            appendFragments(bits, size, BitBuffer.wrap(value.toByteArray()), length, 8)
            return
        }
        if (if (appendSize(bits, length, size)) length > 0 else length > 2) {
            bits.padToOctet()
        }
        bits.append(value.toByteArray())
    }

    fun consumeOctetString(bits: BitBuffer, size: Bounds): OctetString =
        OctetString(consumeItems(bits, size, 8, 2) { true }.toByteArray())

    // X.691 clause 16: a BIT STRING of a fixed size of up to sixteen bits is where it falls
    fun consumeBitString(bits: BitBuffer, size: Bounds): BitString {
        val content = consumeItems(bits, size, 1, 16) { true }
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
        if (if (appendSize(bits, length.toLong(), size)) length > 0 else length > 16) {
            bits.padToOctet()
        }
        bits.append(BitBuffer.wrap(octets).consume(length))
    }

    /** What generated code does for a type that no codec could be written for. */
    fun unsupported(reason: String): Nothing = throw UnsupportedOperationException(reason)

    // A string of a type that isn't a known-multiplier type: UTF-8 octets after their length, and
    // the size constraint doesn't count
    fun consumeUtf8(bits: BitBuffer): String =
        utf8Text(consumeOpenType(bits).toByteArray())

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
     * A string of a known-multiplier type (X.691 30.5).  One of a fixed size begins at an octet if
     * it has more than 16 bits (30.5.6), and one with a length if it may have 16 bits or more
     * (30.5.7).
     *
     * @param bitsPerCharacter A power of two
     * @param permitted The permitted characters if a character is sent as its position among
     *     them, or null if it is sent as its own value
     */
    fun consumeKnownMultiplier(bits: BitBuffer, size: Bounds, bitsPerCharacter: Int, permitted: String?): String {
        // Characters with no bits aren't sent in fragments
        if (bitsPerCharacter == 0) {
            return UperRuntime.consumeCharacters(bits, consumeSize(bits, size, Long.MAX_VALUE) { false }, 0, permitted)
        }
        val content = consumeItems(bits, size, bitsPerCharacter, 16L / bitsPerCharacter) { root ->
            val max = root.max
            max == null || max * bitsPerCharacter >= 16
        }
        return UperRuntime.consumeCharacters(content, (content.length / bitsPerCharacter).toLong(), bitsPerCharacter,
            permitted)
    }

    /**
     * @param permitted The permitted characters, or null for the whole of IA5String
     * @param numbered Whether a character is sent as its position among the permitted ones
     */
    fun appendKnownMultiplier(
        bits: BitBuffer, text: String, size: Bounds, bitsPerCharacter: Int, permitted: String?, numbered: Boolean,
        type: String
    ) {
        val length = UperRuntime.characters(text, bitsPerCharacter, permitted).size.toLong()
        val max = size.max
        if (fragments(length, size) && bitsPerCharacter > 0) {
            val content = BitBuffer()
            UperRuntime.appendCharacters(content, text, bitsPerCharacter, permitted, numbered, type)
            appendFragments(bits, size, content, length, bitsPerCharacter)
            return
        }
        if (!appendSize(bits, length, size)) {
            if (length * bitsPerCharacter > 16) {
                bits.padToOctet()
            }
        } else if (length > 0 && (!size.contains(length) || max == null || max * bitsPerCharacter >= 16)) {
            bits.padToOctet()
        }
        UperRuntime.appendCharacters(bits, text, bitsPerCharacter, permitted, numbered, type)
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
     * TIME or a useful time type (X.691 32), ALIGNED: as the type of the row [main] of Table 2, with [date]
     * and [time] the rows of its date and time, or with [main] 0 as MIXED-ENCODING (32.11).
     *
     * @param digits The digits of the fraction of a time with one
     */
    fun consumeTime(bits: BitBuffer, main: Int, date: Int, time: Int, digits: Int, type: String): String =
        TimePer(true).consume(bits, main, date, time, digits, type)

    fun appendTime(bits: BitBuffer, value: String, main: Int, date: Int, time: Int, digits: Int, type: String) =
        TimePer(true).append(bits, value, main, date, time, digits, type)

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
