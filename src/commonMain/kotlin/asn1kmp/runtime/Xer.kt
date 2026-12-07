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
 * An element of XML: its name and what it holds, text and elements in their order.  A value of a
 * string type may have elements in its text, the escapes of control characters (X.680 12.15.5),
 * eg ab<bel/>c.  Two are equal if they have the same name and content.
 */
class XmlElement(val name: String, val parts: List<Any> = emptyList()) {

    /** An element with the text, or nothing if the text is empty */
    constructor(name: String, text: String) : this(name, if (text.isEmpty()) emptyList() else listOf(text))

    /** The elements that it holds */
    val children: List<XmlElement> get() = parts.filterIsInstance<XmlElement>()

    /** The text that it holds, without the elements */
    val text: String get() = parts.filterIsInstance<String>().joinToString("")

    override fun equals(other: Any?): Boolean = other is XmlElement && name == other.name && parts == other.parts

    override fun hashCode(): Int = 31 * name.hashCode() + parts.hashCode()

    override fun toString(): String = XmlText.write(this)
}

/** What reads and writes the values of a type in XER: the generated codec of the type. */
interface XerType<T> {
    fun decodeXer(xml: XmlElement): T
    fun encodeXer(value: T): XmlElement
}

/**
 * XER with the generated codec of a type.  What is written is CANONICAL-XER as asn1c
 * writes it (ATS_CANONICAL_XER), with an empty-element tag for an element with nothing in it
 * (X.693 9.1.4).  What is read is BASIC-XER as well: white space between elements, a prolog,
 * comments, character references.
 */
object Xer {

    fun <T> decode(type: XerType<T>, text: String): T = type.decodeXer(XmlText.parse(text))

    fun <T> encode(type: XerType<T>, value: T): String = XmlText.write(type.encodeXer(value))
}

/**
 * What is wrong with an XER value, and the element that it is about, or null for XML that isn't
 * well formed.
 */
class XerException(message: String, val element: XmlElement? = null) : IllegalArgumentException(message)

/**
 * XML as XER has it: elements and text, with no namespaces, attributes (which are read past) or
 * document type.  The reader has no recursion, so that a value nested deep fails as any other.
 */
object XmlText {

    /** The deepest that elements may be nested */
    const val MAX_DEPTH = 2000

    // The names of the control characters as XER writes them (X.680 12.15.5), by their codes.
    // A TAB, a LF and a CR are written as they are, as asn1c writes them.
    private val CONTROLS = arrayOf("nul", "soh", "stx", "etx", "eot", "enq", "ack", "bel", "bs", null, null, "vt", "ff",
        null, "so", "si", "dle", "dc1", "dc2", "dc3", "dc4", "nak", "syn", "etb", "can", "em", "sub", "esc", "is4", "is3",
        "is2", "is1")

    private val CONTROL_CODES: Map<String, Char> = CONTROLS.withIndex()
        .filter { it.value != null }.associate { it.value!! to it.index.toChar() }

    /** The control character that an element with no content in a string stands for, or null */
    fun control(element: XmlElement): Char? = if (element.parts.isEmpty()) CONTROL_CODES[element.name] else null

    /** The XML of an element, in the form of CANONICAL-XER: no white space, no prolog. */
    fun write(element: XmlElement): String = StringBuilder().also { write(element, it) }.toString()

    private class Writing(val element: XmlElement) {
        var next = 0
    }

    private fun write(root: XmlElement, out: StringBuilder) {
        val stack = ArrayList<Writing>()
        fun open(element: XmlElement) {
            if (element.parts.isEmpty()) {
                out.append('<').append(element.name).append("/>")
            } else {
                out.append('<').append(element.name).append('>')
                stack.add(Writing(element))
            }
        }
        open(root)
        while (stack.isNotEmpty()) {
            val top = stack.last()
            if (top.next == top.element.parts.size) {
                out.append("</").append(top.element.name).append('>')
                stack.removeAt(stack.size - 1)
                continue
            }
            when (val part = top.element.parts[top.next++]) {
                is String -> escape(part, out)
                is XmlElement -> open(part)
            }
        }
    }

    private fun escape(text: String, out: StringBuilder) {
        for (c in text) {
            when {
                c == '&' -> out.append("&amp;")
                c == '<' -> out.append("&lt;")
                c == '>' -> out.append("&gt;")
                c.code < 32 && CONTROLS[c.code] != null -> out.append('<').append(CONTROLS[c.code]).append("/>")
                else -> out.append(c)
            }
        }
    }

    private class Reading(val name: String) {
        val parts = ArrayList<Any>()

