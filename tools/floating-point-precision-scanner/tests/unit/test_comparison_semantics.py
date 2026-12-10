"""双端数值语义规则的独立预期：共同缺陷、实际差异和缺失证据。"""

from copy import deepcopy
from types import SimpleNamespace

import pytest
from tests.helpers import RISCV, X86

from floating_point_precision_scanner.comparison_semantics import compare_semantics, semantic_view
from floating_point_precision_scanner.profiles import ProfileRegistry

RULE_KINDS = {
    "long-double-abi": ("type", "none"),
    "mixed-precision-conversion": ("conversion", "fptrunc"),
    "fma-contraction": ("arithmetic", "fadd"),
    "x87-excess-precision": ("arithmetic", "fadd"),
    "unsafe-fp-optimization": ("arithmetic", "fadd"),
    "floating-environment": ("environment", "call"),
    "reduction-reassociation": ("reduction", "fadd"),
    "fragile-fp-comparison": ("comparison", "fcmp"),
    "math-library-variance": ("call", "call"),
}


def inputs(code):
    kind, opcode = RULE_KINDS[code]
    location = {"path": "a.c", "line": 2, "column": 4}
    fact = {
        "fact_id": "source-fact",
        "fact_kind": kind,
        "type": "double",
        "location": location,
        "function_symbol": "f",
        "payload": {
            "opcode": "+",
            "source_type": "double",
            "destination_type": "float",
            "storage_rounding_boundary": True,
            "operation": "+=",
            "fma_candidate": True,
            "fenv_action": "changes_rounding",
            "argument_values": ["0"],
            "callee": "sin",
            "math_family": "sin",
            "argument_types": ["double"],
            "return_type": "double",
            "operand_types": ["double", "double"],
            "operand_values": [None, "0.0"],
            "use_context": "IfStmt",
        },
    }
    candidate = {
        "candidate": "c",
        "rule": code,
        "facts": [fact],
        "dependencies": [],
        "compile_context": {
            "effective_fp_options": {
                "fp_contract": "on",
                "no_nans": False,
                "no_infs": False,
                "no_signed_zeros": False,
                "excess_precision": "standard",
            }
        },
    }
    ir = {
        "fact_id": "ir-fact",
        "opcode": opcode,
        "function": "f",
        "debug_location": location,
        "result_type": "double",
        "operand_types": ["double", "double"],
        "operand_fact_ids": [],
        "fast_math_flags": [],
        "instruction_attributes": [],
        "predicate": "oeq" if opcode == "fcmp" else None,
        "callee": "fesetround" if kind == "environment" else None,
        "constrained": False,
        "rounding_mode": None,
        "exception_behavior": None,
    }
    snapshot = {
        "source_profile": ProfileRegistry().get(X86),
        "build_context": SimpleNamespace(
            document={
                "libm": {
                    "status": "known",
                    "value": {"family": "glibc", "accuracy_contract": "fixed-ulp-1"},
                }
            }
        ),
        "ir_facts": [{"artifact": {"profile": "build-faithful"}, "facts": [ir]}],
        "evidence": [
            {
                "bindings": [
                    {
                        "binding_id": "binding",
                        "source_fact_id": "source-fact",
                        "ir_fact_id": "ir-fact",
                        "confidence": "exact",
                        "method": "source-location",
                    }
                ],
                "ambiguities": [],
            }
        ],
    }
    return candidate, snapshot


def compare(code, mutate=None):
    source, left = inputs(code)
    target, right = deepcopy(source), deepcopy(left)
    if mutate:
        mutate(target, right)
    pair = {
        "state": "verified",
        "basis": "same_source_entity",
        "source_candidate": source,
        "target_candidate": target,
    }
    return compare_semantics(pair, left, right)


@pytest.mark.parametrize("code", RULE_KINDS)
def test_equal_analyzed_dimensions_are_not_migration_findings(code):
    result = compare(code)
    assert result.status == "not_matched"
    assert result.conclusion == "no_difference_in_analyzed_scope"
    assert result.dimensions


def test_long_double_uses_numeric_precision_not_layout_only():
    result = compare(
        "long-double-abi",
        lambda candidate, snapshot: snapshot.update(source_profile=ProfileRegistry().get(RISCV)),
    )
    assert result.status == "matched" and result.conclusion == "semantic_difference"

    def layout_only(candidate, snapshot):
        profile = deepcopy(snapshot["source_profile"].document)
        profile["floating_types"]["long_double"]["alignment_bits"] = 256
        snapshot["source_profile"] = SimpleNamespace(document=profile)

    assert compare("long-double-abi", layout_only).status == "not_matched"


