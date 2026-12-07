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

import asn1kmp.runtime.Aper
import asn1kmp.runtime.Ber
import asn1kmp.runtime.Der
import asn1kmp.runtime.Jer
import asn1kmp.runtime.Oer
import asn1kmp.runtime.Trace.Span
import asn1kmp.runtime.TraceException
import asn1kmp.runtime.Uper
import asn1kmp.runtime.hexToBytes
import asn1kmp.runtime.toHex
import asn1kmp.suite.x680.choice.FruitChoice.Dessert
import asn1kmp.suite.x680.choice.FruitChoice.LunchBox
import asn1kmp.suite.x680.sequence.FruitSequence.MixedBowl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Checks the bit spans that a traced decode reports, against bits worked out by hand.  Mixed-Bowl is
 * SEQUENCE { apples INTEGER (0..20) OPTIONAL, bananas INTEGER (0..20), cherries INTEGER (0..200)
 * OPTIONAL, dates INTEGER (0..20) OPTIONAL } with automatic tags.
 */
class TraceTest {

    private val bowl = Jer.decode(MixedBowl, """{"bananas":5,"cherries":150}""")

    @Test
    fun componentsInUper() {
        // Three presence bits 010 (X.691 19.2), 5 bits of bananas and 8 of cherries (11.5.6)
        val octets = Uper.encode(MixedBowl, bowl)
        assertEquals("4596", octets.toHex().uppercase())
        val (value, spans) = Uper.trace(MixedBowl, octets)
        assertEquals(bowl, value)
        assertEquals(listOf(Span(".bananas", 3, 8), Span(".cherries", 8, 16), Span("", 0, 16)), spans)
    }

    @Test
    fun componentsInAper() {
        // The same bits in aligned PER: a range of up to 255 values is a bit-field of the fewest bits (X.691 11.5.7.2)
        val (_, spans) = Aper.trace(MixedBowl, Aper.encode(MixedBowl, bowl))
        assertEquals(listOf(Span(".bananas", 3, 8), Span(".cherries", 8, 16), Span("", 0, 16)), spans)
    }

    @Test
    fun componentsInOer() {
        // The presence bits in an octet (X.696 16.2), then an octet for each number (10.2)
        val octets = Oer.encode(MixedBowl, bowl)
        assertEquals("400596", octets.toHex().uppercase())
        val (_, spans) = Oer.trace(MixedBowl, octets)
        assertEquals(listOf(Span(".bananas", 8, 16), Span(".cherries", 16, 24), Span("", 0, 24)), spans)
    }

    @Test
    fun componentsInBerWithTheirTags() {
        // [1] 5 and [2] 150, which takes a leading 0 octet (X.690 8.3.2)
        val hex = "3007" + "810105" + "82020096"
        assertEquals(hex, Ber.encode(MixedBowl, bowl).toHex().uppercase())
        val (_, spans) = Ber.trace(MixedBowl, hex.hexToBytes())
        assertEquals(listOf(Span(".bananas", 16, 40), Span(".cherries", 40, 72), Span("", 0, 72)), spans)
    }

    @Test
    fun alternativesInUper() {
        // Lunch-Box: 2 presence bits, the 2-bit index 01 of raisins, then its 1 bit
        val lunch = Jer.decode(LunchBox, """{"main":{"raisins":true}}""")
        val octets = Uper.encode(LunchBox, lunch)
        assertEquals("18", octets.toHex().uppercase())
        val (_, spans) = Uper.trace(LunchBox, octets)
        assertEquals(listOf(Span(".main.raisins", 4, 5), Span(".main", 2, 5), Span("", 0, 5)), spans)
    }

    @Test
    fun tooFewBitsInUper() {
        // Truncated: cherries needs bits 8 to 15, but the encoding ends at bit 8
        val failure = assertFailsWith<TraceException> { Uper.trace(MixedBowl, "45".hexToBytes()) }
        assertEquals(".cherries", failure.path)
        assertEquals(Triple(8, 16, 8), Triple(failure.from, failure.to, failure.end))
        assertEquals(listOf(Span("", 0, 16), Span(".cherries", 8, 16)), failure.open)
        assertEquals(listOf(Span(".bananas", 3, 8)), failure.spans)
        assertTrue(failure.reason.endsWith("8 are needed"), failure.reason)
    }

    @Test
    fun anAlternativeThatIsNotThere() {
        // Dessert has three alternatives, so its index takes 2 bits, and 11 is none of them (X.691 23.6)
        val failure = assertFailsWith<TraceException> { Uper.trace(Dessert, "C0".hexToBytes()) }
        assertEquals(Triple(0, 2, 8), Triple(failure.from, failure.to, failure.end))
        assertTrue(failure.message!!.contains("has no alternative 3"), failure.message)
    }

    @Test
    fun aTagThatIsNotThereInBer() {
        // Bananas has the wrong tag, 85 instead of 81: the span is its tag and length
        val failure = assertFailsWith<TraceException> { Ber.trace(MixedBowl, "300785010582020096".hexToBytes()) }
        assertEquals(Triple(16, 32, 72), Triple(failure.from, failure.to, failure.end))
    }

    @Test
    fun octetsAfterTheValueInDer() {
        val failure = assertFailsWith<TraceException> { Der.trace(MixedBowl, "300781010582020096FF".hexToBytes()) }
        assertEquals(listOf(Span("", 0, 80)), failure.open)
        assertEquals(Triple(72, 80, 80), Triple(failure.from, failure.to, failure.end))
        assertEquals(2, failure.spans.size)
        assertEquals("The value, bits 72 to 79: 1 octets after the value", failure.message)
    }
}