        fun addText(text: String) {
            if (text.isEmpty()) return
            val last = parts.lastOrNull()
            if (last is String) parts[parts.size - 1] = last + text else parts.add(text)
        }
    }

    /** The element of an XML document. */
    fun parse(text: String): XmlElement {
        val reader = Reader(text)
        reader.misc()
        if (!reader.at("<") || reader.at("</") || reader.at("<!")) {
            reader.fail("Expected an element")
        }
        val root = reader.element()
        reader.misc()
        if (!reader.done()) {
            reader.fail("Expected nothing after the element")
        }
        return root
    }

    private class Reader(val text: String) {
        var i = if (text.startsWith("﻿")) 1 else 0

        fun done() = i >= text.length

        fun at(s: String) = text.startsWith(s, i)

        fun fail(message: String): Nothing {
            var line = 1
            var column = 1
            for (k in 0 until minOf(i, text.length)) {
                if (text[k] == '\n') {
                    line++
                    column = 1
                } else {
                    column++
                }
            }
            throw XerException("$message at line $line, column $column")
        }

        private fun skipPast(end: String, what: String) {
            val found = text.indexOf(end, i)
            if (found < 0) fail("$what isn't closed")
            i = found + end.length
        }

        // White space, comments and processing instructions, before and after the element
        fun misc() {
            while (!done()) {
                when {
                    text[i].isXmlSpace() -> i++
                    at("<?") -> skipPast("?>", "A processing instruction")
                    at("<!--") -> skipPast("-->", "A comment")
                    at("<!") -> fail("A document type isn't read")
                    else -> return
                }
            }
        }

        private fun name(): String {
            val start = i
            while (!done() && !text[i].isXmlSpace() && text[i] !in "/>=<&\"'") i++
            if (i == start) fail("Expected a name")
            return text.substring(start, i)
        }

        private fun spaces() {
            while (!done() && text[i].isXmlSpace()) i++
        }

        // The attributes, which XER doesn't have, are read past.  Whether the tag ends the element.
        private fun restOfTag(): Boolean {
            while (true) {
                spaces()
                if (done()) fail("A tag isn't closed")
                when {
                    at("/>") -> {
                        i += 2
                        return true
                    }
                    at(">") -> {
                        i++
                        return false
                    }
                    else -> {
                        name()
                        spaces()
                        if (!at("=")) fail("Expected = after the name of an attribute")
                        i++
                        spaces()
                        val quote = if (done()) ' ' else text[i]
                        if (quote != '"' && quote != '\'') fail("Expected the value of an attribute in quotes")
                        val end = text.indexOf(quote, i + 1)
                        if (end < 0) fail("The value of an attribute isn't closed")
                        i = end + 1
                    }
                }
            }
        }

        private fun reference(out: StringBuilder) {
            val end = text.indexOf(';', i)
            if (end < 0 || end - i > 12) fail("A reference isn't closed with ;")
            val name = text.substring(i + 1, end)
            when {
                name == "amp" -> out.append('&')
                name == "lt" -> out.append('<')
                name == "gt" -> out.append('>')
                name == "quot" -> out.append('"')
                name == "apos" -> out.append('\'')
                name.startsWith("#") -> {
                    val code = if (name.startsWith("#x")) name.substring(2).toIntOrNull(16) else name.substring(1).toIntOrNull()
                    if (code == null || code < 0 || code > 0x10FFFF || code in 0xD800..0xDFFF) fail("&$name; isn't a character")
                    if (code > 0xFFFF) {
                        val high = ((code - 0x10000) ushr 10) + 0xD800
                        val low = ((code - 0x10000) and 0x3FF) + 0xDC00
                        out.append(high.toChar()).append(low.toChar())
                    } else {
                        out.append(code.toChar())
                    }
                }
                else -> fail("&$name; isn't an entity of XML")
            }
            i = end + 1
        }

        private fun characters(): String {
            val out = StringBuilder()
            while (!done() && text[i] != '<') {
                if (text[i] == '&') reference(out) else out.append(text[i++])
            }
            return out.toString()
        }

