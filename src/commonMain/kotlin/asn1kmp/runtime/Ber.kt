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

/** What reads and writes the values of a type in BER: the generated codec of the type. */
interface BerType<T> {
    fun decodeBer(bits: BitBuffer): T
    fun encodeBer(bits: BitBuffer, value: T)
}

/**
 * BER (X.690) with the generated codec of a type.  It writes definite lengths, primitive strings
 * and the fewest octets, as DER does apart from the order of a SET OF, whose items stay in the
 * order of the value, and reads any BER.  Der writes and reads DER.
 */
object Ber {

    fun <T> decode(type: BerType<T>, bytes: ByteArray): T = type.decodeBer(BitBuffer.wrap(bytes))

    /** Decodes with a trace: the value, and where its parts are in the octets */
    fun <T> trace(type: BerType<T>, bytes: ByteArray): Pair<T, List<Trace.Span>> = Trace.of(bytes) { type.decodeBer(it) }

    fun <T> encode(type: BerType<T>, value: T): ByteArray {
        val bits = BitBuffer()
        type.encodeBer(bits, value)
        return bits.toByteArray()
    }

    fun <T> decodeHex(type: BerType<T>, hex: String): T = decode(type, hex.hexToBytes())

    fun <T> encodeHex(type: BerType<T>, value: T): String = encode(type, value).toHex()
}

/**
 * DER (X.690 clauses 10 and 11) with the generated BER codec of a type.  It writes what Ber
 * writes with the items of a SET OF in the order of their encodings, and refuses to read BER in
 * another form: indefinite lengths and lengths in more octets than needed, strings in pieces, a
 * BOOLEAN that isn't 00 or FF, numbers in more octets than needed, unused bits that aren't zero,
 * and octets after the value.
 */
object Der {

    fun <T> decode(type: BerType<T>, bytes: ByteArray): T {
        val bits = BitBuffer.wrap(bytes)
        bits.strict = true
        val value = type.decodeBer(bits)
        require(bits.isEmpty) { "${bits.length / 8} octets after the value" }
        return value
    }

    /** Decodes with a trace: the value, and where its parts are in the octets */
    fun <T> trace(type: BerType<T>, bytes: ByteArray): Pair<T, List<Trace.Span>> =
        Trace.of(bytes, strict = true) { type.decodeBer(it) }

    fun <T> encode(type: BerType<T>, value: T): ByteArray {
        val bits = BitBuffer()
        bits.strict = true
        type.encodeBer(bits, value)
        return bits.toByteArray()
    }

    fun <T> decodeHex(type: BerType<T>, hex: String): T = decode(type, hex.hexToBytes())

    fun <T> encodeHex(type: BerType<T>, value: T): String = encode(type, value).toHex()
}

/**
 * What generated BER codecs call: the steps that are the same for every type.  A tag is a number
 * with its class above its 32 low bits, eg APPLICATION or 3L.
 */
object BerRuntime {

    const val UNIVERSAL = 0L
    const val APPLICATION = 1L shl 32
    const val CONTEXT = 2L shl 32
    const val PRIVATE = 3L shl 32

    /** The tag of a buffer with nothing left */
    const val NONE = -1L

    private const val INDEFINITE = -1L

    private class Header(val tag: Long, val constructed: Boolean, val length: Long)

    fun tagText(tag: Long): String {
        if (tag == NONE) return "the end"
        val number = tag and 0xFFFFFFFFL
        return when (tag ushr 32) {
            0L -> "[UNIVERSAL $number]"
            1L -> "[APPLICATION $number]"
            2L -> "[$number]"
            else -> "[PRIVATE $number]"
        }
    }

    // Identifier octets, X.690 8.1.2: the class, whether the encoding is constructed, and the
    // number if under 31, otherwise in the octets that follow, seven bits to an octet
    private fun appendIdentifier(bits: BitBuffer, tag: Long, constructed: Boolean) {
        val leading = ((tag ushr 32) shl 6) or (if (constructed) 0x20L else 0L)
        val number = tag and 0xFFFFFFFFL
        if (number < 31) {
            bits.append(leading or number, 8)
            return
        }
        bits.append(leading or 0x1F, 8)
        var groups = 1
        while ((number ushr (7 * groups)) != 0L) {
            groups++
        }
        for (i in groups - 1 downTo 0) {
            val group = (number ushr (7 * i)) and 0x7F
            bits.append(if (i == 0) group else group or 0x80, 8)
        }
    }

