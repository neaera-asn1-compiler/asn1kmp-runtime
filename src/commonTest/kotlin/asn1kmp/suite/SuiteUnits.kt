/*
 * Copyright 2026 Neaera Consulting LLC
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License.  You may obtain a copy
 * of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.  See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */

package asn1kmp.suite

import asn1kmp.SuiteUnit
import asn1kmp.checkSuiteUnit
import asn1kmp.suite.x208.any.decode as x208_any_decode
import asn1kmp.suite.x208.any.encode as x208_any_encode
import asn1kmp.suite.x208.any.types as x208_any_types
import asn1kmp.suite.x680.bit_string.decode as x680_bit_string_decode
import asn1kmp.suite.x680.bit_string.encode as x680_bit_string_encode
import asn1kmp.suite.x680.bit_string.types as x680_bit_string_types
import asn1kmp.suite.x680.boolean_null.decode as x680_boolean_null_decode
import asn1kmp.suite.x680.boolean_null.encode as x680_boolean_null_encode
import asn1kmp.suite.x680.boolean_null.types as x680_boolean_null_types
import asn1kmp.suite.x680.canonical_order.decode as x680_canonical_order_decode
import asn1kmp.suite.x680.canonical_order.encode as x680_canonical_order_encode
import asn1kmp.suite.x680.canonical_order.types as x680_canonical_order_types
import asn1kmp.suite.x680.character_strings.decode as x680_character_strings_decode
import asn1kmp.suite.x680.character_strings.encode as x680_character_strings_encode
import asn1kmp.suite.x680.character_strings.types as x680_character_strings_types
import asn1kmp.suite.x680.choice.decode as x680_choice_decode
import asn1kmp.suite.x680.choice.encode as x680_choice_encode
import asn1kmp.suite.x680.choice.types as x680_choice_types
import asn1kmp.suite.x680.constraints.decode as x680_constraints_decode
import asn1kmp.suite.x680.constraints.encode as x680_constraints_encode
import asn1kmp.suite.x680.constraints.types as x680_constraints_types
import asn1kmp.suite.x680.embedded_pdv.decode as x680_embedded_pdv_decode
import asn1kmp.suite.x680.embedded_pdv.encode as x680_embedded_pdv_encode
import asn1kmp.suite.x680.embedded_pdv.types as x680_embedded_pdv_types
import asn1kmp.suite.x680.enumerated.decode as x680_enumerated_decode
import asn1kmp.suite.x680.enumerated.encode as x680_enumerated_encode
import asn1kmp.suite.x680.enumerated.types as x680_enumerated_types
import asn1kmp.suite.x680.extensions.decode as x680_extensions_decode
import asn1kmp.suite.x680.extensions.encode as x680_extensions_encode
import asn1kmp.suite.x680.extensions.types as x680_extensions_types
import asn1kmp.suite.x680.external.decode as x680_external_decode
import asn1kmp.suite.x680.external.encode as x680_external_encode
import asn1kmp.suite.x680.external.types as x680_external_types
import asn1kmp.suite.x680.integer.decode as x680_integer_decode
import asn1kmp.suite.x680.integer.encode as x680_integer_encode
import asn1kmp.suite.x680.integer.types as x680_integer_types
import asn1kmp.suite.x680.lists.decode as x680_lists_decode
import asn1kmp.suite.x680.lists.encode as x680_lists_encode
import asn1kmp.suite.x680.lists.types as x680_lists_types
import asn1kmp.suite.x680.object_identifier.decode as x680_object_identifier_decode
import asn1kmp.suite.x680.object_identifier.encode as x680_object_identifier_encode
import asn1kmp.suite.x680.object_identifier.types as x680_object_identifier_types
import asn1kmp.suite.x680.octet_string.decode as x680_octet_string_decode
import asn1kmp.suite.x680.octet_string.encode as x680_octet_string_encode
import asn1kmp.suite.x680.octet_string.types as x680_octet_string_types
import asn1kmp.suite.x680.oid_iri.decode as x680_oid_iri_decode
import asn1kmp.suite.x680.oid_iri.encode as x680_oid_iri_encode
import asn1kmp.suite.x680.oid_iri.types as x680_oid_iri_types
import asn1kmp.suite.x680.real.decode as x680_real_decode
import asn1kmp.suite.x680.real.encode as x680_real_encode
import asn1kmp.suite.x680.real.types as x680_real_types
import asn1kmp.suite.x680.recursion.decode as x680_recursion_decode
import asn1kmp.suite.x680.recursion.encode as x680_recursion_encode
import asn1kmp.suite.x680.recursion.types as x680_recursion_types
import asn1kmp.suite.x680.sequence.decode as x680_sequence_decode
import asn1kmp.suite.x680.sequence.encode as x680_sequence_encode
import asn1kmp.suite.x680.sequence.types as x680_sequence_types
import asn1kmp.suite.x680.set.decode as x680_set_decode
import asn1kmp.suite.x680.set.encode as x680_set_encode
import asn1kmp.suite.x680.set.types as x680_set_types
import asn1kmp.suite.x680.tags.decode as x680_tags_decode
import asn1kmp.suite.x680.tags.encode as x680_tags_encode
import asn1kmp.suite.x680.tags.types as x680_tags_types
import asn1kmp.suite.x680.time_types.decode as x680_time_types_decode
import asn1kmp.suite.x680.time_types.encode as x680_time_types_encode
import asn1kmp.suite.x680.time_types.types as x680_time_types_types
import asn1kmp.suite.x680.unrestricted_string.decode as x680_unrestricted_string_decode
import asn1kmp.suite.x680.unrestricted_string.encode as x680_unrestricted_string_encode
import asn1kmp.suite.x680.unrestricted_string.types as x680_unrestricted_string_types
import asn1kmp.suite.x680.useful_types.decode as x680_useful_types_decode
import asn1kmp.suite.x680.useful_types.encode as x680_useful_types_encode
import asn1kmp.suite.x680.useful_types.types as x680_useful_types_types
import asn1kmp.suite.x681.instance_of.decode as x681_instance_of_decode
import asn1kmp.suite.x681.instance_of.encode as x681_instance_of_encode
import asn1kmp.suite.x681.instance_of.types as x681_instance_of_types
import asn1kmp.suite.x681.open_type_additions.decode as x681_open_type_additions_decode
import asn1kmp.suite.x681.open_type_additions.encode as x681_open_type_additions_encode
import asn1kmp.suite.x681.open_type_additions.types as x681_open_type_additions_types
import asn1kmp.suite.x681.open_types.decode as x681_open_types_decode
import asn1kmp.suite.x681.open_types.encode as x681_open_types_encode
import asn1kmp.suite.x681.open_types.types as x681_open_types_types
import asn1kmp.suite.x681.unconstrained_open_types.decode as x681_unconstrained_open_types_decode
import asn1kmp.suite.x681.unconstrained_open_types.encode as x681_unconstrained_open_types_encode
import asn1kmp.suite.x681.unconstrained_open_types.types as x681_unconstrained_open_types_types
import asn1kmp.suite.x682.contents.decode as x682_contents_decode
import asn1kmp.suite.x682.contents.encode as x682_contents_encode
import asn1kmp.suite.x682.contents.types as x682_contents_types
import asn1kmp.suite.x682.user_constraints.decode as x682_user_constraints_decode
import asn1kmp.suite.x682.user_constraints.encode as x682_user_constraints_encode
import asn1kmp.suite.x682.user_constraints.types as x682_user_constraints_types
import asn1kmp.suite.x690.lengths.decode as x690_lengths_decode
import asn1kmp.suite.x690.lengths.encode as x690_lengths_encode
import asn1kmp.suite.x690.lengths.types as x690_lengths_types
import asn1kmp.suite.x691.fragments.decode as x691_fragments_decode
import asn1kmp.suite.x691.fragments.encode as x691_fragments_encode
import asn1kmp.suite.x691.fragments.types as x691_fragments_types
import asn1kmp.suite.x691.padding.decode as x691_padding_decode
import asn1kmp.suite.x691.padding.encode as x691_padding_encode
import asn1kmp.suite.x691.padding.types as x691_padding_types
import asn1kmp.suite.x691.root_additions.decode as x691_root_additions_decode
import asn1kmp.suite.x691.root_additions.encode as x691_root_additions_encode
import asn1kmp.suite.x691.root_additions.types as x691_root_additions_types
import asn1kmp.suite.x691.time_rows.decode as x691_time_rows_decode
import asn1kmp.suite.x691.time_rows.encode as x691_time_rows_encode
import asn1kmp.suite.x691.time_rows.types as x691_time_rows_types
import asn1kmp.suite.x691.wide_alphabets.decode as x691_wide_alphabets_decode
import asn1kmp.suite.x691.wide_alphabets.encode as x691_wide_alphabets_encode
import asn1kmp.suite.x691.wide_alphabets.types as x691_wide_alphabets_types
import asn1kmp.suite.x691.wide_preambles.decode as x691_wide_preambles_decode
import asn1kmp.suite.x691.wide_preambles.encode as x691_wide_preambles_encode
import asn1kmp.suite.x691.wide_preambles.types as x691_wide_preambles_types
import asn1kmp.suite.x693.cxer_escapes.decode as x693_cxer_escapes_decode
import asn1kmp.suite.x693.cxer_escapes.encode as x693_cxer_escapes_encode
import asn1kmp.suite.x693.cxer_escapes.types as x693_cxer_escapes_types
import asn1kmp.suite.x693.exer_basic.decode as x693_exer_basic_decode
import asn1kmp.suite.x693.exer_basic.encode as x693_exer_basic_encode
import asn1kmp.suite.x693.exer_basic.types as x693_exer_basic_types
import asn1kmp.suite.x696.choice_tags.decode as x696_choice_tags_decode
import asn1kmp.suite.x696.choice_tags.encode as x696_choice_tags_encode
import asn1kmp.suite.x696.choice_tags.types as x696_choice_tags_types
import asn1kmp.suite.x697.array_instruction.decode as x697_array_instruction_decode
import asn1kmp.suite.x697.array_instruction.encode as x697_array_instruction_encode
import asn1kmp.suite.x697.array_instruction.types as x697_array_instruction_types
import asn1kmp.suite.x697.base64_instruction.decode as x697_base64_instruction_decode
import asn1kmp.suite.x697.base64_instruction.encode as x697_base64_instruction_encode
import asn1kmp.suite.x697.base64_instruction.types as x697_base64_instruction_types
import asn1kmp.suite.x697.instruction_default.decode as x697_instruction_default_decode
import asn1kmp.suite.x697.instruction_default.encode as x697_instruction_default_encode
import asn1kmp.suite.x697.instruction_default.types as x697_instruction_default_types
import asn1kmp.suite.x697.instruction_targets.decode as x697_instruction_targets_decode
import asn1kmp.suite.x697.instruction_targets.encode as x697_instruction_targets_encode
import asn1kmp.suite.x697.instruction_targets.types as x697_instruction_targets_types
import asn1kmp.suite.x697.name_instruction.decode as x697_name_instruction_decode
import asn1kmp.suite.x697.name_instruction.encode as x697_name_instruction_encode
import asn1kmp.suite.x697.name_instruction.types as x697_name_instruction_types
import asn1kmp.suite.x697.object_instruction.decode as x697_object_instruction_decode
import asn1kmp.suite.x697.object_instruction.encode as x697_object_instruction_encode
import asn1kmp.suite.x697.object_instruction.types as x697_object_instruction_types
import asn1kmp.suite.x697.text_instruction.decode as x697_text_instruction_decode
import asn1kmp.suite.x697.text_instruction.encode as x697_text_instruction_encode
import asn1kmp.suite.x697.text_instruction.types as x697_text_instruction_types
import asn1kmp.suite.x697.unwrapped_instruction.decode as x697_unwrapped_instruction_decode
import asn1kmp.suite.x697.unwrapped_instruction.encode as x697_unwrapped_instruction_encode
import asn1kmp.suite.x697.unwrapped_instruction.types as x697_unwrapped_instruction_types
import asn1kmp.suite.x697.visible_constraints.decode as x697_visible_constraints_decode
import asn1kmp.suite.x697.visible_constraints.encode as x697_visible_constraints_encode
import asn1kmp.suite.x697.visible_constraints.types as x697_visible_constraints_types
import kotlin.test.Test

