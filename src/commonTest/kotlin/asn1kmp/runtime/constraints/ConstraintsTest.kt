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
import asn1kmp.runtime.BigInt
import asn1kmp.runtime.BitString
import asn1kmp.runtime.OctetString
import asn1kmp.runtime.constraints.Constraints.component
import asn1kmp.runtime.hexToBytes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Tests each factory of Constraints: its notation (X.680 49 to 51) and its violation messages. */
class ConstraintsTest {

    /** The violations of a value, after checking that permits agrees with them. */
    private fun violations(constraint: Asn1Constraint, value: Any?, strict: Boolean = false): List<String> {
        val found = ArrayList<String>()
        constraint.check(value, "v", strict, found)
        assertEquals(found.isEmpty(), constraint.permits(value, strict), "permits and check of $value")
        return found
    }

    private enum class Fruit(override val asn1Name: String, override val number: Long,
                             override val isExtension: Boolean = false) : Asn1Enumerated {
        APPLE("apple", 0), PEAR("pear", 1)
    }

    /** A SEQUENCE { apples INTEGER, pears INTEGER OPTIONAL }, as WITH COMPONENTS reads it. */
    private class Basket(val apples: Long?, val pears: Long?) : Asn1Structure {
        override fun asn1Components() = listOf(Asn1Component("apples", apples), Asn1Component("pears", pears, true))
        override val asn1TypeName get() = "Basket"
    }

    /** A CHOICE { plum INTEGER, pear INTEGER }. */
    private class Pick(val name: String, val value: Long) : Asn1Structure {
        override fun asn1Components() = listOf(Asn1Component(name, value))
        override val asn1Choice get() = true
        override val asn1TypeName get() = "Pick"
    }

    @Test
    fun ranges() {
        val count = Constraints.range(0, 7)
        assertEquals("0..7", count.describe())
        assertEquals(listOf("v: 8 is not in (0..7)"), violations(count, 8L))
        assertTrue(violations(count, 7L).isEmpty())
        assertFalse(count.permits(-1, false))
        assertEquals("MIN..MAX", Constraints.range(null, null).describe())
        assertEquals("5", Constraints.value(5).describe())
        // A bound past a Long (X.680 51.4)
        val unsigned = Constraints.rangeUpTo(0, "18446744073709551615")
        assertEquals("0..18446744073709551615", unsigned.describe())
        assertTrue(unsigned.permits(ULong.MAX_VALUE, false))
        assertTrue(unsigned.permits(5UL, false))
        assertFalse(unsigned.permits(BigInt.parse("18446744073709551616"), false))
        assertFalse(unsigned.permits(BigInt.parse("-9223372036854775809"), false))
        assertTrue(Constraints.range(null, 0).permits(BigInt.parse("-9223372036854775809"), false))
        assertFalse(Constraints.range(0, 10).permits(ULong.MAX_VALUE, false))
        assertTrue(count.permits("not a number", false))
        val wide = Constraints.wideRange("-9223372036854775809", "0")
        assertEquals("-9223372036854775809..0", wide.describe())
        assertTrue(wide.permits(BigInt.parse("-9223372036854775809"), false))
        assertTrue(wide.permits(-1L, false))
        assertTrue(wide.permits(-1L as Any?, false))
        assertFalse(wide.permits(1L, false))
        assertFalse(wide.permits(1UL, false))
        assertTrue(wide.permits("not a number", false))
        assertEquals("MIN..MAX", Constraints.wideRange(null, null).describe())
        assertEquals(listOf("v: 18446744073709551616 is not in (0..18446744073709551615)"),
            violations(unsigned, BigInt.parse("18446744073709551616")))
    }