    // Length octets, X.690 8.1.3, in the definite form with the fewest octets
    private fun appendLength(bits: BitBuffer, length: Long) {
        if (length < 128) {
            bits.append(length, 8)
            return
        }
        val octets = Octets.unsigned(length)
        bits.append(0x80L or octets.size.toLong(), 8)
        bits.append(octets)
    }

    private fun consumeHeader(bits: BitBuffer): Header {
        val at = bits.position
        val header = readHeader(bits)
        bits.readSince(at)
        return header
    }

    private fun readHeader(bits: BitBuffer): Header {
        val first = bits.consumeLong(8)
        var number = first and 0x1F
        if (number == 31L) {
            number = 0
            do {
                val octet = bits.consumeLong(8)
                require(number ushr 25 == 0L) { "A tag number is too large" }
                number = (number shl 7) or (octet and 0x7F)
            } while ((octet and 0x80) != 0L)
        }
        val tag = ((first ushr 6) shl 32) or number
        val constructed = (first and 0x20) != 0L
        val length = bits.consumeLong(8)
        return when {
            length < 128 -> Header(tag, constructed, length)
            length == 128L -> {
                require(constructed) { "${tagText(tag)} has an indefinite length and isn't constructed" }
                require(!bits.strict) { "${tagText(tag)} has an indefinite length, which isn't DER" }
                Header(tag, true, INDEFINITE)
            }
            else -> {
                val octets = bits.consumeBytes((length and 0x7F).toInt())
                val value = Octets.unsignedValue(octets)
                // X.690 10.1: the length in the fewest octets
                require(!bits.strict || (value >= 128 && octets[0] != 0.toByte())) {
                    "${tagText(tag)} has its length in more octets than DER allows"
                }
                Header(tag, constructed, value)
            }
        }
    }

    // X.690 8.3.2: a number in the fewest octets, in BER as in DER
    private fun fewest(bits: BitBuffer, content: ByteArray, type: String) {
        require(content.size < 2 || !((content[0] == 0.toByte() && content[1] >= 0) ||
                (content[0] == (-1).toByte() && content[1] < 0))) { "$type has a number in more octets than it needs" }
    }

    // The number of octets of the encoding that starts at an octet of the buffer, which stays
    private fun encodingOctets(bits: BitBuffer, from: Int): Int {
        var at = from
        if ((bits.peekOctet(at++) and 0x1F) == 31) {
            while ((bits.peekOctet(at++) and 0x80) != 0) {
                // The octets of a tag number
            }
        }
        val length = bits.peekOctet(at++)
        if (length < 128) {
            return at - from + length
        }
        if (length == 128) {
            return at - from + contentOctets(bits, at) + 2
        }
        var octets = 0L
        repeat(length and 0x7F) {
            octets = (octets shl 8) or bits.peekOctet(at++).toLong()
            require(octets <= Int.MAX_VALUE) { "A length is too large" }
        }
        return at - from + octets.toInt()
    }

    // The number of octets up to the end-of-contents octets of an indefinite length
    private fun contentOctets(bits: BitBuffer, from: Int): Int {
        var at = from
        while (bits.peekOctet(at) != 0 || bits.peekOctet(at + 1) != 0) {
            at += encodingOctets(bits, at)
        }
        return at - from
    }

    private fun content(bits: BitBuffer, header: Header): BitBuffer {
        if (header.length != INDEFINITE) {
            return bits.consume(toIntExact(header.length * 8))
        }
        val content = bits.consume(contentOctets(bits, 0) * 8)
        bits.consume(16)
        return content
    }

    private fun expect(header: Header, tag: Long, type: String) {
        require(header.tag == tag) { "$type has the tag ${tagText(tag)}, and ${tagText(header.tag)} was read" }
    }

    /** The tag of the next encoding, which stays, or NONE at the end of the buffer. */
    fun peekTag(bits: BitBuffer): Long {
        if (bits.isEmpty) return NONE
        val first = bits.peekOctet(0)
        var number = (first and 0x1F).toLong()
        if (number == 31L) {
            number = 0
            var at = 1
            do {
                val octet = bits.peekOctet(at++)
                number = (number shl 7) or (octet and 0x7F).toLong()
            } while ((octet and 0x80) != 0)
        }
        return ((first ushr 6).toLong() shl 32) or number
    }

