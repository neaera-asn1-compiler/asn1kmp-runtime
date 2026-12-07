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

package asn1kmp.runtime.constraints

import asn1kmp.runtime.Asn1Enumerated
import asn1kmp.runtime.Asn1Real
import asn1kmp.runtime.BigInt
import asn1kmp.runtime.BitString
import asn1kmp.runtime.OctetString
import asn1kmp.runtime.Reals
import asn1kmp.runtime.TimeValue

/**
 * Factory of [Asn1Constraint]s.  Generated types build their CONSTRAINT with it.  It is a port of
 * the Constraints of the Java runtime, with the same descriptions and messages.
 */
object Constraints {

    private const val MAX_DESCRIPTION = 200

    /** A character of a string, the value a FROM constraint applies its constraint to. */
    private class Ch(val codePoint: Int)

    /**
     * A component of WITH COMPONENTS.
     *
     * @param constraint The value constraint, or null
     */
    class Component(val name: String, val constraint: Asn1Constraint?, val presence: Presence)

    /**
     * A value range.
     *
     * @param min The lower bound, or null for MIN
     * @param max The upper bound, or null for MAX
     */
    fun range(min: Long?, max: Long?): Asn1Constraint = Range(min, max, null)

    /**
     * A value range whose upper bound is past the range of a Long, eg 0..18446744073709551615.
     *
     * @param max The upper bound in digits
     */
    fun rangeUpTo(min: Long?, max: String): Asn1Constraint = Range(min, null, max)

    /**
     * A value range with bounds of any size, eg -9223372036854775809..0.
     *
     * @param min The lower bound in digits, or null for MIN
     * @param max The upper bound in digits, or null for MAX
     */
    fun wideRange(min: String?, max: String?): Asn1Constraint =
        WideRange(min?.let { BigInt.parse(it) }, max?.let { BigInt.parse(it) })

    /** A single INTEGER value. */
    fun value(value: Long): Asn1Constraint = Range(value, value, null)

    /**
     * A range of REAL values, in the order of X.680 51.4.2: MINUS-INFINITY, the numbers with -0
     * below 0, PLUS-INFINITY and NOT-A-NUMBER.
     *
     * @param min The lower bound, or null for MIN
     * @param max The upper bound, or null for MAX
     * @param minOpen Whether the lower bound is outside the range, as in 0<..1
     * @param maxOpen Whether the upper bound is outside the range, as in 0..<1
     */
    fun realRange(min: Double?, max: Double?, minOpen: Boolean, maxOpen: Boolean): Asn1Constraint =
        RealRange(min, max, minOpen, maxOpen)

    /** A single REAL value. */
    fun realValue(value: Double): Asn1Constraint = RealRange(value, value, false, false)

    /** A single ENUMERATED value. */
    fun name(name: String): Asn1Constraint =
        Single(name) { (it as? Asn1Enumerated)?.let { item -> item.asn1Name == name } }

    /** A single BOOLEAN value. */
    fun bool(expected: Boolean): Asn1Constraint =
        Single(if (expected) "TRUE" else "FALSE") { (it as? Boolean)?.let { actual -> actual == expected } }

    /** A single character string value.  Inside FROM, the characters of the string. */
    fun text(text: String): Asn1Constraint {
        val characters = codePoints(text)
        return Single(quote(text)) {
            when (it) {
                is Ch -> it.codePoint in characters
                is String -> it == text
                else -> null
            }
        }
    }

    /** The property settings of a time type, SETTINGS "..." (X.680 51.10). */
    fun settings(list: String): Asn1Constraint = Single("SETTINGS ${quote(list)}") {
        (it as? String)?.let { text -> time(text)?.hasSettings(list) == true }
    }

    /** A range of time points or of durations (X.680 51.11, 51.12). */
    fun timeRange(lower: String, upper: String): Asn1Constraint {
        val low = TimeValue.parse(lower)
        val high = TimeValue.parse(upper)
        return Single(quote(lower) + ".." + quote(upper)) {
            (it as? String)?.let { text -> time(text)?.let { value -> TimeValue.inRange(value, low, high) } == true }
        }
    }

