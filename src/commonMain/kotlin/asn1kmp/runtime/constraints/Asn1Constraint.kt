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

package asn1kmp.runtime.constraints

/**
 * An ASN.1 subtype constraint (X.680 clause 49 to 51).  Instances are immutable and are built
 * with [Constraints].
 */
interface Asn1Constraint {

    /**
     * @param value The value: a value of a generated type or a plain one, or the size or a
     *     character of one inside a SIZE or FROM constraint
     * @param strict Whether a value outside the root of an extensible constraint is refused
     * @return Whether the value satisfies the constraint.  A constraint that doesn't apply to
     *     the kind of value is satisfied.
     */
    fun permits(value: Any?, strict: Boolean): Boolean

    /** [permits] for an INTEGER, or a size, without boxing it. */
    fun permits(value: Long, strict: Boolean): Boolean = permits(value as Any?, strict)

    /** The constraint in ASN.1 notation, without the enclosing parentheses. */
    fun describe(): String

    /**
     * Adds a description of each way the value violates the constraint.
     *
     * @param path Where the value is, eg Basket.fruits[2].weight
     */
    fun check(value: Any?, path: String, strict: Boolean, violations: MutableList<String>) {
        if (!permits(value, strict)) {
            violations.add(Constraints.message(path, value, this))
        }
    }

    /** [check] for an INTEGER, which is boxed only when it violates the constraint. */
    fun check(value: Long, path: String, strict: Boolean, violations: MutableList<String>) {
        if (!permits(value, strict)) check(value as Any?, path, strict, violations)
    }
}

/** The presence constraint of a component in WITH COMPONENTS. */
enum class Presence {
    /** No presence constraint was written. */
    NONE,
    PRESENT,
    ABSENT,
    OPTIONAL
}

/**
 * A value of a generated type, which can be checked against the constraints of its type and of
 * everything in it.
 */
interface Asn1Checked {

    /**
     * @param strict Whether a value outside the root of an extensible constraint is a violation
     * @return A description of each violation, empty if there are none
     */
    fun checkConstraints(strict: Boolean = false): List<String> =
        if (asn1Valid(strict)) emptyList() else ArrayList<String>().also { checkConstraints(asn1TypeName, strict, it) }

    /**
     * Whether [checkConstraints] finds no violation, without describing them.  Generated types
     * have one that builds no paths or messages; this one is for those generated before it.
     */
    fun asn1Valid(strict: Boolean): Boolean = ArrayList<String>().also { checkConstraints("", strict, it) }.isEmpty()

    /**
     * @param path Where the value is, which the descriptions begin with
     */
    fun checkConstraints(path: String, strict: Boolean, violations: MutableList<String>) {}

    /** The name of the type, where the path of a value that is checked on its own begins */
    val asn1TypeName: String

    /**
     * The value that a constraint compares: the number, boolean, string or list that a value
     * class holds.  Other values are compared as they are.
     */
    val asn1Value: Any? get() = this
}

/**
 * A component of a SEQUENCE or SET, or the chosen alternative of a CHOICE.
 *
 * @param name The name in the ASN.1
 * @param value The value, or null if it is absent.  A component equal to its DEFAULT is absent.
 * @param optional Whether it may be absent: it is OPTIONAL, has a DEFAULT or is an extension
 *     addition
 */
class Asn1Component(val name: String, val value: Any?, val optional: Boolean = false)

/** A SEQUENCE, SET or CHOICE value, as WITH COMPONENTS reads it. */
interface Asn1Structure : Asn1Checked {

    /** The components of a SEQUENCE or SET, or the chosen alternative of a CHOICE */
    fun asn1Components(): List<Asn1Component>

    val asn1Choice: Boolean get() = false
}