    /** The contents of a constructed encoding, as a buffer to read what is in it from. */
    fun enter(bits: BitBuffer, tag: Long, type: String): BitBuffer {
        val header = consumeHeader(bits)
        expect(header, tag, type)
        require(header.constructed) { "$type isn't a constructed encoding" }
        return content(bits, header)
    }

    /** After the last thing that this version knows was read from the contents. */
    fun leave(content: BitBuffer, type: String) {
        if (!content.isEmpty) content.readRest()
        require(content.isEmpty) { "$type has ${content.length / 8} octets after its last component" }
    }

    /** Reads past an encoding. */
    fun skip(bits: BitBuffer) {
        bits.consume(encodingOctets(bits, 0) * 8)
    }

    /** Reads past what a later version of a type added after its last component. */
    fun skipRest(content: BitBuffer) {
        content.consume(content.length)
    }

    fun isEmpty(bits: BitBuffer): Boolean = bits.isEmpty

    /**
     * The value of an open type, which is an encoding with its tag and length, as a buffer to
     * read the value from.
     */
    fun consumeOpenType(bits: BitBuffer): BitBuffer = bits.consume(encodingOctets(bits, 0) * 8)

    /** @param content The encoding of the value */
    fun appendOpenType(bits: BitBuffer, content: BitBuffer) = bits.append(content)

    fun appendConstructed(bits: BitBuffer, tag: Long, content: BitBuffer) {
        appendIdentifier(bits, tag, true)
        appendLength(bits, content.length / 8L)
        bits.append(content)
    }

    /**
     * A buffer for the contents of a constructed encoding, whose length comes before them.
     *
     * @param outer The buffer that the contents are appended to in the end, which says whether
     *     they are DER
     */
    fun buffer(outer: BitBuffer): BitBuffer = BitBuffer().also { it.strict = outer.strict }

    /**
     * A SET OF, whose items DER has in the order of their encodings (X.690 11.6): compared as
     * octet strings, the shorter one as if it had zeros after it.  BER leaves them as they are.
     *
     * @param content The encodings of the items, one after the other
     */
    fun appendSetOf(bits: BitBuffer, tag: Long, content: BitBuffer) {
        if (!bits.strict) {
            appendConstructed(bits, tag, content)
            return
        }
        val items = encodings(content)
        items.sortWith { a, b ->
            var difference = 0
            var i = 0
            while (difference == 0 && i < maxOf(a.size, b.size)) {
                difference = (if (i < a.size) a[i].toInt() and 0xFF else 0) - (if (i < b.size) b[i].toInt() and 0xFF else 0)
                i++
            }
            difference
        }
        val sorted = BitBuffer()
        items.forEach { sorted.append(it) }
        appendConstructed(bits, tag, sorted)
    }

    /**
     * A SET whose order in DER isn't known until the value is: one with an untagged CHOICE, which
     * goes where the tag of its alternative puts it (X.690 10.3), or an open type.  DER has the
     * components in the order of their tags, and so does BER here, as for any other SET.
     *
     * @param content The encodings of the components, one after the other
     */
    fun appendSet(bits: BitBuffer, tag: Long, content: BitBuffer) {
        val sorted = BitBuffer()
        encodings(content).sortedBy { peekTag(BitBuffer.wrap(it)) }.forEach { sorted.append(it) }
        appendConstructed(bits, tag, sorted)
    }

    /**
     * The contents of a SET such as appendSet writes, in the order the codec reads them in, which
     * places an untagged CHOICE by its least tag.  BER may send the components in any order.
     *
     * @param places Pairs of a tag and the place of the component that begins with it.  An encoding
     *     with another tag, eg an open type or an addition of a later version, goes last.
     */
    fun orderSet(content: BitBuffer, places: LongArray): BitBuffer {
        val components = encodings(content)
        val ordered = components.sortedBy { place(peekTag(BitBuffer.wrap(it)), places) }
        if (ordered.indices.all { ordered[it] === components[it] }) return content
        val joined = BitBuffer()
        ordered.forEach { joined.append(it) }
        return BitBuffer.wrap(joined.toByteArray()).also { it.strict = content.strict }
    }

    private fun place(tag: Long, places: LongArray): Long {
        for (i in places.indices step 2) {
            if (places[i] == tag) return places[i + 1]
        }
        return Long.MAX_VALUE
    }

