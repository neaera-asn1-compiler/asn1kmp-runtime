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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BitBufferTest {

    @Test
    fun appendsNumbersMostSignificantBitFirst() {
        val bits = BitBuffer()
        bits.append(5L, 3)
        bits.append(1L, 1)
        assertEquals("1011", bits.binaryString())
        assertEquals("B0", bits.hexString())
        bits.append(-1L, 64)
        assertEquals(68, bits.length)
        assertEquals("BFFFFFFFFFFFFFFFF0", bits.hexString())
    }

    @Test
    fun appendsArraysAcrossOctetBoundaries() {
        val bits = BitBuffer()
        bits.append(1L, 3)
        bits.append("CAFEBABE00112233445566".hexToBytes())
        assertEquals(3 + 88, bits.length)
        assertEquals(1L, bits.consumeLong(3))
        assertEquals("CAFEBABE00112233445566", bits.consumeBytes(11).toHex())
        assertTrue(bits.isEmpty)
    }

    @Test
    fun appendsTheLastBitsOfAnArray() {
        val bits = BitBuffer()
        bits.append("0F".hexToBytes(), 4)
        assertEquals("1111", bits.binaryString())
    }

    @Test
    fun consumesInPlace() {
        val bits = BitBuffer.wrap("A5F00F".hexToBytes())
        assertTrue(bits.consumeBit())
        assertFalse(bits.consumeBit())
        assertEquals(0x25L, bits.consumeLong(6))
        val view = bits.consume(12)
        assertEquals("111100000000", view.binaryString())
        assertEquals(0xFL, bits.toLong())
        assertEquals("F0", bits.hexString())
        assertFailsWith<IllegalArgumentException> { bits.consumeLong(5) }
    }

    @Test
    fun aViewIsCopiedBeforeItIsAppendedTo() {
        val array = "FF00".hexToBytes()
        val bits = BitBuffer.wrap(array)
        val head = bits.consume(4)
        head.append(0L, 4)
        assertEquals("F0", head.hexString())
        assertEquals("FF00", array.toHex())
        assertEquals("111100000000", bits.binaryString())
    }

    @Test
    fun clearGivesAnEmptyBuffer() {
        val bits = BitBuffer(0xFFL, 8)
        bits.clear()
        bits.append(1L, 2)
        assertEquals("40", bits.hexString())
    }

    @Test
    fun valuesCompareByContent() {
        assertEquals(OctetString.fromHex("CAFE"), OctetString("CAFE".hexToBytes()))
        assertEquals(BitString.fromBinaryString("101"), BitString("BF".hexToBytes(), 3))
        assertEquals("A0", BitString.fromBinaryString("101").toHex())
        assertEquals(BitString.of(16, 0, 15), BitString.fromHex("8001"))
        assertEquals("10100", BitString.fromBinaryString("101").resized(5).toBinaryString())
    }
}
