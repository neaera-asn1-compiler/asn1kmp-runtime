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

import asn1kmp.runtime.constraints.Constraints
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** REAL: the octets of X.690 8.5 and 11.3.1 worked out by hand. */
class RealsTest {

    private fun hex(octets: ByteArray) = octets.joinToString("") { (it.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0') }

    private fun same(expected: Double, actual: Double, message: String) =
        assertTrue(Reals.same(expected, actual), "$message: $actual isn't $expected")

    private fun same(expected: Double, actual: Asn1Real, message: String) {
        assertFalse(actual.isBase10, "$message: $actual is of base 10")
        same(expected, actual.double, message)
    }

    private fun der(value: Double, contents: String) {
        assertEquals(contents, hex(Reals.octets(Asn1Real.of(value))), "$value")
        same(value, Reals.value(contents.hexToBytes(), true), contents)
    }

    private fun read(contents: String, value: Double) = same(value, Reals.value(contents.hexToBytes()), contents)

    private fun decimal(contents: String, value: Asn1Real) = assertEquals(value, Reals.value(contents.hexToBytes()), contents)

    @Test
    fun distinguished() {
        der(0.0, "")
        der(-0.0, "43")
        der(Double.POSITIVE_INFINITY, "40")
        der(Double.NEGATIVE_INFINITY, "41")
        der(Double.NaN, "42")
        der(1.0, "800001")
        der(0.5, "80FF01")
        der(0.75, "80FE03")
        der(-2.5, "C0FF05")
        der(3.25, "80FE0D")
        der(100.0, "800219")
        der(1234.5, "80FF09A5")
        der(0.1, "80C90CCCCCCCCCCCCD")
        der(5e-324, "81FBCE01")
        der(2.2250738585072014e-308, "81FC0201")
        der(Double.MAX_VALUE, "8103CB1FFFFFFFFFFFFF")
    }

    @Test
    fun otherForms() {
        // Base 8 and 16, a scaling factor, an exponent of its own length, zeros before the mantissa
        read("900101", 8.0)
        read("A0FF08", 0.5)
        read("840003", 6.0)
        read("83010001", 1.0)
        read("80000001", 1.0)
        read("800002", 2.0)
        read("81000001", 1.0)
        // Decimal: NR1, NR2 with a comma, NR3
        decimal("01" + "  42".encodeToByteArray().let(::hex), Asn1Real.base10(42, 0))
        decimal("02" + "3,25".encodeToByteArray().let(::hex), Asn1Real.base10(325, -2))
        decimal("03" + "15.E-1".encodeToByteArray().let(::hex), Asn1Real.base10(15, -1))
        decimal("03" + "-25.E3".encodeToByteArray().let(::hex), Asn1Real.base10(-25, 3))
        assertEquals(Asn1Real.base10(15, -1), Reals.value(("03" + "15.E-1".encodeToByteArray().let(::hex)).hexToBytes(), true), "NR3")
        // A zero in the decimal form is 0 or -0, which have no base
        same(0.0, Reals.value(("01" + "0".encodeToByteArray().let(::hex)).hexToBytes()), "NR1 0")
        same(-0.0, Reals.value(("02" + "-0,0".encodeToByteArray().let(::hex)).hexToBytes()), "NR2 -0")
        // Rounded once, to even on a tie
        read("800020000000000001", 9007199254740992.0)
        read("800020000000000003", 9007199254740996.0)
        // An exponent in more octets than it needs, which DER refuses
        read("8302FFFB05", 0.15625)
        read("8302000001", 1.0)
    }

    @Test
    fun refused() {
        for (contents in listOf("80000001", "800002", "8301000001", "81000001", "840003", "900101",
            "03" + "150.E-2".encodeToByteArray().let(::hex), "02" + "1.5".encodeToByteArray().let(::hex), "8302FFFB05")) {
            assertFailsWith<IllegalArgumentException>(contents) { Reals.value(contents.hexToBytes(), true) }
        }
        for (contents in listOf("44", "4000", "B00001", "8C", "04" + "1".encodeToByteArray().let(::hex),
            "03" + "abc".encodeToByteArray().let(::hex))) {
            assertFailsWith<IllegalArgumentException>(contents) { Reals.value(contents.hexToBytes()) }
        }
        // Past what a binary64 holds, not read as an infinity or as 0
        for (contents in listOf("81040001", "C1040001")) {
            assertEquals("A REAL is larger than a binary64 holds",
                assertFailsWith<IllegalArgumentException>(contents) { Reals.value(contents.hexToBytes()) }.message)
        }
        for (contents in listOf("81FBC001", "81FBCC01")) {
            assertEquals("A REAL is nearer to 0 than a binary64 holds",
                assertFailsWith<IllegalArgumentException>(contents) { Reals.value(contents.hexToBytes()) }.message)
        }
        assertFailsWith<IllegalArgumentException> { Reals.parse("1e400") }
        assertFailsWith<IllegalArgumentException> { Reals.parse("-1e-400") }
        assertEquals(0.0, Reals.parse("0e-400"))
    }

    @Test
    fun text() {
        val numbers = mapOf(1.0 to "1", -2.5 to "-2.5", 100.0 to "100", 0.1 to "0.1", 1234.5 to "1234.5",
            6.0e9 to "6000000000", 1e21 to "1e+21", 1e20 to "100000000000000000000", 1e-7 to "1e-7",
            0.000001 to "0.000001", 1.2345678901234568e20 to "123456789012345680000", 5e-324 to "5e-324",
            Double.MAX_VALUE to "1.7976931348623157e+308", 1.5e-10 to "1.5e-10", 2.0e-300 to "2e-300")
        for ((value, text) in numbers) {
            assertEquals(text, Reals.number(value), "$value")
            same(value, Reals.parse(text) ?: Double.NaN, text)
        }
        val xer = mapOf(0.0 to "0", -0.0 to "-0", 1.0 to "1.0E0", 1234.5 to "1.2345E3", -0.0025 to "-2.5E-3",
            1e21 to "1.0E21", 5e-324 to "5.0E-324")
        for ((value, text) in xer) assertEquals(text, Reals.xerText(value), "$value")
        assertEquals("NOT-A-NUMBER", Reals.notation(Double.NaN))
        assertEquals("-0", Reals.notation(-0.0))
        assertEquals(null, Reals.parse("1.5x"))
        assertEquals(null, Reals.parse(".5"))
        same(15.0, Reals.parse("1.5E1")!!, "1.5E1")
    }

    @Test
    fun order() {
        val ordered = listOf(Double.NEGATIVE_INFINITY, -1.0, -0.0, 0.0, 5e-324, 1.0, Double.POSITIVE_INFINITY, Double.NaN)
        for (i in ordered.indices) for (j in ordered.indices) {
            assertEquals(i.compareTo(j), Reals.compare(ordered[i], ordered[j]).coerceIn(-1, 1), "${ordered[i]} ${ordered[j]}")
        }
    }

    private fun buffer(hex: String, strict: Boolean = false) = BitBuffer.wrap(hex.hexToBytes()).also { it.strict = strict }

    @Test
    fun encodings() {
        val uper = BitBuffer()
        UperRuntime.appendReal(uper, Asn1Real.of(1.0))
        assertEquals("03800001", uper.hexString())
        same(1.0, UperRuntime.consumeReal(buffer("03800001")), "UPER")
        val aper = BitBuffer()
        AperRuntime.appendReal(aper, Asn1Real.of(-2.5))
        assertEquals("03C0FF05", aper.hexString())
        same(0.0, UperRuntime.consumeReal(buffer("00")), "UPER 0")

        val oer = BitBuffer()
        OerRuntime.appendReal(oer, Asn1Real.of(Double.NEGATIVE_INFINITY))
        assertEquals("0141", oer.hexString())
        val float = BitBuffer()
        OerRuntime.appendRealBinary32(float, Asn1Real.of(1.0))
        OerRuntime.appendRealBinary32(float, Asn1Real.of(-0.0))
        assertEquals("3F80000080000000", float.hexString())
        same(1.0, OerRuntime.consumeRealBinary32(buffer("3F800000")), "binary32")
        same(Double.NaN, OerRuntime.consumeRealBinary32(buffer("7FC00000")), "binary32 NaN")
        assertFailsWith<IllegalArgumentException> { OerRuntime.appendRealBinary32(BitBuffer(), Asn1Real.of(0.1)) }
        val double = BitBuffer()
        OerRuntime.appendRealBinary64(double, Asn1Real.of(1.0))
        assertEquals("3FF0000000000000", double.hexString())
        same(0.1, OerRuntime.consumeRealBinary64(buffer("3FB999999999999A")), "binary64")

        val ber = BitBuffer()
        BerRuntime.appendReal(ber, 9, Asn1Real.of(0.5))
        assertEquals("090380FF01", ber.hexString())
        same(0.5, BerRuntime.consumeReal(buffer("090380FF01", true), 9, "Weight"), "BER")
        same(1.0, BerRuntime.consumeReal(buffer("090480000001"), 9, "Weight"), "BER")
        assertFailsWith<IllegalArgumentException> { BerRuntime.consumeReal(buffer("090480000001", true), 9, "Weight") }
    }

    @Test
    fun jer() {
        assertEquals("1.5", JerRuntime.real(Asn1Real.of(1.5)).toString())
        assertEquals("1e+21", JerRuntime.real(Asn1Real.of(1e21)).toString())
        assertEquals("\"-0\"", JerRuntime.real(Asn1Real.of(-0.0)).toString())
        assertEquals("\"INF\"", JerRuntime.real(Asn1Real.of(Double.POSITIVE_INFINITY)).toString())
        assertEquals("\"-INF\"", JerRuntime.real(Asn1Real.of(Double.NEGATIVE_INFINITY)).toString())
        assertEquals("\"NaN\"", JerRuntime.real(Asn1Real.of(Double.NaN)).toString())
        same(-2.5, JerRuntime.real(JsonPrimitive(-2.5), "Weight"), "number")
        same(Double.NaN, JerRuntime.real(JsonPrimitive("NaN"), "Weight"), "NaN")
        same(-0.0, JerRuntime.real(JsonPrimitive("-0"), "Weight"), "-0")
        assertEquals(Asn1Real.base10(25, -2), JerRuntime.real(JsonObject(mapOf("base10Value" to JsonPrimitive(0.25))), "Weight"))
        assertFailsWith<JerException> { JerRuntime.real(JsonPrimitive("1.5"), "Weight") }
        assertFailsWith<JerException> { JerRuntime.real(JsonObject(mapOf("mantissa" to JsonPrimitive(1))), "Weight") }
    }

    @Test
    fun base10() {
        // X.690 11.3.2: the NR3 form, no 0 at either end of the mantissa, and +0 for an exponent of 0
        val values = mapOf("0.1" to "1.E-1", "1.25" to "125.E-2", "100" to "1.E2", "5" to "5.E+0", "-12.75" to "-1275.E-2",
            "6.02E23" to "602.E21", "1000.0" to "1.E3", "1E400" to "1.E400")
        for ((text, nr3) in values) {
            val value = Asn1Real.base10(text)
            assertTrue(value.isBase10, text)
            val contents = "03" + hex(nr3.encodeToByteArray())
            assertEquals(contents, hex(Reals.octets(value)), text)
            assertEquals(value, Reals.value(contents.hexToBytes(), true), text)
        }
        // Distinct from the value of base 2, and the same however it is written (X.680 21.3)
        assertFalse(Asn1Real.base10("0.5") == Asn1Real.of(0.5))
        assertEquals(Asn1Real.base10("1.0E2"), Asn1Real.base10(10, 1))
        assertEquals(Asn1Real.base10("1.0E2").hashCode(), Asn1Real.base10(10, 1).hashCode())
        assertEquals(Asn1Real.of(0.0), Asn1Real.base10("0.000"))
        assertEquals(Asn1Real.of(-0.0), Asn1Real.base10("-0"))
        same(0.1, Asn1Real.base10("0.1").double, "nearest")
        // JER: an object of base10Value, or a number where the type has only values of base 10 (X.697 23.1.4)
        assertEquals("""{"base10Value":0.1}""", JerRuntime.real(Asn1Real.base10("0.1")).toString())
        assertEquals("1.25", JerRuntime.real(Asn1Real.base10("1.25"), true).toString())
        assertEquals("1e+21", JerRuntime.real(Asn1Real.base10("1E21"), true).toString())
        assertEquals(Asn1Real.base10("1.25"), JerRuntime.real(JsonPrimitive(1.25), "Price", true))
        same(1.25, JerRuntime.real(JsonPrimitive(1.25), "Price"), "base 2")
        // XER: a realnumber is of base 10 unless the type is constrained to base 2 (X.680 21.8)
        assertEquals("1.0E-1", Reals.xerText(Asn1Real.base10("0.1")))
        assertEquals("-1.2345E3", Reals.xerText(Asn1Real.base10("-1234.5")))
        assertEquals("0.1", Reals.notation(Asn1Real.base10("0.1")))
        assertFailsWith<IllegalArgumentException> { OerRuntime.appendRealBinary64(BitBuffer(), Asn1Real.base10("0.5")) }
    }

    @Test
    fun constraints() {
        val zeroToOne = Constraints.realRange(0.0, 1.0, false, true)
        assertTrue(zeroToOne.permits(0.0, true))
        assertTrue(zeroToOne.permits(0.5, true))
        assertFalse(zeroToOne.permits(1.0, true))
        assertFalse(zeroToOne.permits(-0.0, true))
        assertFalse(zeroToOne.permits(Double.NaN, true))
        val positive = Constraints.realRange(0.0, null, true, false)
        assertTrue(positive.permits(Double.POSITIVE_INFINITY, true))
        assertFalse(positive.permits(0.0, true))
        assertTrue(Constraints.realRange(null, null, false, false).permits(Double.NaN, true))
        assertTrue(Constraints.realValue(Double.NaN).permits(Double.NaN, true))
        assertFalse(Constraints.realValue(0.0).permits(-0.0, true))
    }
}