    // The encodings one after the other in a buffer, which stays
    private fun encodings(content: BitBuffer): MutableList<ByteArray> {
        val encodings = ArrayList<ByteArray>()
        val rest = BitBuffer.wrap(content.toByteArray())
        while (!rest.isEmpty) {
            encodings.add(rest.consumeBytes(encodingOctets(rest, 0)))
        }
        return encodings
    }

    /** The contents of an OCTET STRING that are the encoding of a value (CONTAINING). */
    fun enterContained(bits: BitBuffer, tag: Long, type: String): BitBuffer =
        BitBuffer.wrap(join(consumeString(bits, tag, type))).tracedAfter(bits)

    /** The contents of a BIT STRING that are the encoding of a value, which is whole octets. */
    fun enterContainedBits(bits: BitBuffer, tag: Long, type: String): BitBuffer {
        val pieces = consumeString(bits, tag, type, UNIVERSAL or 3)
        require(pieces.all { it.isNotEmpty() && it[0] == 0.toByte() }) {
            "The BIT STRING of $type doesn't contain whole octets"
        }
        return BitBuffer.wrap(join(pieces.map { it.copyOfRange(1, it.size) })).tracedAfter(bits)
    }

    fun appendContained(bits: BitBuffer, tag: Long, content: BitBuffer) = appendPrimitive(bits, tag, content.toByteArray())

    fun appendContainedBits(bits: BitBuffer, tag: Long, content: BitBuffer) =
        appendPrimitive(bits, tag, byteArrayOf(0) + content.toByteArray())

    private fun appendPrimitive(bits: BitBuffer, tag: Long, content: ByteArray) {
        appendIdentifier(bits, tag, false)
        appendLength(bits, content.size.toLong())
        bits.append(content)
    }

    private fun consumePrimitive(bits: BitBuffer, tag: Long, type: String): ByteArray {
        val header = consumeHeader(bits)
        expect(header, tag, type)
        require(!header.constructed) { "$type is a constructed encoding" }
        return bits.consumeBytes(toIntExact(header.length))
    }

    // The contents of a string, which may be in pieces (X.690 8.7.3): those of each piece in order.
    // A piece has the universal tag of OCTET STRING, or of BIT STRING, whatever the tag of the
    // string (8.6.4.1 and 8.7.3.2, NOTE 2; 8.23.3)
    private fun pieces(bits: BitBuffer, header: Header, piece: Long, into: MutableList<ByteArray>) {
        require(!header.constructed || !bits.strict) { "A string in pieces isn't DER" }
        if (!header.constructed) {
            into.add(bits.consumeBytes(toIntExact(header.length)))
            return
        }
        val content = content(bits, header)
        while (!content.isEmpty) {
            val inner = consumeHeader(content)
            require(inner.tag == piece) { "A piece of a string has the tag ${tagText(inner.tag)}, not ${tagText(piece)}" }
            pieces(content, inner, piece, into)
        }
    }

    private fun consumeString(bits: BitBuffer, tag: Long, type: String, piece: Long = UNIVERSAL or 4): List<ByteArray> {
        val header = consumeHeader(bits)
        expect(header, tag, type)
        return ArrayList<ByteArray>().also { pieces(bits, header, piece, it) }
    }

    private fun join(pieces: List<ByteArray>): ByteArray {
        if (pieces.size == 1) return pieces[0]
        val all = ByteArray(pieces.sumOf { it.size })
        var at = 0
        for (piece in pieces) {
            piece.copyInto(all, at)
            at += piece.size
        }
        return all
    }

    // X.690 8.3: two's complement in the fewest octets
    fun consumeInteger(bits: BitBuffer, tag: Long, type: String): Long {
        val content = consumePrimitive(bits, tag, type)
        require(content.isNotEmpty()) { "$type has no contents octets" }
        fewest(bits, content, type)
        return Octets.signedValue(content)
    }

    fun appendInteger(bits: BitBuffer, tag: Long, number: Long) = appendPrimitive(bits, tag, Octets.signed(number))

    /** An INTEGER of any size. */
    fun consumeBigInteger(bits: BitBuffer, tag: Long, type: String): BigInt {
        val content = consumePrimitive(bits, tag, type)
        require(content.isNotEmpty()) { "$type has no contents octets" }
        fewest(bits, content, type)
        return BigInt.fromTwosComplement(content)
    }

    fun appendBigInteger(bits: BitBuffer, tag: Long, number: BigInt) = appendPrimitive(bits, tag, number.toByteArray())