    private fun time(text: String): TimeValue? = try {
        TimeValue.parse(text)
    } catch (e: IllegalArgumentException) {
        null
    }

    /** A single OCTET STRING or BIT STRING value written in hex, eg '00FF'H. */
    fun hex(hex: String): Asn1Constraint = Single("'$hex'H") {
        when (it) {
            is OctetString -> it.toHex().equals(hex, ignoreCase = true)
            is BitString -> it.toHex().equals(hex, ignoreCase = true)
            else -> null
        }
    }

    /** A single BIT STRING value written in binary, eg '0101'B. */
    fun bits(binary: String): Asn1Constraint =
        Single("'$binary'B") { (it as? BitString)?.let { bits -> bits.toBinaryString() == binary } }

    /** A single BIT STRING value written as the bits that are set, eg {} or {ripe, sweet}. */
    fun bitsSet(vararg indexes: Int): Asn1Constraint {
        val expected = indexes.distinct().sorted()
        return Single(expected.joinToString(", ", "{", "}")) {
            (it as? BitString)?.let { bits -> (0 until bits.size).filter { i -> bits[i] } == expected }
        }
    }

    /** A range of characters inside FROM, eg "0".."9". */
    fun chars(first: String, last: String): Asn1Constraint =
        chars(codePoints(first).first(), codePoints(last).first(), quote(first) + ".." + quote(last))

    private fun chars(lo: Int, hi: Int, text: String): Asn1Constraint =
        Single(text) { (it as? Ch)?.let { ch -> ch.codePoint in lo..hi } }

    private val NUMERIC_STRING: Asn1Constraint by lazy { From(text("0123456789 "), "NumericString") }
    private val PRINTABLE_STRING: Asn1Constraint by lazy {
        From(union(chars("A", "Z"), chars("a", "z"), chars("0", "9"), text(" '()+,-./:=?")), "PrintableString")
    }
    private val VISIBLE_STRING: Asn1Constraint by lazy { From(chars(0x20, 0x7E, "space..~"), "VisibleString") }
    private val IA5_STRING: Asn1Constraint by lazy { From(chars(0, 0x7F, "0..127"), "IA5String") }

    /** The characters of a NumericString: digits and space. */
    fun numericString(): Asn1Constraint = NUMERIC_STRING

    /** The characters of a PrintableString. */
    fun printableString(): Asn1Constraint = PRINTABLE_STRING

    /** The characters of a VisibleString: the printing characters of ASCII and space. */
    fun visibleString(): Asn1Constraint = VISIBLE_STRING

    /** The characters of an IA5String: ASCII. */
    fun ia5String(): Asn1Constraint = IA5_STRING

    /** SIZE (constraint), for strings and SEQUENCE OF. */
    fun size(constraint: Asn1Constraint): Asn1Constraint = Size(constraint)

    /** FROM (constraint), the permitted alphabet of a character string. */
    fun from(constraint: Asn1Constraint): Asn1Constraint = From(constraint, null)

    fun union(vararg alternatives: Asn1Constraint): Asn1Constraint =
        if (alternatives.size == 1) alternatives[0] else Union(alternatives.toList())

    /** An intersection, also of serial constraints such as (SIZE (8)) (ALL EXCEPT {}). */
    fun intersection(vararg parts: Asn1Constraint): Asn1Constraint =
        if (parts.size == 1) parts[0] else Intersection(parts.toList())

    fun except(included: Asn1Constraint, excluded: Asn1Constraint): Asn1Constraint = Except(included, excluded)

    fun allExcept(excluded: Asn1Constraint): Asn1Constraint = Except(null, excluded)

    /** A constraint with an extension marker: (root, ...) or (root, ..., additions). */
    fun extensible(root: Asn1Constraint, additions: Asn1Constraint? = null): Asn1Constraint =
        Extensible(root, additions)