        // An element and all that it holds, at a start tag
        fun element(): XmlElement {
            val stack = ArrayList<Reading>()
            var result: XmlElement? = null
            fun close(element: XmlElement) {
                if (stack.isEmpty()) result = element else stack.last().parts.add(element)
            }
            fun start() {
                i++
                val name = name()
                if (restOfTag()) {
                    close(XmlElement(name))
                } else {
                    if (stack.size >= MAX_DEPTH) fail("Elements are nested deeper than $MAX_DEPTH")
                    stack.add(Reading(name))
                }
            }
            start()
            while (result == null) {
                if (done()) fail("<${stack.last().name}> isn't closed")
                when {
                    at("</") -> {
                        i += 2
                        val name = name()
                        spaces()
                        if (!at(">")) fail("Expected > after </$name")
                        i++
                        val open = stack.removeAt(stack.size - 1)
                        if (open.name != name) fail("</$name> closes <${open.name}>")
                        close(XmlElement(open.name, open.parts.toList()))
                    }
                    at("<!--") -> skipPast("-->", "A comment")
                    at("<![CDATA[") -> {
                        val end = text.indexOf("]]>", i)
                        if (end < 0) fail("A CDATA section isn't closed")
                        stack.last().addText(text.substring(i + 9, end))
                        i = end + 3
                    }
                    at("<?") -> skipPast("?>", "A processing instruction")
                    at("<!") -> fail("A document type isn't read")
                    at("<") -> start()
                    else -> stack.last().addText(characters())
                }
            }
            return result
        }
    }

    private fun Char.isXmlSpace() = this == ' ' || this == '\t' || this == '\n' || this == '\r'
}

/** What generated XER codecs call: the steps that are the same for every type. */
object XerRuntime {

    /**
     * The last element that a step was given.  A failure that isn't an [XerException] is about
     * this one.  A host sets it to null before it reads a value.
     */
    var touched: XmlElement? = null

    private var keepOrder = false

    /**
     * What [write] gives with the items of each SET OF in the order of the value, as BASIC-XER may
     * have them (X.693 9.7 is for CANONICAL-XER): for a host that places the items of a decoded value,
     * which are in the order of their encoding, in its XER.
     */
    fun <R> inOrder(write: () -> R): R {
        keepOrder = true
        try {
            return write()
        } finally {
            keepOrder = false
        }
    }

    private fun blank(text: String) = text.all { it == ' ' || it == '\t' || it == '\n' || it == '\r' }

    // An element that holds elements: text between them can only be white space
    private fun structure(xml: XmlElement, type: String): List<XmlElement> {
        touched = xml
        if (!blank(xml.text)) throw XerException("$type has text where elements are expected: ${xml.text.trim()}", xml)
        return xml.children
    }

    private val GROUP = Regex("ext[0-9]+")

    /**
     * The components of a SEQUENCE or SET by their names, in any order.  With groups, the
     * components of an extension addition group may be in an element of their own, ext1, ext2, ...
     * as asn1c writes them, or with the others.  Elements that the type doesn't have, eg
     * additions of a later version, are read past.
     */
    fun members(xml: XmlElement, type: String, groups: Boolean = false): Map<String, XmlElement> {
        val members = HashMap<String, XmlElement>()
        fun add(element: XmlElement) {
            if (members.put(element.name, element) != null) {
                throw XerException("$type has <${element.name}> twice", xml)
            }
        }
        for (child in structure(xml, type)) {
            if (groups && GROUP.matches(child.name)) structure(child, type).forEach { add(it) } else add(child)
        }
        return members
    }

    fun required(members: Map<String, XmlElement>, name: String, xml: XmlElement, type: String): XmlElement {
        touched = xml
        return members[name] ?: throw XerException("$type has no $name", xml)
    }

    /** The one element of a CHOICE or of an open type value, which names what the value is. */
    fun single(xml: XmlElement, type: String): XmlElement =
        structure(xml, type).singleOrNull() ?: throw XerException("$type doesn't hold one element", xml)

    /**
     * The element of the value of an open type that is in an element OPEN_TYPE, the name of its type
     * where one is needed: in a string that contains it and as an item of a list (X.681 14.11).
     */
    fun openType(xml: XmlElement, type: String): XmlElement = openTypeItem(single(xml, type), type)

    /** The element of the value of an open type that is an item of a list, in its element OPEN_TYPE */
    fun openTypeItem(item: XmlElement, type: String): XmlElement {
        if (item.name != "OPEN_TYPE") throw XerException("$type holds <${item.name}> and not <OPEN_TYPE>", item)
        return single(item, type)
    }

    /** Fails for the element of a CHOICE that is none of its alternatives. */
    fun unknownAlternative(xml: XmlElement, name: String, type: String): Nothing =
        throw XerException("$type has no alternative $name", xml)

