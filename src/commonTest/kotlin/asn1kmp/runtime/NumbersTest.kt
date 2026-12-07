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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Whole numbers, lengths, strings, object identifiers and tags through the building blocks, with octets
 * worked out from X.691 11 and 12 and X.696 8 to 10. */
class NumbersTest {

    private fun uper(number: Long, range: Bounds, hex: String) {
        val bits = BitBuffer()
        UperRuntime.appendInteger(bits, number, range, "Number")
        assertEquals(hex, bits.hexString(), "$number")
        assertEquals(number, UperRuntime.consumeInteger(BitBuffer.wrap(hex.hexToBytes()), range), hex)
    }

    private fun oer(number: Long, signed: Boolean, octets: Int, hex: String) {
        val bits = BitBuffer()
        OerRuntime.appendInteger(bits, number, signed, octets, "Number")
        assertEquals(hex, bits.hexString(), "$number")
        assertEquals(number, OerRuntime.consumeInteger(BitBuffer.wrap(hex.hexToBytes()), signed, octets), hex)
    }

    @Test
    fun constrained() {
        val temperature = Bounds(-4000, 4000)
        uper(-4000, temperature, "0000")
        uper(-1234, temperature, "5670")
        uper(4000, temperature, "FA00")
        uper(5, Bounds(5, 5), "")
        uper(4294967295, Bounds(0, 4294967295), "FFFFFFFF")
        assertFailsWith<IllegalArgumentException> {
            UperRuntime.appendInteger(BitBuffer(), 4001, temperature, "Temperature")
        }
    }

    @Test
    fun semiConstrained() {
        val weight = Bounds(0, null)
        uper(0, weight, "0100")
        uper(127, weight, "017F")
        uper(128, weight, "020080")
        uper(65535, weight, "0300FFFF")
        uper(4294967296, weight, "050100000000")
    }

    @Test
    fun unconstrained() {
        val anything = Bounds(null, null)
        uper(0, anything, "0100")
        uper(-1, anything, "01FF")
        uper(128, anything, "020080")
        uper(-128, anything, "0180")
        uper(-129, anything, "02FF7F")
        uper(-100000, anything, "03FE7960")
        uper(Long.MIN_VALUE, anything, "088000000000000000")
        uper(Long.MAX_VALUE, anything, "087FFFFFFFFFFFFFFF")
        uper(-200, Bounds(null, 100), "02FF38")
    }

    @Test
    fun extensible() {
        val stock = Bounds(0, 100, true)
        uper(50, stock, "32")
        uper(100, stock, "64")
        uper(101, stock, "80B280")
        uper(-1, stock, "80FF80")
        uper(1000, stock, "8101F400")
    }

    @Test
    fun oerIntegers() {
        oer(-4000, true, 2, "F060")
        oer(100, false, 1, "64")
        oer(128, false, 0, "0180")
        oer(65535, false, 0, "02FFFF")
        oer(4294967296, false, 0, "050100000000")
        oer(-129, true, 0, "02FF7F")
        oer(-2147483649, true, 8, "FFFFFFFF7FFFFFFF")
        assertFailsWith<IllegalArgumentException> { OerRuntime.appendInteger(BitBuffer(), 256, false, 1, "Number") }
    }

    @Test
    fun lengths() {
        val bits = BitBuffer()
        UperRuntime.appendLengthDeterminant(bits, 127)
        UperRuntime.appendLengthDeterminant(bits, 128)
        OerRuntime.appendLength(bits, 127)
        OerRuntime.appendLength(bits, 128)
        OerRuntime.appendLength(bits, 300)
        assertEquals("7F80807F818082012C", bits.hexString())
        assertEquals(127, UperRuntime.consumeLengthDeterminant(bits))
        assertEquals(128, UperRuntime.consumeLengthDeterminant(bits))
        assertEquals(127, OerRuntime.consumeLength(bits))
        assertEquals(128, OerRuntime.consumeLength(bits))
        assertEquals(300, OerRuntime.consumeLength(bits))
    }

    @Test
    fun strings() {
        val bits = BitBuffer()
        UperRuntime.appendKnownMultiplier(bits, "ripe", Bounds(1, 63), 7, null, false, "Tag")
        assertEquals("0F969E1940", bits.hexString())
        assertEquals("ripe", UperRuntime.consumeKnownMultiplier(bits, Bounds(1, 63), 7, null))
        bits.clear()
        UperRuntime.appendUtf8(bits, "pêche")
        assertEquals("0670C3AA636865", bits.hexString())
        assertEquals("pêche", UperRuntime.consumeUtf8(bits))
    }

    @Test
    fun objectIdentifiers() {
        val bits = BitBuffer()
        OerRuntime.appendObjectIdentifier(bits, "2.6.365", false)
        OerRuntime.appendObjectIdentifier(bits, "1797", true)
        assertEquals("0356826D028E05", bits.hexString())
        assertEquals("2.6.365", OerRuntime.consumeObjectIdentifier(bits, false))
        assertEquals("1797", OerRuntime.consumeObjectIdentifier(bits, true))
    }

    @Test
    fun tags() {
        val bits = BitBuffer()
        OerRuntime.appendTag(bits, OerRuntime.CONTEXT, 2)
        OerRuntime.appendTag(bits, OerRuntime.CONTEXT, 200)
        assertEquals("82BF8148", bits.hexString())
        assertEquals(OerRuntime.Tag(OerRuntime.CONTEXT, 2), OerRuntime.consumeTag(bits))
        assertEquals(OerRuntime.Tag(OerRuntime.CONTEXT, 200), OerRuntime.consumeTag(bits))
    }
}