@pytest.mark.parametrize(
    "code",
    [
        code
        for code in RULE_KINDS
        if code not in {"long-double-abi", "mixed-precision-conversion", "math-library-variance"}
    ],
)
def test_ir_dependent_rules_do_not_promote_profile_or_ast_to_actual_lowering(code):
    assert (
        compare(code, lambda candidate, snapshot: snapshot.update(ir_facts=[])).status == "unknown"
    )
    assert (
        compare(
            code,
            lambda candidate, snapshot: snapshot["ir_facts"][0]["artifact"].update(
                profile="source-preserving"
            ),
        ).status
        == "unknown"
    )


@pytest.mark.parametrize(
    "code",
    [
        "fma-contraction",
        "x87-excess-precision",
        "unsafe-fp-optimization",
        "floating-environment",
        "reduction-reassociation",
        "fragile-fp-comparison",
    ],
)
def test_actual_bound_lowering_difference_is_not_claimed_accuracy_loss(code):
    result = compare(
        code,
        lambda candidate, snapshot: snapshot["ir_facts"][0]["facts"][0].update(
            fast_math_flags=["nnan"]
        ),
    )
    assert result.status == "matched" and result.conclusion == "semantic_difference"
    assert result.source != result.target


def test_conversion_difference_common_defect_and_unknown_type():
    assert compare("mixed-precision-conversion").status == "not_matched"
    result = compare(
        "mixed-precision-conversion",
        lambda candidate, snapshot: candidate["facts"][0]["payload"].update(
            destination_type="double"
        ),
    )
    assert result.status == "matched"
    result = compare(
        "mixed-precision-conversion",
        lambda candidate, snapshot: candidate["facts"][0]["payload"].update(source_type=None),
    )
    assert result.status == "unknown"


def test_runtime_library_missing_or_different_contract():
    assert (
        compare(
            "math-library-variance", lambda candidate, snapshot: snapshot.update(build_context=None)
        ).status
        == "unknown"
    )
    result = compare(
        "math-library-variance",
        lambda candidate, snapshot: snapshot["build_context"]
        .document["libm"]["value"]
        .update(accuracy_contract="fixed-ulp-4"),
    )
    assert result.status == "matched"


def test_library_vendor_is_not_a_numerical_contract():
    result = compare(
        "math-library-variance",
        lambda candidate, snapshot: snapshot["build_context"]
        .document["libm"]["value"]
        .update(family="different"),
    )
    assert result.status == "not_matched"
    result = compare(
        "math-library-variance",
        lambda candidate, snapshot: snapshot["build_context"]
        .document["libm"]["value"]
        .pop("accuracy_contract"),
    )
    assert result.status == "unknown"


def test_ambiguous_binding_and_unknown_environment_are_local():
    assert (
        compare(
            "fma-contraction",
            lambda candidate, snapshot: snapshot["evidence"][0].update(
                ambiguities=[{"source_fact_ids": ["source-fact"]}]
            ),
        ).status
        == "unknown"
    )
    assert (
        compare(
            "floating-environment",
            lambda candidate, snapshot: candidate["facts"][0]["payload"].update(
                environment_region_unknown=True
            ),
        ).status
        == "unknown"
    )
    result = compare_semantics({"state": "unpaired", "basis": "target_only"}, {}, {})
    assert result.status == "unknown" and result.reason == "target_only"


def test_unrecognized_rule_is_not_safe():
    candidate, snapshot = inputs("unsafe-fp-optimization")
    candidate["rule"] = "unsupported"
    assert semantic_view(candidate, snapshot)["status"] == "unknown"


def test_operand_closure_preserves_constant_and_dependency_changes():
    candidate, snapshot = inputs("fma-contraction")
    fact = snapshot["ir_facts"][0]["facts"][0]
    dependency = {
        **deepcopy(fact),
        "fact_id": "dependency",
        "instruction_index": 0,
        "opcode": "fmul",
        "operand_constants": [None, "2.0"],
    }
    fact["operand_fact_ids"], fact["instruction_index"] = ["dependency"], 1
    snapshot["ir_facts"][0]["facts"].append(dependency)
    view = semantic_view(candidate, snapshot)
    assert view["status"] == "known"
    assert len(view["dimensions"]["lowering"]) == 2
    assert view["dimensions"]["lowering"][0]["operand_constants"] == [None, "2.0"]
    dependency["operand_fact_ids"] = ["ir-fact"]
    assert semantic_view(candidate, snapshot)["status"] == "known"
    dependency["function"] = "foreign"
    assert semantic_view(candidate, snapshot)["status"] == "unknown"
    snapshot["ir_facts"][0]["facts"].pop()
    assert semantic_view(candidate, snapshot)["status"] == "unknown"


def test_unknown_evaluation_capability_is_not_assumed():
    def mutate(candidate, snapshot):
        document = deepcopy(snapshot["source_profile"].document)
        document["evaluation"] = {"status": "unknown"}
        snapshot["source_profile"] = SimpleNamespace(document=document)

    assert compare("x87-excess-precision", mutate).status == "unknown"
