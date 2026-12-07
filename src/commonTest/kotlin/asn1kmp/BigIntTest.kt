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

package asn1kmp

import asn1kmp.runtime.BigInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** BigInt, the value of an INTEGER with no bound on a side. */
class BigIntTest {

    private fun hex(number: BigInt) = number.toByteArray().joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    // A serializer of JSON writes a number that isn't a Long as a Double, which the JER of an INTEGER
    // isn't (X.697 22)
    @Test
    fun jerOfANumberPastALongIsItsDigits() {
        val digits = "453561215482918286759321630413477233878270750769"
        val json = asn1kmp.runtime.JerRuntime.bigInt(BigInt.parse(digits))
        assertEquals(digits, json.toString())
        assertEquals(digits, kotlinx.serialization.json.Json.encodeToString(kotlinx.serialization.json.JsonElement.serializer(), json))
        assertEquals(BigInt.parse(digits), asn1kmp.runtime.JerRuntime.bigInt(kotlinx.serialization.json.Json.parseToJsonElement(digits), "N"))
    }

    @Test
    fun octetsAreTheFewestInTwosComplement() {
        assertEquals("00", hex(BigInt.of(0)))
        assertEquals("7f", hex(BigInt.of(127)))
        assertEquals("0080", hex(BigInt.of(128)))
        assertEquals("80", hex(BigInt.of(-128)))
        assertEquals("ff7f", hex(BigInt.of(-129)))
        assertEquals("00ffffffffffffffff", hex(BigInt.of(ULong.MAX_VALUE)))
        // Octets that only repeat the sign are left out
        assertEquals(BigInt.of(5), BigInt.fromTwosComplement(byteArrayOf(0, 0, 5)))
        assertEquals(BigInt.of(-1), BigInt.fromTwosComplement(byteArrayOf(-1, -1, -1)))
        assertEquals("0080", hex(BigInt.fromUnsigned(byteArrayOf(0x80.toByte()))))
        assertEquals(listOf(0x80.toByte()), BigInt.of(128).toUnsignedByteArray().toList())
    }

    @Test
    fun text() {
        for (text in listOf("0", "-1", "9223372036854775807", "9223372036854775808", "-9223372036854775809",
            "1208925819614629174706176", "-1208925819614629174706176", "18446744073709551615",
            "730750818665451459101842416358141509827966271487", "1000000000000000000000000000000000000")) {
            assertEquals(text, BigInt.parse(text).toString())
        }
        assertEquals("0100000000000000000000", hex(BigInt.parse("1208925819614629174706176")))
        assertEquals("ff00000000000000000000", hex(BigInt.parse("-1208925819614629174706176")))
        assertNull(BigInt.parseOrNull("12a"))
        assertNull(BigInt.parseOrNull(""))
        assertNull(BigInt.parseOrNull("-"))
        assertFailsWith<NumberFormatException> { BigInt.parse("1.5") }
    }

    @Test
    fun longs() {
        assertEquals(Long.MIN_VALUE, BigInt.of(Long.MIN_VALUE).toLong())
        assertEquals(Long.MAX_VALUE, BigInt.parse("9223372036854775807").toLongOrNull())
        assertNull(BigInt.parse("9223372036854775808").toLongOrNull())
        assertFailsWith<ArithmeticException> { BigInt.parse("-9223372036854775809").toLong() }
    }

    @Test
    fun adding() {
        assertEquals(BigInt.parse("9223372036854775808"), BigInt.of(Long.MAX_VALUE) + 1)
        assertEquals(BigInt.parse("-9223372036854775809"), BigInt.of(Long.MIN_VALUE) - 1)
        assertEquals(BigInt.parse("9223372036854775808"), -BigInt.of(Long.MIN_VALUE))
        assertEquals(BigInt.ZERO, BigInt.parse("1208925819614629174706176") - BigInt.parse("1208925819614629174706176"))
        assertEquals(BigInt.parse("1208925819614629174706175"), BigInt.parse("1208925819614629174706176") - 1)
        assertEquals(BigInt.of(-3), BigInt.of(-5) + BigInt.of(2))
        assertEquals(BigInt.of(0), -BigInt.ZERO)
    }

    @Test
    fun order() {
        val sorted = listOf("-1208925819614629174706176", "-9223372036854775809", "-129", "-128", "-1", "0", "1", "127",
            "128", "9223372036854775808", "1208925819614629174706176").map { BigInt.parse(it) }
        assertEquals(sorted, sorted.shuffled().sorted())
        assertTrue(BigInt.of(5) == BigInt.parse("5"))
        assertEquals(BigInt.of(5).hashCode(), BigInt.parse("5").hashCode())
    }
}
