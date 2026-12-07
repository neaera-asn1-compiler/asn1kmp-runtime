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

import asn1kmp.runtime.ObjectIdentifiers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Arcs past 63 bits (X.690 8.19.2 sets no bound on a subidentifier), on each side of a Long. */
class ObjectIdentifiersTest {

    private fun octets(hex: String) = ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private fun hex(octets: ByteArray) = octets.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0').uppercase() }

    private fun both(hex: String, relative: Boolean, text: String) {
        assertEquals(text, ObjectIdentifiers.text(octets(hex), relative, true))
        assertEquals(hex, hex(ObjectIdentifiers.octets(text, relative)))
    }

    @Test
    fun arcsPastALongAreRead() {
        both("FFFFFFFFFFFFFFFF7F", true, "9223372036854775807")
        both("8180808080808080800001", true, "9223372036854775808.1")
        both("FFFFFFFFFFFFFFFF7F", false, "2.9223372036854775727")
        both("8280808080808080805003", false, "2.18446744073709551616.3")
        // asn1-test-suite tc22, an arc of 77 bits
        both("FFFFFFFFFFFFFFFFFFFF0F8503020203", false, "2.151115727451828646838079.643.2.2.3")
    }

    @Test
    fun aLargeArcInMoreOctetsIsReadInBer() {
        assertEquals("9223372036854775808", ObjectIdentifiers.text(octets("808081808080808080808000"), true, false))
        assertFailsWith<IllegalArgumentException> { ObjectIdentifiers.text(octets("808081808080808080808000"), true, true) }
    }

    @Test
    fun anArcIsDigits() {
        assertFailsWith<IllegalArgumentException> { ObjectIdentifiers.octets("1.-2", false) }
        assertFailsWith<IllegalArgumentException> { ObjectIdentifiers.octets("1.2.", false) }
        assertFailsWith<IllegalArgumentException> { ObjectIdentifiers.octets("1234567890.2", false) }
    }
}