// The units of the Open ASN.1 Test Suite (each one ASN.1 source of the suite), with their bridges
// and their vectors in the test resources
internal val SUITE_UNITS: List<SuiteUnit> = listOf(
    SuiteUnit(
        "x680.boolean_null",
        ::x680_boolean_null_types,
        ::x680_boolean_null_decode,
        ::x680_boolean_null_encode,
        "suite/x680/boolean_null.tsv",
    ),
    SuiteUnit(
        "x680.integer",
        ::x680_integer_types,
        ::x680_integer_decode,
        ::x680_integer_encode,
        "suite/x680/integer.tsv",
    ),
    SuiteUnit(
        "x680.enumerated",
        ::x680_enumerated_types,
        ::x680_enumerated_decode,
        ::x680_enumerated_encode,
        "suite/x680/enumerated.tsv",
    ),
    SuiteUnit("x680.real", ::x680_real_types, ::x680_real_decode, ::x680_real_encode, "suite/x680/real.tsv"),
    SuiteUnit(
        "x680.bit_string",
        ::x680_bit_string_types,
        ::x680_bit_string_decode,
        ::x680_bit_string_encode,
        "suite/x680/bit_string.tsv",
    ),
    SuiteUnit(
        "x680.octet_string",
        ::x680_octet_string_types,
        ::x680_octet_string_decode,
        ::x680_octet_string_encode,
        "suite/x680/octet_string.tsv",
    ),
    SuiteUnit(
        "x680.object_identifier",
        ::x680_object_identifier_types,
        ::x680_object_identifier_decode,
        ::x680_object_identifier_encode,
        "suite/x680/object_identifier.tsv",
    ),
    SuiteUnit(
        "x680.oid_iri",
        ::x680_oid_iri_types,
        ::x680_oid_iri_decode,
        ::x680_oid_iri_encode,
        "suite/x680/oid_iri.tsv",
    ),
    SuiteUnit(
        "x680.character_strings",
        ::x680_character_strings_types,
        ::x680_character_strings_decode,
        ::x680_character_strings_encode,
        "suite/x680/character_strings.tsv",
    ),
    SuiteUnit(
        "x680.canonical_order",
        ::x680_canonical_order_types,
        ::x680_canonical_order_decode,
        ::x680_canonical_order_encode,
        "suite/x680/canonical_order.tsv",
    ),
    SuiteUnit(
        "x680.useful_types",
        ::x680_useful_types_types,
        ::x680_useful_types_decode,
        ::x680_useful_types_encode,
        "suite/x680/useful_types.tsv",
    ),
    SuiteUnit(
        "x680.time_types",
        ::x680_time_types_types,
        ::x680_time_types_decode,
        ::x680_time_types_encode,
        "suite/x680/time_types.tsv",
    ),
    SuiteUnit(
        "x680.sequence",
        ::x680_sequence_types,
        ::x680_sequence_decode,
        ::x680_sequence_encode,
        "suite/x680/sequence.tsv",
    ),
    SuiteUnit("x680.set", ::x680_set_types, ::x680_set_decode, ::x680_set_encode, "suite/x680/set.tsv"),
    SuiteUnit("x680.lists", ::x680_lists_types, ::x680_lists_decode, ::x680_lists_encode, "suite/x680/lists.tsv"),
    SuiteUnit("x680.choice", ::x680_choice_types, ::x680_choice_decode, ::x680_choice_encode, "suite/x680/choice.tsv"),
    SuiteUnit("x680.tags", ::x680_tags_types, ::x680_tags_decode, ::x680_tags_encode, "suite/x680/tags.tsv"),
    SuiteUnit(
        "x680.extensions",
        ::x680_extensions_types,
        ::x680_extensions_decode,
        ::x680_extensions_encode,
        "suite/x680/extensions.tsv",
    ),
    SuiteUnit(
        "x680.recursion",
        ::x680_recursion_types,
        ::x680_recursion_decode,
        ::x680_recursion_encode,
        "suite/x680/recursion.tsv",
    ),
    SuiteUnit(
        "x680.embedded_pdv",
        ::x680_embedded_pdv_types,
        ::x680_embedded_pdv_decode,
        ::x680_embedded_pdv_encode,
        "suite/x680/embedded_pdv.tsv",
    ),
    SuiteUnit(
        "x680.external",
        ::x680_external_types,
        ::x680_external_decode,
        ::x680_external_encode,
        "suite/x680/external.tsv",
    ),
    SuiteUnit(
        "x680.unrestricted_string",
        ::x680_unrestricted_string_types,
        ::x680_unrestricted_string_decode,
        ::x680_unrestricted_string_encode,
        "suite/x680/unrestricted_string.tsv",
    ),
    SuiteUnit(
        "x680.constraints",
        ::x680_constraints_types,
        ::x680_constraints_decode,
        ::x680_constraints_encode,
        "suite/x680/constraints.tsv",
    ),
    SuiteUnit(
        "x681.open_types",
        ::x681_open_types_types,
        ::x681_open_types_decode,
        ::x681_open_types_encode,
        "suite/x681/open_types.tsv",
    ),
    SuiteUnit(
        "x681.open_type_additions",
        ::x681_open_type_additions_types,
        ::x681_open_type_additions_decode,
        ::x681_open_type_additions_encode,
        "suite/x681/open_type_additions.tsv",
    ),
    SuiteUnit(
        "x681.instance_of",
        ::x681_instance_of_types,
        ::x681_instance_of_decode,
        ::x681_instance_of_encode,
        "suite/x681/instance_of.tsv",
    ),
    SuiteUnit(
        "x681.unconstrained_open_types",
        ::x681_unconstrained_open_types_types,
        ::x681_unconstrained_open_types_decode,
        ::x681_unconstrained_open_types_encode,
        null,
    ),
    SuiteUnit(
        "x682.contents",
        ::x682_contents_types,
        ::x682_contents_decode,
        ::x682_contents_encode,
        "suite/x682/contents.tsv",
    ),
    SuiteUnit(
        "x682.user_constraints",
        ::x682_user_constraints_types,
        ::x682_user_constraints_decode,
        ::x682_user_constraints_encode,
        "suite/x682/user_constraints.tsv",
    ),
    SuiteUnit(
        "x690.lengths",
        ::x690_lengths_types,
        ::x690_lengths_decode,
        ::x690_lengths_encode,
        "suite/x690/lengths.tsv",
    ),
    SuiteUnit(
        "x691.fragments",
        ::x691_fragments_types,
        ::x691_fragments_decode,
        ::x691_fragments_encode,
        "suite/x691/fragments.tsv",
    ),
    SuiteUnit(
        "x691.wide_preambles",
        ::x691_wide_preambles_types,
        ::x691_wide_preambles_decode,
        ::x691_wide_preambles_encode,
        "suite/x691/wide_preambles.tsv",
    ),
    SuiteUnit(
        "x691.padding",
        ::x691_padding_types,
        ::x691_padding_decode,
        ::x691_padding_encode,
        "suite/x691/padding.tsv",
    ),
    SuiteUnit(
        "x691.wide_alphabets",
        ::x691_wide_alphabets_types,
        ::x691_wide_alphabets_decode,
        ::x691_wide_alphabets_encode,
        "suite/x691/wide_alphabets.tsv",
    ),
    SuiteUnit(
        "x691.root_additions",
        ::x691_root_additions_types,
        ::x691_root_additions_decode,
        ::x691_root_additions_encode,
        "suite/x691/root_additions.tsv",
    ),
    SuiteUnit(
        "x691.time_rows",
        ::x691_time_rows_types,
        ::x691_time_rows_decode,
        ::x691_time_rows_encode,
        "suite/x691/time_rows.tsv",
    ),
    SuiteUnit(
        "x696.choice_tags",
        ::x696_choice_tags_types,
        ::x696_choice_tags_decode,
        ::x696_choice_tags_encode,
        "suite/x696/choice_tags.tsv",
    ),
    SuiteUnit(
        "x697.array_instruction",
        ::x697_array_instruction_types,
        ::x697_array_instruction_decode,
        ::x697_array_instruction_encode,
        "suite/x697/array_instruction.tsv",
    ),
    SuiteUnit(
        "x697.base64_instruction",
        ::x697_base64_instruction_types,
        ::x697_base64_instruction_decode,
        ::x697_base64_instruction_encode,
        "suite/x697/base64_instruction.tsv",
    ),
    SuiteUnit(
        "x697.instruction_default",
        ::x697_instruction_default_types,
        ::x697_instruction_default_decode,
        ::x697_instruction_default_encode,
        "suite/x697/instruction_default.tsv",
    ),
    SuiteUnit(
        "x697.instruction_targets",
        ::x697_instruction_targets_types,
        ::x697_instruction_targets_decode,
        ::x697_instruction_targets_encode,
        "suite/x697/instruction_targets.tsv",
    ),
    SuiteUnit(
        "x697.name_instruction",
        ::x697_name_instruction_types,
        ::x697_name_instruction_decode,
        ::x697_name_instruction_encode,
        "suite/x697/name_instruction.tsv",
    ),
    SuiteUnit(
        "x697.object_instruction",
        ::x697_object_instruction_types,
        ::x697_object_instruction_decode,
        ::x697_object_instruction_encode,
        "suite/x697/object_instruction.tsv",
    ),
    SuiteUnit(
        "x697.text_instruction",
        ::x697_text_instruction_types,
        ::x697_text_instruction_decode,
        ::x697_text_instruction_encode,
        "suite/x697/text_instruction.tsv",
    ),
    SuiteUnit(
        "x697.unwrapped_instruction",
        ::x697_unwrapped_instruction_types,
        ::x697_unwrapped_instruction_decode,
        ::x697_unwrapped_instruction_encode,
        "suite/x697/unwrapped_instruction.tsv",
    ),
    SuiteUnit(
        "x697.visible_constraints",
        ::x697_visible_constraints_types,
        ::x697_visible_constraints_decode,
        ::x697_visible_constraints_encode,
        "suite/x697/visible_constraints.tsv",
    ),
    SuiteUnit(
        "x693.cxer_escapes",
        ::x693_cxer_escapes_types,
        ::x693_cxer_escapes_decode,
        ::x693_cxer_escapes_encode,
        "suite/x693/cxer_escapes.tsv",
    ),
    SuiteUnit(
        "x693.exer_basic",
        ::x693_exer_basic_types,
        ::x693_exer_basic_decode,
        ::x693_exer_basic_encode,
        "suite/x693/exer_basic.tsv",
    ),
    SuiteUnit("x208.any", ::x208_any_types, ::x208_any_decode, ::x208_any_encode, "suite/x208/any.tsv"),
)

