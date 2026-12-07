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

import asn1kmp.suite.SUITE_UNITS
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Checks that the unit encodes, decodes and rejects each of its vectors as the suite expects. */
fun checkSuiteUnit(name: String) {
    val unit = SUITE_UNITS.single { it.name == name }
    val types = Json.parseToJsonElement(unit.types()).jsonArray.map { it.jsonPrimitive.content }.toSet()
    assertTrue(types.isNotEmpty(), "$name has no types")
    val rows = SuiteRows.of(unit)
    if (unit.vectors != null) assertTrue(rows.isNotEmpty(), "$name has no rows")
    val problems = ArrayList<String>()
    for (row in rows) {
        val problem = if ("${row.module}.${row.type}" !in types) {
            "no such type"
        } else {
            try {
                SuiteRows.check(unit, row)
            } catch (e: Throwable) {
                e.toString()
            }
        }
        if (problem != null) problems.add("${row.scope} ${row.module}.${row.type} ${row.label} ${row.encoding}: $problem")
    }
    assertEquals(emptyList(), problems.take(30), "$name: ${problems.size} of ${rows.size} rows fail")
}

internal object SuiteRows {

    class Row(val scope: String, val module: String, val type: String, val label: String,
              val encoding: String, val octets: String, val jer: String, val clause: String) {
        val xml get() = encoding == "cxer" || encoding == "exer"
        val bridgeEncoding get() = if (xml) "xer" else encoding
        val text get() = if (xml) unescape(octets) else octets.uppercase()
    }

    private class Result(val ok: Boolean, val value: String?, val error: String?, val violations: List<String>)

    private fun result(text: String): Result {
        val json = Json.parseToJsonElement(text) as JsonObject
        return Result(json.getValue("ok").jsonPrimitive.boolean, json["value"]?.jsonPrimitive?.content,
            json["error"]?.jsonPrimitive?.content,
            json["violations"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty())
    }

    fun of(unit: SuiteUnit): List<Row> =
        (unit.vectors?.let { readTestResource(it) } ?: "").split('\n').drop(1).filter { it.isNotEmpty() }.map { line ->
            val cells = line.split('\t')
            Row(cells[0], cells[1], cells[2], cells[3], cells[4], cells[5], cells[6], cells[7])
        }

    /** The problem with a row, or null if it passes. */
    fun check(unit: SuiteUnit, row: Row): String? {
        val type = "${row.module}.${row.type}"
        fun encode(json: String, encoding: String = row.bridgeEncoding) = result(unit.encode(type, encoding, json, false))
        fun decode(hex: String) = result(unit.decode(type, row.bridgeEncoding, hex, false))
        when (row.scope) {
            "main" -> {
                val written = encode(row.jer)
                if (!written.ok) return "encode: ${written.error}"
                if (row.octets != "-" && written.value != row.text) {
                    return "written as ${written.value}, where ${row.clause} gives ${row.text}"
                }
                val read = decode(written.value!!)
                if (!read.ok) return "decode: ${read.error}"
                if (read.violations.isNotEmpty()) return "read with violations ${read.violations}"
                val again = encode(read.value!!)
                if (!again.ok) return "encode again: ${again.error}"
                if (again.value != written.value) return "read as ${read.value}, written again as ${again.value}"
                return null
            }
            "decode-only" -> {
                val read = decode(row.text)
                if (!read.ok) return "decode: ${read.error}"
                for (canonical in listOf("der", "oer", "uper")) {
                    val expected = encode(row.jer, canonical)
                    val actual = encode(read.value!!, canonical)
                    if (!expected.ok && !actual.ok) continue
                    if (expected.value != actual.value) return "read as ${read.value}, where ${row.clause} gives ${row.jer}"
                    return null
                }
                return "no encoding writes ${row.jer}"
            }
            else -> {
                val refused = if (row.octets == "-") encode(row.jer) else decode(row.text)
                if (!refused.ok || refused.violations.isNotEmpty()) return null
                return "accepted as ${refused.value}, where ${row.clause} refuses it"
            }
        }
    }

    /** Undoes the escapes of an XML cell: \t, \n and \\. */
    fun unescape(cell: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < cell.length) {
            val c = cell[i]
            if (c == '\\' && i + 1 < cell.length) {
                when (cell[i + 1]) {
                    't' -> out.append('\t')
                    'n' -> out.append('\n')
                    else -> out.append(cell[i + 1])
                }
                i += 2
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }
}

/** Checks that the fixtures have all their units and rows. */
class SuiteVectorTest {

    @Test
    fun theSuiteHasItsUnitsAndRows() {
        assertTrue(SUITE_UNITS.size >= 40, "${SUITE_UNITS.size} units")
        assertEquals(SUITE_UNITS.size, SUITE_UNITS.map { it.name }.toSet().size, "unit names")
        val count = SUITE_UNITS.sumOf { SuiteRows.of(it).size }
        assertTrue(count > 4000, "$count rows")
    }
}