    @Test
    fun singleValues() {
        // X.680 51.2
        val yes = Constraints.bool(true)
        assertEquals("TRUE", yes.describe())
        assertEquals(listOf("v: FALSE is not in (TRUE)"), violations(yes, false))
        assertEquals("FALSE", Constraints.bool(false).toString())
        val ripe = Constraints.text("ripe")
        assertEquals(listOf("v: \"raw\" is not in (\"ripe\")"), violations(ripe, "raw"))
        assertTrue(violations(ripe, "ripe").isEmpty())
        assertTrue(ripe.permits(3L, false))
        val pear = Constraints.name("pear")
        assertEquals(listOf("v: apple is not in (pear)"), violations(pear, Fruit.APPLE))
        assertTrue(violations(pear, Fruit.PEAR).isEmpty())
        val hex = Constraints.hex("00FF")
        assertTrue(hex.permits(OctetString("00ff".hexToBytes()), false))
        assertTrue(hex.permits(BitString("00FF".hexToBytes(), 16), false))
        assertEquals(listOf("v: '01'H is not in ('00FF'H)"), violations(hex, OctetString("01".hexToBytes())))
        assertTrue(hex.permits(5L, false))
        val bits = Constraints.bits("0101")
        assertTrue(bits.permits(BitString.fromBinaryString("0101"), false))
        assertEquals(listOf("v: '011'B is not in ('0101'B)"), violations(bits, BitString.fromBinaryString("011")))
        // Named bits as the bits that are set (X.680 22.4)
        val set = Constraints.bitsSet(2, 0, 0)
        assertEquals("{0, 2}", set.describe())
        assertTrue(set.permits(BitString.of(3, 0, 2), false))
        assertFalse(set.permits(BitString.of(3, 0), false))
        val anything = Constraints.unchecked("CONSTRAINED BY {}")
        assertEquals("CONSTRAINED BY {}", anything.describe())
        assertTrue(anything.permits("whatever", true))
    }

    @Test
    fun timeSettingsAndRanges() {
        // X.680 51.10 and 51.11
        val date = Constraints.settings("Basic=Date")
        assertEquals("SETTINGS \"Basic=Date\"", date.describe())
        assertTrue(date.permits("2026-07-04", false))
        assertFalse(date.permits("15:30:00", false))
        assertFalse(date.permits("not a time", false))
        val july = Constraints.timeRange("2026-07-01", "2026-07-31")
        assertEquals("\"2026-07-01\"..\"2026-07-31\"", july.describe())
        assertTrue(july.permits("2026-07-04", false))
        assertEquals(listOf("v: \"2026-08-01\" is not in (\"2026-07-01\"..\"2026-07-31\")"), violations(july, "2026-08-01"))
        assertFalse(july.permits("not a time", false))
    }

    @Test
    fun sizes() {
        // X.680 51.5: SIZE counts items, octets, bits or characters
        val size = Constraints.size(Constraints.range(1, 3))
        assertEquals("SIZE (1..3)", size.describe())
        assertEquals(listOf("v: size 4 is not in (SIZE (1..3))"), violations(size, listOf(1, 2, 3, 4)))
        assertEquals(listOf("v: size 0 is not in (SIZE (1..3))"), violations(size, OctetString(ByteArray(0))))
        assertEquals(listOf("v: size 5 is not in (SIZE (1..3))"), violations(size, BitString.fromBinaryString("10101")))
        // A character past the Basic Multilingual Plane is one character
        assertTrue(violations(size, "a🍊b").isEmpty())
        assertTrue(size.permits(12L as Any?, false))
    }

    @Test
    fun alphabets() {
        // X.680 51.7
        val abc = Constraints.from(Constraints.chars("a", "c"))
        assertEquals("FROM (\"a\"..\"c\")", abc.describe())
        assertEquals(listOf("v: the character \"d\" is not in (FROM (\"a\"..\"c\"))"), violations(abc, "abd"))
        assertEquals(listOf("v: the character \"é\" is not in (FROM (\"a\"..\"c\"))"), violations(abc, "aé"))
        assertEquals(listOf("v: the character \"🍊\" is not in (FROM (\"a\"..\"c\"))"),
            violations(abc, "🍊"))
        assertTrue(abc.permits(5L as Any?, false))
        val fruit = Constraints.from(Constraints.text("🍊🍎"))
        assertTrue(violations(fruit, "🍎🍊").isEmpty())
        // The alphabets of X.680 41
        assertEquals("NumericString", Constraints.numericString().describe())
        assertTrue(Constraints.numericString().permits("12 34", false))
        assertFalse(Constraints.numericString().permits("12a", false))
        assertEquals(listOf("v: the character \"*\" is not in (PrintableString)"),
            violations(Constraints.printableString(), "a*"))
        assertTrue(Constraints.printableString().permits("Fig (ripe), 2/3 = ok?", false))
        assertFalse(Constraints.visibleString().permits("a\u0007", false))
        assertTrue(Constraints.visibleString().permits("a~ b", false))
        assertTrue(Constraints.ia5String().permits("a\u0007", false))
        assertFalse(Constraints.ia5String().permits("é", false))
    }