    /**
     * The constraint of another type: a contained subtype, or the type a type is defined as.
     *
     * @param name The name of the type
     * @param declared Gives the constraint of the type, or null if it has none.  It is asked when
     *     a value is checked, since types may include each other.
     */
    fun includes(name: String, declared: () -> Asn1Constraint?): Asn1Constraint = Includes(name, declared)

    /** WITH COMPONENT (constraint), for the items of a SEQUENCE OF. */
    fun withComponent(constraint: Asn1Constraint): Asn1Constraint = WithComponent(constraint)

    /**
     * WITH COMPONENTS, for a SEQUENCE, SET or CHOICE.
     *
     * @param partial Whether the specification starts with "...", so that components that aren't
     *     listed aren't constrained
     */
    fun withComponents(partial: Boolean, vararg components: Component): Asn1Constraint =
        WithComponents(partial, components.toList())

    /**
     * The constraints written after the types of the components of a SEQUENCE, SET or CHOICE, eg
     * version Uint8 (3).  They are checked like a partial WITH COMPONENTS.
     */
    fun componentTypes(vararg components: Component): Asn1Constraint = WithComponents(true, components.toList())

    /** The constraint written after the item type of a SEQUENCE OF, eg SEQUENCE OF Uint8 (0..15). */
    fun itemType(constraint: Asn1Constraint): Asn1Constraint = WithComponent(constraint)

    fun component(name: String, constraint: Asn1Constraint?, presence: Presence = Presence.NONE): Component =
        Component(name, constraint, presence)

    fun component(name: String, presence: Presence): Component = Component(name, null, presence)

    /**
     * A constraint that is kept but can't be checked, eg CONTAINING or CONSTRAINED BY.
     *
     * @param text The constraint in ASN.1 notation
     */
    fun unchecked(text: String): Asn1Constraint = Single(text) { null }

    /** The message for an open type value with an id that its object set doesn't have. */
    fun unknownId(path: String, objectSet: String): String = "$path: the id isn't in the object set $objectSet"

    /** The message for an open type value of a type that its object set doesn't give the id. */
    fun wrongType(path: String, type: String, objectSet: String): String =
        "$path: $type isn't the type for the id in the object set $objectSet"

    internal fun message(path: String, value: Any?, constraint: Asn1Constraint): String =
        "$path: ${valueText(value) ?: "the value"} is not in (${abbreviate(constraint.describe())})"

    private fun abbreviate(text: String): String =
        if (text.length <= MAX_DESCRIPTION) text else text.substring(0, MAX_DESCRIPTION) + " ..."

    // The value in ASN.1 notation, or null for a structured value
    private fun valueText(value: Any?): String? = if (value !is Long) real(value)?.let { Reals.notation(it) }
        ?: plainText(value) else plainText(value)

    // The value of a REAL, which a type of its own holds, or null for another value
    private fun real(value: Any?): Asn1Real? {
        var current = value
        while (current is Asn1Checked) {
            val held = current.asn1Value
            if (held === current) break
            current = held
        }
        return current as? Asn1Real ?: (current as? Double)?.let { Asn1Real.of(it) }
    }

    private fun plainText(value: Any?): String? = when (val plain = plain(value)) {
        is Long, is ULong, is BigInt -> plain.toString()
        is Boolean -> plain.toString().uppercase()
        is String -> quote(plain)
        is Ch -> "the character " + quote(text(plain.codePoint))
        is OctetString -> "'${plain.toHex()}'H"
        is BitString -> "'${plain.toBinaryString()}'B"
        is Asn1Enumerated -> plain.asn1Name
        else -> null
    }

    private fun quote(text: String): String = "\"" + text + "\""

