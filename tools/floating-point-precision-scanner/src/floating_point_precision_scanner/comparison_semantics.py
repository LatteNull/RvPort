"""局部双端数值维度比较；差异结论不等同于精度下降。"""

from __future__ import annotations

from collections.abc import Mapping, Sequence
from dataclasses import dataclass
from typing import Any

from .candidates import Candidate, local_evidence
from .canonical import semantic_digest
from .comparison_entities import point
from .comparison_intrinsics import numerical_intrinsic


@dataclass(frozen=True)
class SemanticComparison:
    status: str
    reason: str
    conclusion: str
    source: Mapping[str, Any]
    target: Mapping[str, Any]
    dimensions: tuple[str, ...]


def _type(name: str | None, profile: Mapping[str, Any]) -> Mapping[str, Any]:
    key = (name or "unknown").replace(" ", "_")
    value = profile.get("floating_types", {}).get(key)
    if not isinstance(value, Mapping):
        return {"name": name, "status": "unknown"}
    return {
        "name": name,
        "format": value.get("format"),
        "precision_bits": value.get("precision_bits"),
        "status": "known" if value.get("format") and value.get("precision_bits") else "unknown",
    }


def _capability(document: Mapping[str, Any], name: str) -> Mapping[str, Any] | None:
    field = document.get(name, {})
    return field.get("value") if field.get("status") == "known" else None


def _ordered(facts: Sequence[Mapping[str, Any]]) -> list[Mapping[str, Any]]:
    return sorted(
        facts,
        key=lambda fact: (
            str(point(fact.get("location") or fact.get("debug_location")).get("path", "")),
            int(point(fact.get("location") or fact.get("debug_location")).get("line", 0)),
            int(point(fact.get("location") or fact.get("debug_location")).get("column", 0)),
            int(fact.get("instruction_index", 0)),
        ),
    )


def ir_semantics(candidate: Mapping[str, Any], snapshot: Mapping[str, Any]) -> dict[str, Any]:
    local, bindings = local_evidence(
        Candidate(
            candidate["candidate"], tuple(candidate["facts"]), tuple(candidate["dependencies"])
        ),
        snapshot.get("ir_facts", []),
        snapshot.get("evidence", []),
    )
    faithful = [
        bundle for bundle in local if bundle.get("artifact", {}).get("profile") == "build-faithful"
    ]
    facts = _ordered([fact for bundle in faithful for fact in bundle.get("facts", [])])
    available = {
        fact["fact_id"]: fact
        for bundle in snapshot.get("ir_facts", [])
        if bundle.get("artifact", {}).get("profile") == "build-faithful"
        for fact in bundle.get("facts", [])
    }
    closure = {fact["fact_id"]: fact for fact in facts}
    pending = list(facts)
    incomplete = False
    while pending:
        fact = pending.pop()
        for reference in fact.get("operand_fact_ids", []):
            if reference in closure:
                continue
            dependency = available.get(reference)
            if (
                dependency is None
                or dependency.get("function") != fact.get("function")
                or len(closure) >= 512
            ):
                incomplete = True
                continue
            closure[reference] = dependency
            pending.append(dependency)
    facts = _ordered(list(closure.values()))
    local_unknown = any(
        item.get("blocking") and item.get("fact_id") in closure
        for bundle in snapshot.get("ir_facts", [])
        for item in bundle.get("unknowns", [])
    )
    index = {fact["fact_id"]: ordinal for ordinal, fact in enumerate(facts)}
    covered = {
        binding["source_fact_id"]
        for bundle in bindings
        for binding in bundle.get("bindings", [])
        if binding["ir_fact_id"] in index
    }
    relevant = {
        fact["fact_id"]
        for fact in candidate["facts"]
        if fact["fact_kind"] not in {"type", "literal", "function_summary"}
    }
    known = (
        bool(facts)
        and not incomplete
        and not local_unknown
        and relevant <= covered
        and not any(bundle.get("ambiguities") for bundle in bindings)
    )
    values = []
    for fact in facts:
        intrinsic = numerical_intrinsic(fact)
        if intrinsic and intrinsic["status"] != "known":
            known = False
        values.append(
            {
                key: fact.get(key)
                for key in (
                    "opcode",
                    "result_type",
                    "operand_types",
                    "operand_constants",
                    "predicate",
                    "fast_math_flags",
                    "instruction_attributes",
                    "callee",
                    "constrained",
                    "rounding_mode",
                    "exception_behavior",
                )
            }
            | {
                "intrinsic_semantics": intrinsic,
                "operands": [
                    index.get(reference, "external")
                    for reference in fact.get("operand_fact_ids", [])
                ],
            }
        )
    return {
        "status": "known" if known else "unknown",
        "operations": values,
        "capability": "build-faithful" if faithful else "missing",
    }


