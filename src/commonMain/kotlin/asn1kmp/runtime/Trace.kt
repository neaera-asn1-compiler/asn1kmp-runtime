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
 * Where the parts of a value are in its encoding, which a decoder records when the buffer it reads
 * has a trace: codecs generated with tracing call enter and exit of the buffer around each
 * component, alternative and item.
 */
class Trace {

    /**
     * The bits of a part of the value.
     *
     * @param path As in a constraint violation without the name of the type, eg `.fruit[1].apple`,
     *     or empty for the whole value
     * @param from The first bit, from the start of the encoding
     * @param to The bit after the last
     */
    data class Span(val path: String, val from: Int, val to: Int)

    private val paths = ArrayList<String>()
    private val starts = ArrayList<Int>()
    private val recorded = ArrayList<Span>()

    // The bits of the last read, and where the bits it could read ended
    private var readFrom = 0
    private var readTo = 0
    private var readEnd = 0

    /** In the order they end, the whole value last */
    val spans: List<Span> get() = recorded

    internal fun enter(segment: String, at: Int) {
        paths.add((paths.lastOrNull() ?: "") + segment)
        starts.add(at)
    }

    internal fun exit(at: Int) {
        val from = starts.removeAt(starts.size - 1)
        recorded.add(Span(paths.removeAt(paths.size - 1), from, maxOf(from, at)))
    }

    internal fun reading(from: Int, to: Int, end: Int) {
        if (to > from) {
            readFrom = from
            readTo = to
            readEnd = end
        }
    }

    private fun failure(e: Exception): TraceException {
        val open = ArrayList<Span>()
        open.add(Span("", 0, readTo))
        for (i in paths.indices) {
            open.add(Span(paths[i], starts[i], maxOf(starts[i], readTo)))
        }
        return TraceException(e.message ?: e.toString(), open, readFrom, readTo, readEnd, recorded.toList(), e)
    }

    companion object {
        /**
         * Decodes an encoding with a trace.
         *
         * @param strict Whether the encoding is DER, which has nothing after the value
         * @return The value, and where its parts are
         * @throws TraceException Where the decoding failed and why
         */
        fun <T> of(bytes: ByteArray, strict: Boolean = false, decode: (BitBuffer) -> T): Pair<T, List<Span>> {
            val bits = BitBuffer.wrap(bytes)
            bits.strict = strict
            val trace = Trace()
            bits.trace = trace
            try {
                val value = decode(bits)
                if (strict && !bits.isEmpty) {
                    bits.readRest()
                    throw IllegalArgumentException("${bits.length / 8} octets after the value")
                }
                trace.recorded.add(Span("", 0, bits.position))
                return Pair(value, trace.spans)
            } catch (e: Exception) {
                throw trace.failure(e)
            }
        }
    }
}

/**
 * A decoding with a trace that failed, and where.
 *
 * @param reason What the decoder found wrong
 * @param open The whole value, path empty, then each part being read when it failed, the
 *     outermost first, from its first bit to [to]
 * @param from The first bit being read when it failed, from the start of the encoding
 * @param to The bit after the last being read
 * @param end Where the bits that the read could have ended, before [to] when there were too few:
 *     the end of the encoding, or of the content of a length
 * @param spans The parts read before it, in the order they ended
 */
class TraceException(
    val reason: String,
    val open: List<Trace.Span>,
    val from: Int,
    val to: Int,
    val end: Int,
    val spans: List<Trace.Span>,
    cause: Throwable
) : IllegalArgumentException(describe(open.last().path, from, to, reason), cause) {

    /** The innermost part being read, eg `.fruit[1].apple`, or empty for the whole value */
    val path: String get() = open.last().path

    private companion object {
        fun describe(path: String, from: Int, to: Int, reason: String): String {
            val part = path.ifEmpty { "The value" }
            val bits = when {
                to <= from -> "at bit $from"
                to - from == 1 -> "bit $from"
                else -> "bits $from to ${to - 1}"
            }
            return "$part, $bits: $reason"
        }
    }
}