// A test for each unit of the suite
class SuiteUnitTest {

    @Test
    fun x680_boolean_null() = checkSuiteUnit("x680.boolean_null")

    @Test
    fun x680_integer() = checkSuiteUnit("x680.integer")

    @Test
    fun x680_enumerated() = checkSuiteUnit("x680.enumerated")

    @Test
    fun x680_real() = checkSuiteUnit("x680.real")

    @Test
    fun x680_bit_string() = checkSuiteUnit("x680.bit_string")

    @Test
    fun x680_octet_string() = checkSuiteUnit("x680.octet_string")

    @Test
    fun x680_object_identifier() = checkSuiteUnit("x680.object_identifier")

    @Test
    fun x680_oid_iri() = checkSuiteUnit("x680.oid_iri")

    @Test
    fun x680_character_strings() = checkSuiteUnit("x680.character_strings")

    @Test
    fun x680_canonical_order() = checkSuiteUnit("x680.canonical_order")

    @Test
    fun x680_useful_types() = checkSuiteUnit("x680.useful_types")

    @Test
    fun x680_time_types() = checkSuiteUnit("x680.time_types")

    @Test
    fun x680_sequence() = checkSuiteUnit("x680.sequence")

    @Test
    fun x680_set() = checkSuiteUnit("x680.set")