    /** A number of up to 2^64 - 1. */
    fun consumeUnsigned(bits: BitBuffer, tag: Long, type: String): ULong {
        val content = consumePrimitive(bits, tag, type)
        require(content.isNotEmpty() && content[0] >= 0 && (content.size <= 8 || (content.size == 9 && content[0] == 0.toByte()))) {
            "$type isn't a number from 0 to 2^64 - 1"
        }
        var value = 0UL
        for (octet in content) {
            value = (value shl 8) or (octet.toLong() and 0xFF).toULong()
        }
        return value
    }

    fun appendUnsigned(bits: BitBuffer, tag: Long, number: ULong) {
        var count = 8
        while (count > 1 && (number shr ((count - 1) * 8)) == 0UL) {
            count--
        }
        // An octet of zeros keeps a number with its top bit set from being negative
        val sign = if ((number shr (count * 8 - 1)) and 1UL == 1UL) 1 else 0
        appendPrimitive(bits, tag, ByteArray(count + sign) {
            if (it < sign) 0 else (number shr ((count + sign - 1 - it) * 8)).toByte()
        })
    }

    fun consumeBoolean(bits: BitBuffer, tag: Long, type: String): Boolean {
        val content = consumePrimitive(bits, tag, type)
        require(content.size == 1) { "$type has ${content.size} contents octets" }
        require(!bits.strict || content[0] == 0.toByte() || content[0] == (-1).toByte()) { "$type is neither 00 nor FF" }
        return content[0] != 0.toByte()
    }

    fun appendBoolean(bits: BitBuffer, tag: Long, value: Boolean) =
        appendPrimitive(bits, tag, byteArrayOf(if (value) 0xFF.toByte() else 0))

    fun consumeNull(bits: BitBuffer, tag: Long, type: String) {
        require(consumePrimitive(bits, tag, type).isEmpty()) { "$type has contents octets" }
    }

    fun appendNull(bits: BitBuffer, tag: Long) = appendPrimitive(bits, tag, ByteArray(0))

    // X.690 8.4: the value of the item as an INTEGER
    fun <T : Asn1Enumerated> consumeEnumerated(bits: BitBuffer, tag: Long, items: List<T>, type: String): T {
        val number = consumeInteger(bits, tag, type)
        return items.firstOrNull { it.number == number }
            ?: throw IllegalArgumentException("$type has no item with the value $number")
    }

    fun appendEnumerated(bits: BitBuffer, tag: Long, value: Asn1Enumerated) = appendInteger(bits, tag, value.number)

    fun consumeOctetString(bits: BitBuffer, tag: Long, type: String): OctetString =
        OctetString(join(consumeString(bits, tag, type)))

    fun appendOctetString(bits: BitBuffer, tag: Long, value: OctetString) = appendPrimitive(bits, tag, value.toByteArray())

    /** ANY of X.208: the next encoding as it is, whatever its tag. */
    fun consumeAny(bits: BitBuffer): OctetString = OctetString(bits.consume(encodingOctets(bits, 0) * 8).toByteArray())

    fun appendAny(bits: BitBuffer, value: OctetString, type: String) {
        val octets = value.toByteArray()
        require(octets.isNotEmpty()) { "$type has no octets: an ANY is the encoding of a value" }
        bits.append(octets)
    }

    /**
     * X.690 8.6: the number of unused bits of the last octet, then the bits.
     *
     * @param namedSize The size a value with named bits is filled up to with the trailing zero
     *     bits that weren't sent, or 0
     */
    fun consumeBitString(bits: BitBuffer, tag: Long, namedSize: Int, type: String): BitString {
        val pieces = consumeString(bits, tag, type, UNIVERSAL or 3)
        require(pieces.all { it.isNotEmpty() }) { "$type has no octet with its unused bits" }
        // X.690 8.6.4: whole octets in each piece but the last
        require(pieces.dropLast(1).all { it[0] == 0.toByte() }) { "$type has unused bits in a piece before the last" }
        // Zero pieces are the empty string (8.6.3)
        val unused = pieces.lastOrNull()?.get(0)?.toInt() ?: 0
        val octets = join(pieces.map { it.copyOfRange(1, it.size) })
        require(unused in 0..7 && unused <= octets.size * 8) { "$type has $unused unused bits in ${octets.size} octets" }
        require(!bits.strict || unused == 0 || (octets.last().toInt() and ((1 shl unused) - 1)) == 0) {
            "$type has unused bits that aren't zero"
        }
        val value = BitString(octets, octets.size * 8 - unused)
        return if (value.size < namedSize) value.resized(namedSize) else value
    }