    /**
     * The items of a SEQUENCE OF or SET OF.  The items of a type whose value is an element, a
     * BOOLEAN, an ENUMERATED or a CHOICE, aren't in an element of their own (XMLValueList), so
     * that each is given in an element that holds it, as a component would be.
     */
    fun items(xml: XmlElement, type: String, valueList: Boolean): List<XmlElement> =
        structure(xml, type).let { items -> if (valueList) items.map { XmlElement("item", listOf(it)) } else items }

    /** The text of a string, with the control characters that elements stand for */
    fun string(xml: XmlElement, type: String): String {
        touched = xml
        val out = StringBuilder()
        for (part in xml.parts) {
            when (part) {
                is String -> out.append(part)
                is XmlElement -> out.append(XmlText.control(part)
                    ?: throw XerException("$type is a string and holds <${part.name}>", xml))
            }
        }
        return out.toString()
    }

    private fun scalar(xml: XmlElement, type: String): String {
        touched = xml
        if (xml.children.isNotEmpty()) throw XerException("$type holds an element where a value is expected", xml)
        return xml.text.trim()
    }

    fun long(xml: XmlElement, type: String): Long =
        scalar(xml, type).toLongOrNull() ?: throw XerException("$type is not a whole number: ${xml.text}", xml)

    /** A whole number of up to 2^64 - 1 */
    fun unsigned(xml: XmlElement, type: String): ULong = scalar(xml, type).toULongOrNull()
        ?: throw XerException("$type is not a whole number from 0 to 2^64 - 1: ${xml.text}", xml)

    /** A whole number of any size */
    fun bigInt(xml: XmlElement, type: String): BigInt =
        BigInt.parseOrNull(scalar(xml, type)) ?: throw XerException("$type is not a whole number: ${xml.text}", xml)

    // The name of the element with nothing in it that a BOOLEAN or ENUMERATED is (X.693 8.3.5, 8.3.7)
    private fun emptyElement(xml: XmlElement, type: String): String {
        val children = structure(xml, type)
        val child = children.singleOrNull()?.takeIf { it.parts.isEmpty() }
            ?: throw XerException("$type doesn't hold one element with nothing in it", xml)
        return child.name
    }

    fun boolean(xml: XmlElement, type: String): Boolean = when (emptyElement(xml, type)) {
        "true" -> true
        "false" -> false
        else -> throw XerException("$type is not <true/> or <false/>", xml)
    }

    /**
     * A REAL (X.680 21.6): a realnumber with or without a minus, an element for a special value,
     * or INF, -INF or NaN.  A realnumber is a value of base 10, or of base 2 where the type is
     * constrained to base 2 (X.680 21.8).
     *
     * @param base2 Whether the type has only values of base 2
     */
    fun real(xml: XmlElement, type: String, base2: Boolean = false): Asn1Real {
        touched = xml
        if (xml.children.isNotEmpty()) {
            return Asn1Real.of(when (emptyElement(xml, type)) {
                "PLUS-INFINITY" -> Double.POSITIVE_INFINITY
                "MINUS-INFINITY" -> Double.NEGATIVE_INFINITY
                "NOT-A-NUMBER" -> Double.NaN
                else -> throw XerException("$type is not <PLUS-INFINITY/>, <MINUS-INFINITY/> or <NOT-A-NUMBER/>", xml)
            })
        }
        return when (val text = xml.text.trim()) {
            "INF" -> Asn1Real.of(Double.POSITIVE_INFINITY)
            "-INF" -> Asn1Real.of(Double.NEGATIVE_INFINITY)
            "NaN" -> Asn1Real.of(Double.NaN)
            else -> try {
                if (!Reals.isNumber(text)) null
                else if (base2) Reals.parse(text)?.let { Asn1Real.of(it) }
                else Asn1Real.base10(text)
            } catch (e: IllegalArgumentException) {
                throw XerException("$type: ${e.message}: ${xml.text}", xml)
            } ?: throw XerException("$type is not a real number: ${xml.text}", xml)
        }
    }

    fun nullValue(xml: XmlElement, type: String) {
        touched = xml
        if (xml.children.isNotEmpty() || !blank(xml.text)) throw XerException("$type is NULL and holds something", xml)
    }

    /** The item of an ENUMERATED with the name of the element in it. */
    fun <T : Asn1Enumerated> enumerated(xml: XmlElement, items: List<T>, type: String): T {
        val name = emptyElement(xml, type)
        return items.firstOrNull { it.asn1Name == name } ?: throw XerException("$type has no item $name", xml)
    }

    private fun digits(xml: XmlElement, type: String): String {
        touched = xml
        if (xml.children.isNotEmpty()) throw XerException("$type holds an element where a value is expected", xml)
        return xml.text.filter { it != ' ' && it != '\t' && it != '\n' && it != '\r' }
    }

