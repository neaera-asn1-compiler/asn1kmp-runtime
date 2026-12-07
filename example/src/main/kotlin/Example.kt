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

import asn1kmp.runtime.Jer
import asn1kmp.runtime.Uper
import fruit.Fruit_Basket.Basket

fun main() {
    val octets = Uper.encode(Basket, Basket(apples = 3))
    val basket = Uper.decode(Basket, octets)
    println("UPER: " + Uper.encodeHex(Basket, basket))
    println("JER: " + Jer.encode(Basket, basket))
    println("Violations: " + Basket(apples = 30).checkConstraints())
}