    // The value a constraint compares: a number, boolean, string or list rather than its type
    private fun plain(value: Any?): Any? {
        if (value is Long || value is String) return value
        var current = value
        while (current is Asn1Checked) {
            val held = current.asn1Value
            if (held === current) break
            current = held
        }
        return when (current) {
            is Int -> current.toLong()
            is Short -> current.toLong()
            is Byte -> current.toLong()
            // A number of any size is compared as a Long where it fits one
            is BigInt -> current.toLongOrNull() ?: current
            else -> current
        }
    }

    private fun codePoints(text: String): List<Int> {
        val points = ArrayList<Int>(text.length)
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (ch.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) {
                points.add(0x10000 + ((ch.code - 0xD800) shl 10) + (text[i + 1].code - 0xDC00))
                i += 2
            } else {
                points.add(ch.code)
                i++
            }
        }
        return points
    }

    private fun codePointCount(text: String): Int {
        var count = text.length
        for (i in 0 until text.length - 1) {
            if (text[i].isHighSurrogate() && text[i + 1].isLowSurrogate()) count--
        }
        return count
    }

    private fun text(codePoint: Int): String =
        if (codePoint < 0x10000) codePoint.toChar().toString()
        else charArrayOf((0xD800 + ((codePoint - 0x10000) shr 10)).toChar(),
            (0xDC00 + ((codePoint - 0x10000) and 0x3FF)).toChar()).concatToString()

    // Parentheses around a part that is itself a set operation
    private fun nested(constraint: Asn1Constraint): String {
        val compound = constraint is Union || constraint is Intersection || constraint is Except ||
                constraint is Extensible
        return if (compound) "(" + constraint.describe() + ")" else constraint.describe()
    }

    // beyond is the upper bound when it is past the range of a Long, and max is then null
    private class Range(val min: Long?, val max: Long?, val beyond: String?) : Asn1Constraint {
        private val lowest = min ?: Long.MIN_VALUE
        private val highest = max ?: Long.MAX_VALUE

        override fun permits(value: Long, strict: Boolean): Boolean = value >= lowest && value <= highest

        override fun permits(value: Any?, strict: Boolean): Boolean = when (val number = plain(value)) {
            is Long -> permits(number, strict)
            // A number past a Long is above every bound but one that is past a Long itself
            is ULong ->
                if (number <= Long.MAX_VALUE.toULong()) permits(number.toLong(), strict)
                else max == null && (beyond == null || beyond.length > 20 ||
                        beyond.toULongOrNull()?.let { number <= it } ?: true)
            // Past a Long on either side
            is BigInt ->
                if (number.isNegative) min == null
                else max == null && (beyond == null || BigInt.parseOrNull(beyond)?.let { number <= it } ?: true)
            else -> true
        }

        override fun describe(): String =
            if (min != null && min == max) min.toString()
            else "${min ?: "MIN"}..${beyond ?: max ?: "MAX"}"
    }

    private class WideRange(val min: BigInt?, val max: BigInt?) : Asn1Constraint {
        override fun permits(value: Long, strict: Boolean): Boolean = within(BigInt.of(value))

        override fun permits(value: Any?, strict: Boolean): Boolean = when (val number = plain(value)) {
            is Long -> within(BigInt.of(number))
            is ULong -> within(BigInt.of(number))
            is BigInt -> within(number)
            else -> true
        }

        private fun within(number: BigInt) = (min == null || number >= min) && (max == null || number <= max)

        override fun describe(): String = "${min ?: "MIN"}..${max ?: "MAX"}"
    }

    private class RealRange(val min: Double?, val max: Double?, val minOpen: Boolean, val maxOpen: Boolean) : Asn1Constraint {
        override fun permits(value: Any?, strict: Boolean): Boolean {
            // A value of base 10 is placed by the binary64 nearest it
            val number = real(value)?.double ?: return true
            val above = min?.let { Reals.compare(number, it) }
            val below = max?.let { Reals.compare(number, it) }
            return (above == null || above > 0 || (above == 0 && !minOpen)) && (below == null || below < 0 || (below == 0 && !maxOpen))
        }

        override fun permits(value: Long, strict: Boolean): Boolean = true

        override fun describe(): String =
            if (min != null && max != null && Reals.same(min, max) && !minOpen && !maxOpen) Reals.notation(min)
            else (min?.let { Reals.notation(it) } ?: "MIN") + (if (minOpen) "<" else "") + ".." +
                (if (maxOpen) "<" else "") + (max?.let { Reals.notation(it) } ?: "MAX")
    }

    // Whether a value is the single value, or null if the constraint doesn't apply to it
    private class Single(val text: String, val matcher: (Any?) -> Boolean?) : Asn1Constraint {
        override fun permits(value: Any?, strict: Boolean): Boolean = matcher(plain(value)) ?: true
        override fun describe(): String = text
        override fun toString(): String = text
    }

    private class Size(val constraint: Asn1Constraint) : Asn1Constraint {
        override fun permits(value: Any?, strict: Boolean): Boolean {
            val size = sizeOf(value)
            return size < 0 || constraint.permits(size, strict)
        }

        override fun describe(): String = "SIZE (" + constraint.describe() + ")"

        override fun check(value: Any?, path: String, strict: Boolean, violations: MutableList<String>) {
            if (!permits(value, strict)) {
                violations.add("$path: size ${sizeOf(value)} is not in (${abbreviate(describe())})")
            }
        }

        // -1 for a value that has no size
        private fun sizeOf(value: Any?): Long = when (val plain = plain(value)) {
            is List<*> -> plain.size.toLong()
            is OctetString -> plain.size.toLong()
            is BitString -> plain.size.toLong()
            is String -> codePointCount(plain).toLong()
            else -> -1
        }
    }

    // name is that of a character string type for its own alphabet, otherwise null
    private class From(val constraint: Asn1Constraint, val name: String?) : Asn1Constraint {
        override fun permits(value: Any?, strict: Boolean): Boolean = firstRefused(value, strict) == null

        override fun describe(): String = name ?: ("FROM (" + constraint.describe() + ")")

        override fun check(value: Any?, path: String, strict: Boolean, violations: MutableList<String>) {
            firstRefused(value, strict)?.let { violations.add(message(path, it, this)) }
        }

        // Whether each ASCII character is permitted, not strict and strict.  Worked out when first
        // asked, since an included type's constraint may not be there yet when this is built.
        private val ascii: Array<BooleanArray> by lazy {
            Array(2) { strict -> BooleanArray(128) { constraint.permits(Ch(it), strict == 1) } }
        }

        private fun firstRefused(value: Any?, strict: Boolean): Ch? {
            val string = plain(value) as? String ?: return null
            val table = ascii[if (strict) 1 else 0]
            var i = 0
            while (i < string.length) {
                val ch = string[i]
                val point: Int
                if (ch.isHighSurrogate() && i + 1 < string.length && string[i + 1].isLowSurrogate()) {
                    point = 0x10000 + ((ch.code - 0xD800) shl 10) + (string[i + 1].code - 0xDC00)
                    i += 2
                } else {
                    point = ch.code
                    i++
                }
                if (if (point < 128) !table[point] else !constraint.permits(Ch(point), strict)) return Ch(point)
            }
            return null
        }
    }

    private class Union(val alternatives: List<Asn1Constraint>) : Asn1Constraint {
        override fun permits(value: Any?, strict: Boolean): Boolean = alternatives.any { it.permits(value, strict) }

        override fun permits(value: Long, strict: Boolean): Boolean {
            for (i in alternatives.indices) if (alternatives[i].permits(value, strict)) return true
            return false
        }

        override fun describe(): String = alternatives.joinToString(" | ") { nested(it) }

        // One message for the union, with why each alternative fails for a structured value
        override fun check(value: Any?, path: String, strict: Boolean, violations: MutableList<String>) {
            if (permits(value, strict)) return
            if (valueText(value) != null) {
                violations.add(message(path, value, this))
                return
            }
            val reasons = alternatives.mapNotNull { alternative ->
                ArrayList<String>().also { alternative.check(value, path, strict, it) }.firstOrNull()
            }
            violations.add("$path: none of the ${alternatives.size} alternatives of the constraint is satisfied " +
                    "[${reasons.joinToString("; ")}]")
        }
    }

    private class Intersection(val parts: List<Asn1Constraint>) : Asn1Constraint {
        override fun permits(value: Any?, strict: Boolean): Boolean = parts.all { it.permits(value, strict) }

        override fun permits(value: Long, strict: Boolean): Boolean {
            for (i in parts.indices) if (!parts[i].permits(value, strict)) return false
            return true
        }

        override fun describe(): String = parts.joinToString(" ^ ") { nested(it) }

        override fun check(value: Any?, path: String, strict: Boolean, violations: MutableList<String>) {
            parts.forEach { it.check(value, path, strict, violations) }
        }
    }

    // included is null for ALL EXCEPT
    private class Except(val included: Asn1Constraint?, val excluded: Asn1Constraint) : Asn1Constraint {
        override fun permits(value: Any?, strict: Boolean): Boolean =
            (included == null || included.permits(value, strict)) && !excluded.permits(value, strict)

        override fun permits(value: Long, strict: Boolean): Boolean =
            (included == null || included.permits(value, strict)) && !excluded.permits(value, strict)

        override fun describe(): String = (included?.let { nested(it) } ?: "ALL") + " EXCEPT " + nested(excluded)
    }

    private class Extensible(val root: Asn1Constraint, val additions: Asn1Constraint?) : Asn1Constraint {
        override fun permits(value: Any?, strict: Boolean): Boolean =
            !strict || root.permits(value, true) || (additions != null && additions.permits(value, true))

        override fun permits(value: Long, strict: Boolean): Boolean =
            !strict || root.permits(value, true) || (additions != null && additions.permits(value, true))

        override fun describe(): String = root.describe() + ", ..." + (additions?.let { ", " + it.describe() } ?: "")

        override fun check(value: Any?, path: String, strict: Boolean, violations: MutableList<String>) {
            if (strict && additions == null) {
                root.check(value, path, true, violations)
            } else if (!permits(value, strict)) {
                violations.add(message(path, value, this))
            }
        }
    }

    private class Includes(val name: String, val declared: () -> Asn1Constraint?) : Asn1Constraint {
        override fun permits(value: Any?, strict: Boolean): Boolean = declared()?.permits(value, strict) ?: true

        override fun permits(value: Long, strict: Boolean): Boolean = declared()?.permits(value, strict) ?: true

        override fun describe(): String = name

        override fun check(value: Any?, path: String, strict: Boolean, violations: MutableList<String>) {
            declared()?.check(value, path, strict, violations)
        }
    }

    private class WithComponent(val constraint: Asn1Constraint) : Asn1Constraint {
        override fun permits(value: Any?, strict: Boolean): Boolean {
            val items = plain(value) as? List<*> ?: return true
            for (i in items.indices) {
                val item = items[i]
                if (item != null && !constraint.permits(item, strict)) return false
            }
            return true
        }

        override fun describe(): String = "WITH COMPONENT (" + constraint.describe() + ")"

        override fun check(value: Any?, path: String, strict: Boolean, violations: MutableList<String>) {
            val items = plain(value) as? List<*> ?: return
            items.forEachIndexed { i, item ->
                if (item != null && !constraint.permits(item, strict)) {
                    constraint.check(item, "$path[$i]", strict, violations)
                }
            }
        }
    }

    private class WithComponents(val partial: Boolean, val components: List<Component>) : Asn1Constraint {
        // The same rules as check, without the messages
        override fun permits(value: Any?, strict: Boolean): Boolean {
            val structure = value as? Asn1Structure ?: return true
            val present = structure.asn1Components()
            if (structure.asn1Choice) {
                for (i in present.indices) {
                    val chosen = present[i]
                    if (chosen.value == null) continue
                    val listed = listed(chosen.name)
                    val required = components.firstOrNull { it.presence == Presence.PRESENT }
                    return when {
                        required != null && required.name != chosen.name -> false
                        listed != null && listed.presence == Presence.ABSENT -> false
                        listed == null -> partial
                        else -> listed.constraint == null || listed.constraint.permits(chosen.value, strict)
                    }
                }
                return true
            }
            for (i in present.indices) {
                val component = present[i]
                val listed = listed(component.name)
                if (listed == null) {
                    if (!partial && component.value != null && component.optional) return false
                    continue
                }
                val presence = if (listed.presence == Presence.NONE && !partial) Presence.PRESENT else listed.presence
                val ok = if (presence == Presence.PRESENT && component.value == null) false
                else if (presence == Presence.ABSENT && component.value != null) false
                else component.value == null || listed.constraint == null ||
                        listed.constraint.permits(component.value, strict)
                if (!ok) return false
            }
            return true
        }

        override fun describe(): String {
            val parts = ArrayList<String>()
            if (partial) parts.add("...")
            for (component in components) {
                parts.add(component.name + (component.constraint?.let { " (" + it.describe() + ")" } ?: "") +
                        if (component.presence != Presence.NONE) " " + component.presence else "")
            }
            return "WITH COMPONENTS {" + parts.joinToString(", ") + "}"
        }

        override fun check(value: Any?, path: String, strict: Boolean, violations: MutableList<String>) {
            val structure = value as? Asn1Structure ?: return
            val present = structure.asn1Components()
            if (structure.asn1Choice) {
                present.firstOrNull { it.value != null }?.let { checkChoice(it, path, strict, violations) }
            } else {
                checkSequence(present, path, strict, violations)
            }
        }

        private fun listed(name: String): Component? = components.firstOrNull { it.name == name }

        // X.680 51.8: in a full specification a listed component is PRESENT unless said otherwise,
        // and an OPTIONAL component that isn't listed is ABSENT
        private fun checkSequence(present: List<Asn1Component>, path: String, strict: Boolean,
                                  violations: MutableList<String>) {
            for (component in present) {
                val listed = listed(component.name)
                if (listed == null) {
                    if (!partial && component.value != null && component.optional) {
                        violations.add("$path.${component.name}: is present, but isn't listed in " +
                                abbreviate(describe()))
                    }
                    continue
                }
                val presence = if (listed.presence == Presence.NONE && !partial) Presence.PRESENT else listed.presence
                if (presence == Presence.PRESENT && component.value == null) {
                    violations.add("$path.${component.name}: is absent, but has to be PRESENT")
                } else if (presence == Presence.ABSENT && component.value != null) {
                    violations.add("$path.${component.name}: is present, but has to be ABSENT")
                } else if (component.value != null && listed.constraint != null &&
                    !listed.constraint.permits(component.value, strict)) {
                    listed.constraint.check(component.value, "$path.${component.name}", strict, violations)
                }
            }
        }

        // For a CHOICE the presence constraints are about the alternative that is chosen
        private fun checkChoice(chosen: Asn1Component, path: String, strict: Boolean, violations: MutableList<String>) {
            val chosenPath = path + "." + chosen.name
            val listed = listed(chosen.name)
            val required = components.firstOrNull { it.presence == Presence.PRESENT }
            if (required != null && required.name != chosen.name) {
                violations.add("$chosenPath: is chosen, but ${required.name} has to be PRESENT")
            } else if (listed != null && listed.presence == Presence.ABSENT) {
                violations.add("$chosenPath: is chosen, but has to be ABSENT")
            } else if (listed == null && !partial) {
                violations.add("$chosenPath: is chosen, but isn't listed in ${abbreviate(describe())}")
            } else if (listed?.constraint != null) {
                listed.constraint.check(chosen.value, chosenPath, strict, violations)
            }
        }
    }
}