    /** The octets as hex, with white space between them (X.680 12.12) */
    fun octetString(xml: XmlElement, type: String): OctetString = try {
        OctetString.fromHex(digits(xml, type))
    } catch (e: IllegalArgumentException) {
        throw XerException("$type is not hex: ${xml.text}", xml)
    }

    /** The bits as 0 and 1 (X.680 12.11) */
    fun bitString(xml: XmlElement, type: String): BitString {
        val bits = digits(xml, type)
        if (!bits.all { it == '0' || it == '1' }) throw XerException("$type is not bits: ${xml.text}", xml)
        return BitString.fromBinaryString(bits)
    }

    /**
     * A BIT STRING with named bits, filled up to the size with the trailing zero bits that X.693
     * 9.3.2 leaves out.
     */
    fun bitString(xml: XmlElement, namedSize: Int, type: String): BitString =
        bitString(xml, type).let { if (it.size < namedSize) it.resized(namedSize) else it }

    /**
     * A string of one of the types of before Unicode, eg TeletexString or GeneralString, which
     * asn1c writes as the hex of its octets, an octet a character as in BER.
     */
    fun stringOfOctets(xml: XmlElement, type: String): String {
        val octets = octetString(xml, type).toByteArray()
        return CharArray(octets.size) { (octets[it].toInt() and 0xFF).toChar() }.concatToString()
    }

    fun stringOfOctets(name: String, text: String, type: String): XmlElement = XmlElement(name,
        ByteArray(text.length) {
            require(text[it].code <= 0xFF) { "$type can't hold U+${text[it].code.toString(16)}" }
            text[it].code.toByte()
        }.toHex())

    fun objectIdentifier(xml: XmlElement, relative: Boolean, type: String): String =
        objectIdentifierNumbers(scalar(xml, type), relative) { part ->
            throw XerException("$type is not an object identifier: $part has no number", xml)
        }

    // Writing

    fun boolean(name: String, value: Boolean) = XmlElement(name, listOf(XmlElement(value.toString())))

    /** A REAL in the form of CANONICAL-XER (X.693 9.2), with an element for a special value (8.3.8). */
    fun real(name: String, value: Asn1Real, base2: Boolean = false): XmlElement = when {
        value.isBase10 -> XmlElement(name, Reals.xerText(value))
        value.double.isNaN() -> XmlElement(name, listOf(XmlElement("NOT-A-NUMBER")))
        value.double == Double.POSITIVE_INFINITY -> XmlElement(name, listOf(XmlElement("PLUS-INFINITY")))
        value.double == Double.NEGATIVE_INFINITY -> XmlElement(name, listOf(XmlElement("MINUS-INFINITY")))
        else -> {
            require(base2 || value.double == 0.0) {
                "$name: $value is a value of base 2, which no realnumber denotes where the type isn't constrained to base 2 (X.680 21.8)"
            }
            XmlElement(name, Reals.xerText(value.double))
        }
    }

    fun enumerated(name: String, value: Asn1Enumerated) = XmlElement(name, listOf(XmlElement(value.asn1Name)))

    fun bitString(name: String, value: BitString) = XmlElement(name, value.toBinaryString())

    /** A BIT STRING with named bits, without its trailing zero bits (X.693 9.3.2) */
    fun namedBits(name: String, value: BitString) = XmlElement(name, value.toBinaryString().trimEnd('0'))

    /**
     * The items of a list whose items are values in elements of their own (XMLValueList): what
     * each holds, without the element that a component would be.
     */
    fun unwrapped(items: List<XmlElement>): List<XmlElement> = items.map { it.children.single() }

    /**
     * The items of a SET OF in the order of their XER (X.693 9.7), as asn1c sorts them: by the
     * octets of their UTF-8, a shorter one first where one begins the other.
     */
    fun sorted(items: List<XmlElement>): List<XmlElement> {
        if (keepOrder) return items
        val keyed = items.map { Pair(XmlText.write(it).encodeToByteArray(), it) }
        return keyed.sortedWith { a, b -> compareOctets(a.first, b.first) }.map { it.second }
    }

    private fun compareOctets(a: ByteArray, b: ByteArray): Int {
        for (i in 0 until minOf(a.size, b.size)) {
            val difference = (a[i].toInt() and 0xFF) - (b[i].toInt() and 0xFF)
            if (difference != 0) return difference
        }
        return a.size - b.size
    }

    /** What generated code does for a type that no codec could be written for. */
    fun unsupported(reason: String): Nothing = throw UnsupportedOperationException(reason)
}