    @Test
    fun setOperations() {
        // X.680 46: unions, intersections and EXCEPT, with nested ones in parentheses
        val low = Constraints.range(0, 3)
        val high = Constraints.range(10, 12)
        val either = Constraints.union(low, high)
        assertEquals("0..3 | 10..12", either.describe())
        assertEquals(listOf("v: 5 is not in (0..3 | 10..12)"), violations(either, 5L))
        assertFalse(either.permits(5, false))
        assertTrue(either.permits(11, false))
        assertTrue(Constraints.union(low) === low)
        val both = Constraints.intersection(either, Constraints.range(0, 10))
        assertEquals("(0..3 | 10..12) ^ 0..10", both.describe())
        assertEquals(listOf("v: 11 is not in (0..10)"), violations(both, 11L))
        assertTrue(both.permits(10, false))
        assertFalse(both.permits(11, false))
        assertTrue(Constraints.intersection(low) === low)
        val notFive = Constraints.except(Constraints.range(0, 10), Constraints.value(5))
        assertEquals("0..10 EXCEPT 5", notFive.describe())
        assertEquals(listOf("v: 5 is not in (0..10 EXCEPT 5)"), violations(notFive, 5L))
        assertTrue(notFive.permits(6, false))
        val notZero = Constraints.allExcept(Constraints.value(0))
        assertEquals("ALL EXCEPT 0", notZero.describe())
        assertFalse(notZero.permits(0, false))
        assertEquals("ALL EXCEPT (0..3 | 10..12)", Constraints.allExcept(either).describe())
    }

    @Test
    fun extensibleConstraints() {
        // X.680 50: a value outside the root is a violation only in a strict check
        val root = Constraints.extensible(Constraints.range(0, 7))
        assertEquals("0..7, ...", root.describe())
        assertTrue(violations(root, 9L).isEmpty())
        assertTrue(root.permits(9, false))
        assertFalse(root.permits(9, true))
        assertEquals(listOf("v: 9 is not in (0..7)"), violations(root, 9L, true))
        val added = Constraints.extensible(Constraints.range(0, 7), Constraints.value(9))
        assertEquals("0..7, ..., 9", added.describe())
        assertTrue(violations(added, 9L, true).isEmpty())
        assertTrue(added.permits(9, true))
        assertEquals(listOf("v: 10 is not in (0..7, ..., 9)"), violations(added, 10L, true))
        assertEquals("(0..7, ...) | 9", Constraints.union(root, Constraints.value(9)).describe())
    }

    @Test
    fun includedTypes() {
        // X.680 51.3: a contained subtype, resolved lazily
        val small = Constraints.includes("Small") { Constraints.range(0, 3) }
        assertEquals("Small", small.describe())
        assertEquals(listOf("v: 4 is not in (0..3)"), violations(small, 4L))
        assertTrue(small.permits(2, false))
        assertFalse(small.permits(4, false))
        val open = Constraints.includes("Open") { null }
        assertTrue(violations(open, 4L).isEmpty())
        assertTrue(open.permits(4, false))
    }

    @Test
    fun itemsOfAList() {
        // X.680 51.8.3: WITH COMPONENT
        val digits = Constraints.withComponent(Constraints.range(0, 9))
        assertEquals("WITH COMPONENT (0..9)", digits.describe())
        assertEquals(listOf("v[1]: 12 is not in (0..9)"), violations(digits, listOf(1L, 12L, 3L)))
        assertTrue(violations(digits, listOf(1L, null)).isEmpty())
        assertTrue(digits.permits("not a list", false))
        assertEquals("WITH COMPONENT (0..9)", Constraints.itemType(Constraints.range(0, 9)).describe())
    }