    @Test
    fun x680_lists() = checkSuiteUnit("x680.lists")

    @Test
    fun x680_choice() = checkSuiteUnit("x680.choice")

    @Test
    fun x680_tags() = checkSuiteUnit("x680.tags")

    @Test
    fun x680_extensions() = checkSuiteUnit("x680.extensions")

    @Test
    fun x680_recursion() = checkSuiteUnit("x680.recursion")

    @Test
    fun x680_embedded_pdv() = checkSuiteUnit("x680.embedded_pdv")

    @Test
    fun x680_external() = checkSuiteUnit("x680.external")

    @Test
    fun x680_unrestricted_string() = checkSuiteUnit("x680.unrestricted_string")

    @Test
    fun x680_constraints() = checkSuiteUnit("x680.constraints")

    @Test
    fun x681_open_types() = checkSuiteUnit("x681.open_types")

    @Test
    fun x681_open_type_additions() = checkSuiteUnit("x681.open_type_additions")

    @Test
    fun x681_instance_of() = checkSuiteUnit("x681.instance_of")

    @Test
    fun x681_unconstrained_open_types() = checkSuiteUnit("x681.unconstrained_open_types")

    @Test
    fun x682_contents() = checkSuiteUnit("x682.contents")

    @Test
    fun x682_user_constraints() = checkSuiteUnit("x682.user_constraints")