def semantic_view(candidate: Mapping[str, Any], snapshot: Mapping[str, Any]) -> dict[str, Any]:
    profile = snapshot["source_profile"].document
    context = snapshot.get("build_context")
    overlay = context.document if context else {}
    facts = _ordered(candidate["facts"])
    code = candidate["rule"]
    options = candidate["compile_context"]["effective_fp_options"]
    # provenance 解释编译选项来源，不是数值语义本身。
    policy = {key: value for key, value in options.items() if key != "provenance"}
    view: dict[str, Any] = {"status": "known", "dimensions": {}}
    dimensions = view["dimensions"]
    if code == "long-double-abi":
        dimensions["interface_precision"] = [_type("long double", profile) for _ in facts]
    elif code == "mixed-precision-conversion":
        dimensions["conversions"] = [
            {
                "source": _type(fact["payload"].get("source_type"), profile),
                "target": _type(fact["payload"].get("destination_type"), profile),
                "rounding_boundary": fact["payload"].get("storage_rounding_boundary"),
            }
            for fact in facts
        ]
    elif code == "math-library-variance":
        libm = _capability(overlay, "libm")
        # 库品牌、版本或路径不证明误差不同；只比较生产者固定的数值契约。
        contract = libm.get("accuracy_contract") if libm else None
        if not contract:
            view["status"] = "unknown"
        dimensions["library_contract"] = contract
        dimensions["calls"] = [
            {
                key: fact["payload"].get(key)
                for key in (
                    "callee",
                    "math_family",
                    "argument_types",
                    "argument_values",
                    "return_type",
                )
            }
            for fact in facts
        ]
    else:
        ir = ir_semantics(candidate, snapshot)
        dimensions["lowering"] = ir["operations"]
        view["status"] = ir["status"]
        if code == "unsafe-fp-optimization":
            dimensions["policy"] = policy
        elif code == "fma-contraction":
            dimensions["contraction"] = policy.get("fp_contract")
        elif code == "x87-excess-precision":
            evaluation = _capability(profile, "evaluation")
            dimensions["evaluation"] = (
                {key: value for key, value in evaluation.items() if key != "x87_extended_available"}
                if evaluation
                else None
            )
            if evaluation is None:
                view["status"] = "unknown"
            dimensions["excess_precision"] = policy.get("excess_precision")
        elif code == "floating-environment":
            dimensions["environment"] = _capability(overlay, "environment") or _capability(
                profile, "environment"
            )
            dimensions["actions"] = [
                {
                    key: fact["payload"].get(key)
                    for key in ("fenv_action", "argument_values", "enabled", "unknown_effect")
                }
                for fact in facts
            ]
            if any(fact["payload"].get("environment_region_unknown") for fact in facts):
                view["status"] = "unknown"
        elif code == "reduction-reassociation":
            dimensions["accumulation"] = [_type(fact.get("type"), profile) for fact in facts]
            dimensions["recurrence"] = [fact["payload"].get("operation") for fact in facts]
        elif code == "fragile-fp-comparison":
            dimensions["predicates"] = [
                {
                    key: fact["payload"].get(key)
                    for key in ("opcode", "operand_types", "operand_values", "use_context")
                }
                for fact in facts
            ]
            dimensions["special_value_policy"] = {
                key: policy.get(key) for key in ("no_nans", "no_infs", "no_signed_zeros")
            }
        else:
            view["status"] = "unknown"
    if '"status":"unknown"' in semantic_json(dimensions):
        view["status"] = "unknown"
    return view


def semantic_json(value: Any) -> str:
    from .canonical import canonical_json

    return canonical_json(value)


def compare_semantics(
    pair: Mapping[str, Any],
    source_snapshot: Mapping[str, Any],
    target_snapshot: Mapping[str, Any],
) -> SemanticComparison:
    source, target = pair.get("source_candidate"), pair.get("target_candidate")
    if pair["state"] not in {"verified", "assumed"} or not source or not target:
        return SemanticComparison("unknown", pair["basis"], "insufficient_evidence", {}, {}, ())
    left, right = semantic_view(source, source_snapshot), semantic_view(target, target_snapshot)
    dimensions = tuple(sorted(set(left["dimensions"]) | set(right["dimensions"])))
    # 明确的 AST 类型变化不依赖 lowering；其余规则不能拿配置默认值代替实际运算。
    if left["status"] != "known" or right["status"] != "known":
        return SemanticComparison(
            "unknown",
            "numerical_semantics_incomplete",
            "insufficient_evidence",
            left,
            right,
            dimensions,
        )
    different = semantic_digest(left["dimensions"]) != semantic_digest(right["dimensions"])
    return SemanticComparison(
        "matched" if different else "not_matched",
        "numerical_semantics_differ" if different else "no_difference_in_analyzed_dimensions",
        "semantic_difference" if different else "no_difference_in_analyzed_scope",
        left,
        right,
        dimensions,
    )