    /** @param named Whether the type has named bits, so that trailing zero bits aren't sent */
    fun appendBitString(bits: BitBuffer, tag: Long, value: BitString, named: Boolean) {
        var length = value.size
        if (named) {
            while (length > 0 && !value[length - 1]) {
                length--
            }
        }
        val octets = value.resized(length).toByteArray()
        appendPrimitive(bits, tag, ByteArray(octets.size + 1) {
            if (it == 0) (octets.size * 8 - length).toByte() else octets[it - 1]
        })
    }

    /** A character string, as UTF-8. */
    fun consumeText(bits: BitBuffer, tag: Long, type: String): String =
        utf8Text(join(consumeString(bits, tag, type)))

    fun appendText(bits: BitBuffer, tag: Long, text: String) = appendPrimitive(bits, tag, text.encodeToByteArray())

    /**
     * A string type whose characters have a fixed number of octets (X.690 8.23): 2 for BMPString,
     * 4 for UniversalString, and 1 for TeletexString and the others of before Unicode, which are
     * taken as ISO 8859-1.
     */
    fun consumeWideText(bits: BitBuffer, tag: Long, octets: Int, type: String): String {
        val content = join(consumeString(bits, tag, type))
        require(content.size % octets == 0) { "$type has ${content.size} octets, which isn't whole characters" }
        val text = StringBuilder()
        for (i in content.indices step octets) {
            var point = 0L
            for (j in 0 until octets) {
                point = (point shl 8) or (content[i + j].toLong() and 0xFF)
            }
            // TeletexString and the others of one octet are ISO 8859-1, all of whose octets are characters
            text.appendUcs(point)
        }
        return text.toString()
    }

    fun appendWideText(bits: BitBuffer, tag: Long, text: String, octets: Int) {
        val content = ArrayList<Byte>()
        var i = 0
        while (i < text.length) {
            var point = text[i++].code
            // Four octets hold a character that a String has in two parts
            if (octets == 4 && point in 0xD800..0xDBFF && i < text.length && text[i].code in 0xDC00..0xDFFF) {
                point = 0x10000 + ((point - 0xD800) shl 10) + (text[i++].code - 0xDC00)
            }
            require(octets > 1 || point <= 0xFF) { "A string of one octet a character can't hold U+${point.toString(16)}" }
            for (j in octets - 1 downTo 0) {
                content.add((point ushr (j * 8)).toByte())
            }
        }
        appendPrimitive(bits, tag, content.toByteArray())
    }

    /** @return The arcs as numbers with dots, eg 2.999.12 */
    fun consumeObjectIdentifier(bits: BitBuffer, tag: Long, relative: Boolean, type: String): String =
        ObjectIdentifiers.text(consumePrimitive(bits, tag, type), relative, bits.strict)

    fun appendObjectIdentifier(bits: BitBuffer, tag: Long, arcs: String, relative: Boolean) =
        appendPrimitive(bits, tag, ObjectIdentifiers.octets(arcs, relative))

    /**
     * TIME or a useful time type (X.690 8.26): the value notation, less the characters that the
     * universal type of [kind] leaves out, in the canonical form of DER where the reader is strict
     * (11.9).  The value is in that form.
     */
    fun consumeTime(bits: BitBuffer, tag: Long, kind: Int, type: String): String {
        val text = TimeValue.notation(utf8Text(consumePrimitive(bits, tag, type)), kind)
        val canonical = TimeValue.canonical(text)
        require(!bits.strict || canonical == text) { "$type isn't in the canonical form of DER (X.690 11.9)" }
        return canonical
    }

    fun appendTime(bits: BitBuffer, tag: Long, kind: Int, value: String) =
        appendPrimitive(bits, tag, TimeValue.contents(TimeValue.canonical(value), kind).encodeToByteArray())

    /** REAL (X.690 8.5), whose contents are in the form of DER where the reader is strict (11.3). */
    fun consumeReal(bits: BitBuffer, tag: Long, type: String): Asn1Real = Reals.value(consumePrimitive(bits, tag, type), bits.strict)

    fun appendReal(bits: BitBuffer, tag: Long, value: Asn1Real) = appendPrimitive(bits, tag, Reals.octets(value))

    /** What generated code does for a type that no codec could be written for. */
    fun unsupported(reason: String): Nothing = throw UnsupportedOperationException(reason)
}