    @Test
    fun x690_lengths() = checkSuiteUnit("x690.lengths")

    @Test
    fun x691_fragments() = checkSuiteUnit("x691.fragments")

    @Test
    fun x691_wide_preambles() = checkSuiteUnit("x691.wide_preambles")

    @Test
    fun x691_padding() = checkSuiteUnit("x691.padding")

    @Test
    fun x691_wide_alphabets() = checkSuiteUnit("x691.wide_alphabets")

    @Test
    fun x691_root_additions() = checkSuiteUnit("x691.root_additions")

    @Test
    fun x691_time_rows() = checkSuiteUnit("x691.time_rows")

    @Test
    fun x696_choice_tags() = checkSuiteUnit("x696.choice_tags")

    @Test
    fun x697_array_instruction() = checkSuiteUnit("x697.array_instruction")

    @Test
    fun x697_base64_instruction() = checkSuiteUnit("x697.base64_instruction")

    @Test
    fun x697_instruction_default() = checkSuiteUnit("x697.instruction_default")

    @Test
    fun x697_instruction_targets() = checkSuiteUnit("x697.instruction_targets")

    @Test
    fun x697_name_instruction() = checkSuiteUnit("x697.name_instruction")

    @Test
    fun x697_object_instruction() = checkSuiteUnit("x697.object_instruction")

    @Test
    fun x697_text_instruction() = checkSuiteUnit("x697.text_instruction")

    @Test
    fun x697_unwrapped_instruction() = checkSuiteUnit("x697.unwrapped_instruction")

    @Test
    fun x697_visible_constraints() = checkSuiteUnit("x697.visible_constraints")

    @Test
    fun x693_cxer_escapes() = checkSuiteUnit("x693.cxer_escapes")

    @Test
    fun x693_exer_basic() = checkSuiteUnit("x693.exer_basic")

    @Test
    fun x208_any() = checkSuiteUnit("x208.any")
}