    @Test
    fun componentsOfASequence() {
        // X.680 51.8.6 to 51.8.9: a full specification makes listed components PRESENT by default and
        // unlisted OPTIONAL ones ABSENT
        val full = Constraints.withComponents(false, component("apples", Constraints.range(0, 5)))
        assertEquals("WITH COMPONENTS {apples (0..5)}", full.describe())
        assertTrue(violations(full, Basket(3, null)).isEmpty())
        assertEquals(listOf("v.pears: is present, but isn't listed in WITH COMPONENTS {apples (0..5)}"),
            violations(full, Basket(3, 1)))
        assertEquals(listOf("v.apples: is absent, but has to be PRESENT"), violations(full, Basket(null, null)))
        assertEquals(listOf("v.apples: 9 is not in (0..5)"), violations(full, Basket(9, null)))
        val noPears = Constraints.withComponents(true, component("pears", Presence.ABSENT))
        assertEquals("WITH COMPONENTS {..., pears ABSENT}", noPears.describe())
        assertEquals(listOf("v.pears: is present, but has to be ABSENT"), violations(noPears, Basket(3, 1)))
        assertTrue(violations(noPears, Basket(3, null)).isEmpty())
        val pears = Constraints.componentTypes(component("pears", Constraints.range(1, 2), Presence.PRESENT))
        assertEquals("WITH COMPONENTS {..., pears (1..2) PRESENT}", pears.describe())
        assertEquals(listOf("v.pears: is absent, but has to be PRESENT"), violations(pears, Basket(3, null)))
        assertEquals(listOf("v.pears: 4 is not in (1..2)"), violations(pears, Basket(3, 4)))
        assertTrue(full.permits("not a structure", false))
    }

    @Test
    fun componentsOfAChoice() {
        // For a CHOICE, PRESENT and ABSENT apply to the chosen alternative (X.680 51.8.10)
        val pear = Constraints.withComponents(true, component("pear", Presence.PRESENT))
        assertEquals(listOf("v.plum: is chosen, but pear has to be PRESENT"), violations(pear, Pick("plum", 3)))
        assertTrue(violations(pear, Pick("pear", 3)).isEmpty())
        val noPlum = Constraints.withComponents(true, component("plum", Presence.ABSENT))
        assertEquals(listOf("v.plum: is chosen, but has to be ABSENT"), violations(noPlum, Pick("plum", 3)))
        val onlyPear = Constraints.withComponents(false, component("pear", Constraints.range(0, 2)))
        assertEquals(listOf("v.plum: is chosen, but isn't listed in WITH COMPONENTS {pear (0..2)}"),
            violations(onlyPear, Pick("plum", 3)))
        assertEquals(listOf("v.pear: 3 is not in (0..2)"), violations(onlyPear, Pick("pear", 3)))
        assertTrue(violations(Constraints.withComponents(true), Pick("plum", 3)).isEmpty())
        // A failed union lists the reason for each alternative
        val either = Constraints.union(pear, onlyPear)
        assertEquals(listOf("v: none of the 2 alternatives of the constraint is satisfied [v.plum: is chosen, but " +
            "pear has to be PRESENT; v.plum: is chosen, but isn't listed in WITH COMPONENTS {pear (0..2)}]"),
            violations(either, Pick("plum", 3)))
    }

    @Test
    fun longDescriptionsAreCut() {
        val many = Constraints.union(*Array(60) { Constraints.value(1000L + it) })
        val found = violations(many, 1L)
        assertEquals(1, found.size)
        assertTrue(found[0].endsWith(" ...)"), found[0])
        assertTrue(found[0].length < 230, found[0])
    }

    @Test
    fun objectSetMessages() {
        assertEquals("v.item: the id isn't in the object set Crops", Constraints.unknownId("v.item", "Crops"))
        assertEquals("v.item: Apple isn't the type for the id in the object set Crops",
            Constraints.wrongType("v.item", "Apple", "Crops"))
    }

    @Test
    fun checkedValues() {
        // The default members of Asn1Checked
        class Weight(val grams: Long) : Asn1Checked {
            override fun checkConstraints(path: String, strict: Boolean, violations: MutableList<String>) {
                Constraints.range(0, 100).check(grams, "$path.grams", strict, violations)
            }
            override val asn1TypeName get() = "Weight"
        }
        assertEquals(listOf("Weight.grams: 101 is not in (0..100)"), Weight(101).checkConstraints())
        assertTrue(Weight(50).checkConstraints(true).isEmpty())
        assertTrue(Weight(50).asn1Valid(false))
        assertFalse(Weight(101).asn1Valid(false))
        // A value class checks its wrapped value
        class Grams(val grams: Long) : Asn1Checked {
            override val asn1TypeName get() = "Grams"
            override val asn1Value: Any? get() = grams
        }
        assertEquals(listOf("v: 101 is not in (0..100)"), violations(Constraints.range(0, 100), Grams(101)))
        assertEquals(listOf("v: 2.5 is not in (0..1)"), violations(Constraints.realRange(0.0, 1.0, false, false), 2.5))
    }
}
