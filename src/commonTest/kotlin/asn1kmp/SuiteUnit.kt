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

/** A decode or encode function of a bridge: type, encoding, text and strict, giving the result as JSON. */
typealias BridgeFunction = (type: String, encoding: String, text: String, strict: Boolean) -> String

/**
 * A unit of the Open ASN.1 Test Suite (one ASN.1 source, usually a single .asn file of modules on one
 * feature): the bridge to its generated code and the resource path of its vectors.
 */
class SuiteUnit(
    val name: String,
    val types: () -> String,
    val decode: BridgeFunction,
    val encode: BridgeFunction,
    val vectors: String?,
)
