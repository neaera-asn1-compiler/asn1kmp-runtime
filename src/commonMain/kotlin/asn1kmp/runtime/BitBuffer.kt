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
 * Appendable bit buffer over a byte array, with the bits in the order they have on the wire: the
 * first bit is the most significant bit of the first byte.  Bits are appended at the end and
 * consumed from the start.  Consuming moves a position and copies nothing: the buffer that
 * [consume] returns is a view of the same array.
 */
class BitBuffer private constructor(
    private var data: ByteArray,
    // Index in data of the first bit that hasn't been consumed, and of the bit after the last
    private var start: Int,
    private var end: Int,
    // A view shares its array, and copies its bits before it is appended to
    private var view: Boolean
) {

    // Whether a view of the array has been handed out, so that the array can't be reused
    private var lent = false

    constructor() : this(ByteArray(INITIAL_BYTES), 0, 0, false)

    constructor(value: Long, numberOfBits: Int) : this() {
        append(value, numberOfBits)
    }

    val length: Int get() = end - start

    val isEmpty: Boolean get() = length == 0

    /**
     * Whether the buffer is for DER, which its views inherit: what is read from it has to be in
     * the one form that DER allows, and the items of a SET OF are written to it in the order of DER.
     */
    var strict: Boolean = false

    /** Where the parts of a value are recorded as it is read, which views inherit, or null */
    var trace: Trace? = null

    // The bit of the encoding that the array starts at, for the bits of content read into an array of its own
    private var origin = 0

    /** The bit of the encoding that is read next, from its start */
    val position: Int get() = origin + start

    /** Before a component or an alternative is read, with its name. */
    fun enter(name: String) {
        trace?.enter(".$name", position)
    }

    fun enterItem(index: Long) {
        trace?.enter("[$index]", position)
    }

    fun exit() {
        trace?.exit(position)
    }

    /** For a trace, the bits from a position to here as one read, eg the identifier and length of BER. */
    internal fun readSince(at: Int) {
        trace?.reading(at, position, position + length)
    }

    /** For a trace, the bits left as the last read, for what is found after a value. */
    internal fun readRest() {
        trace?.reading(position, position + length, position + length)
    }

    /** Has the trace of a buffer that the content was read from, the last bits read from it. */
    fun tracedAfter(outer: BitBuffer): BitBuffer {
        val traced = outer.trace ?: return this
        trace = traced
        origin = outer.position - length - start
        return this
    }

    // Room for more bits at the end, in an array of its own
    private fun ensureWritable(moreBits: Int) {
        if (view) {
            val length = length
            data = toByteArray().copyOf(maxOf(INITIAL_BYTES, (length + moreBits + 7) ushr 3))
            start = 0
            end = length
            view = false
            lent = false
        }
        val needed = (end + moreBits + 7) ushr 3
        if (needed > data.size) {
            data = data.copyOf(maxOf(needed, data.size * 2))
        }
    }

    /** Appends the least significant bits of the value, the most significant of them first. */
    fun append(value: Long, numberOfBits: Int) {
        require(numberOfBits in 0..64) { "numberOfBits is $numberOfBits, it has to be from 0 to 64" }
        ensureWritable(numberOfBits)
        var remaining = numberOfBits
        while (remaining > 0) {
            val free = 8 - (end and 7)
            val count = minOf(free, remaining)
            val bits = (value ushr (remaining - count)).toInt() and ((1 shl count) - 1)
            val at = end ushr 3
            data[at] = (data[at].toInt() or (bits shl (free - count))).toByte()
            end += count
            remaining -= count
        }
    }

    fun append(value: Boolean) = append(if (value) 1L else 0L, 1)

    fun append(value: ByteArray) = append(value, value.size * 8)

    /** Appends the last bits of the array. */
    fun append(value: ByteArray, numberOfBits: Int) {
        val arrayBits = value.size * 8
        require(numberOfBits in 0..arrayBits) {
            "numberOfBits is $numberOfBits but there are $arrayBits in the array"
        }
        ensureWritable(numberOfBits)
        var from = arrayBits - numberOfBits
        if ((end and 7) == 0 && (from and 7) == 0) {
            // Whole octets onto an octet boundary
            value.copyInto(data, end ushr 3, from ushr 3, value.size)
            end += numberOfBits
            return
        }
        var remaining = numberOfBits
        while (remaining > 0) {
            val count = minOf(remaining, 56)
            append(read(value, from, count), count)
            from += count
            remaining -= count
        }
    }

    /** Appends the bits of the other buffer, which keeps them. */
    fun append(other: BitBuffer) {
        var from = other.start
        var remaining = other.length
        while (remaining > 0) {
            val count = minOf(remaining, 56)
            append(read(other.data, from, count), count)
            from += count
            remaining -= count
        }
    }

    operator fun get(index: Int): Boolean {
        if (index < 0) {
            throw IndexOutOfBoundsException("bitIndex < 0: $index")
        }
        if (index >= length) {
            return false
        }
        val at = start + index
        return (data[at ushr 3].toInt() and (0x80 ushr (at and 7))) != 0
    }

    fun binaryString(): String = CharArray(length) { if (get(it)) '1' else '0' }.concatToString()

    override fun toString(): String = binaryString()

    /** The bits in whole bytes, the rest of the last byte zero. */
    fun toByteArray(): ByteArray = bytes(start, length)

    private fun bytes(from: Int, numberOfBits: Int): ByteArray {
        val count = (numberOfBits + 7) ushr 3
        if ((from and 7) == 0) {
            val bytes = data.copyOfRange(from ushr 3, (from ushr 3) + count)
            // The bits after the last one may belong to the buffer this is a view of
            val partial = numberOfBits and 7
            if (partial != 0) {
                bytes[count - 1] = (bytes[count - 1].toInt() and (0xFF shl (8 - partial))).toByte()
            }
            return bytes
        }
        val bytes = ByteArray(count)
        var at = from
        var remaining = numberOfBits
        for (i in 0 until count) {
            val bits = minOf(8, remaining)
            bytes[i] = (read(data, at, bits) shl (8 - bits)).toByte()
            at += bits
            remaining -= bits
        }
        return bytes
    }

    /** The bits as a number, the last bit the least significant. */
    fun toLong(): Long {
        require(length <= 64) { "Length > 64: $length" }
        return read(data, start, length)
    }

    fun hexString(): String = toByteArray().toHex()

    private fun need(numberOfBits: Int) {
        trace?.reading(position, position + numberOfBits, position + length)
        require(numberOfBits in 0..length) { "There are $length bits and $numberOfBits are needed" }
    }

    /** The first bits as a buffer of their own, which are removed from this one. */
    fun consume(numberOfBits: Int): BitBuffer {
        need(numberOfBits)
        val head = BitBuffer(data, start, start + numberOfBits, true)
        head.strict = strict
        head.trace = trace
        head.origin = origin
        start += numberOfBits
        lent = true
        return head
    }

    /**
     * Reads past the bits before the next octet, for the fields that aligned PER has at an octet.
     * The array of a view is that of the buffer it was taken from, and what aligned PER reads
     * from a view begins at an octet of it, so the octets are those of the array.
     */
    fun skipToOctet() {
        val padding = -start and 7
        need(padding)
        start += padding
    }

    /** Appends zero bits up to the next octet, for aligned PER. */
    fun padToOctet() = append(0L, -end and 7)

    /** An octet that starts a number of octets after the first bit.  Nothing is removed. */
    fun peekOctet(index: Int): Int {
        trace?.reading(position + index * 8, position + index * 8 + 8, position + length)
        require(index >= 0 && (index + 1) * 8 <= length) { "There are $length bits and octet $index is needed" }
        return read(data, start + index * 8, 8).toInt()
    }

    fun consumeBit(): Boolean {
        need(1)
        val bit = (data[start ushr 3].toInt() and (0x80 ushr (start and 7))) != 0
        start++
        return bit
    }

    /** The first bits as a number, the last of them the least significant.  They are removed. */
    fun consumeLong(numberOfBits: Int): Long {
        require(numberOfBits <= 64) { "numberOfBits > 64: $numberOfBits" }
        need(numberOfBits)
        val value = read(data, start, numberOfBits)
        start += numberOfBits
        return value
    }

    fun consumeBytes(numberOfBytes: Int): ByteArray {
        require(numberOfBytes in 0..(Int.MAX_VALUE / 8)) { "numberOfBytes is $numberOfBytes" }
        val numberOfBits = numberOfBytes * 8
        need(numberOfBits)
        val bytes = bytes(start, numberOfBits)
        start += numberOfBits
        return bytes
    }

    fun clear() {
        if (view || lent) {
            data = ByteArray(INITIAL_BYTES)
            view = false
            lent = false
        } else {
            data.fill(0, 0, (end + 7) ushr 3)
        }
        start = 0
        end = 0
    }

    companion object {
        private const val INITIAL_BYTES = 32

        /**
         * A buffer to read the array from.  It shares the array, which it doesn't change:
         * appending to it copies the bits first.
         */
        fun wrap(bytes: ByteArray): BitBuffer = BitBuffer(bytes, 0, bytes.size * 8, true)

        // Up to 64 bits of an array as a number, the first bit the most significant
        private fun read(array: ByteArray, position: Int, numberOfBits: Int): Long {
            var result = 0L
            var at = position
            var remaining = numberOfBits
            while (remaining > 0) {
                val available = 8 - (at and 7)
                val count = minOf(available, remaining)
                val bits = (array[at ushr 3].toInt() ushr (available - count)) and ((1 shl count) - 1)
                result = (result shl count) or bits.toLong()
                at += count
                remaining -= count
            }
            return result
        }
    }
}

/**
 * The order of the items of a SET OF in PER and OER: that of their encodings, each written alone,
 * compared as octets with zero bits and zero octets after the shorter one (X.691 22.1, X.696 31.8).
 * Items with the same encoding keep their order.
 */
class SetOfOrder {
    private val keys = ArrayList<ByteArray>()

    /** Adds the encoding of the next item. */
    fun add(key: BitBuffer) {
        keys.add(key.toByteArray())
    }

    /** The indexes of the items in the order they are written in. */
    fun indexes(): List<Int> = keys.indices.sortedWith { a, b -> compare(keys[a], keys[b]) }

    private fun compare(a: ByteArray, b: ByteArray): Int {
        for (i in 0 until maxOf(a.size, b.size)) {
            val difference = (if (i < a.size) a[i].toInt() and 0xFF else 0) - (if (i < b.size) b[i].toInt() and 0xFF else 0)
            if (difference != 0) return difference
        }
        return 0
    }
}
