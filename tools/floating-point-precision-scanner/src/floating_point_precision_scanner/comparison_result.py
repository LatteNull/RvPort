"""双端比较的 v2 扩展、Finding 和角色化证据身份。"""

from __future__ import annotations

from collections import Counter
from collections.abc import Mapping, Sequence
from typing import Any

from .canonical import semantic_digest, stable_id
from .comparison_protocol import COMPARISON_EXTENSION
from .comparison_registry import (
    COMPARISON_REGISTRY,
    COMPARISON_REGISTRY_DIGEST,
    COMPARISON_RULE_VERSION,
)
from .result_v2 import EXTENSION_ANALYSIS, _typed_reference, refresh_semantic_digest
from .rules import EvidenceRef, RuleAssessment


def fact_ref(candidate: Mapping[str, Any], fact: Mapping[str, Any]) -> str:
    return stable_id(
        "comparison-source-fact",
        {
            "role": candidate["role"],
            "configuration": candidate["configuration"],
            "revision": candidate["revision"],
            "fact": fact["fact_id"],
        },
    )


def references(pair: Mapping[str, Any]) -> tuple[EvidenceRef, ...]:
    refs = {
        fact_ref(candidate, fact)
        for candidate in (pair.get("source_candidate"), pair.get("target_candidate"))
        if candidate
        for fact in candidate["facts"]
    }
    return tuple(EvidenceRef("source_fact", reference) for reference in sorted(refs)[:128])


def finding(
    pair: Mapping[str, Any],
    assessment: RuleAssessment,
    semantic: Mapping[str, Any],
) -> dict[str, Any]:
    occurrences = [
        {
            "role": candidate["role"],
            "configuration": candidate["configuration"],
            "location": location,
        }
        for candidate in (pair.get("target_candidate"), pair.get("source_candidate"))
        if candidate
        for location in candidate["locations"]
    ]
    occurrences = list({semantic_digest(item): item for item in occurrences}.values())
    observed = semantic["conclusion"] == "observed_accuracy_regression"
    title = "目标实现的样本误差增大" if observed else "对应计算的数值语义存在差异"
    title_en = (
        "Target sample error increased"
        if observed
        else "Corresponding computations have different numerical semantics"
    )
    message = (
        "双方相对可信参考的误差已按显式合同复算；结论仅适用于记录的样本。"
        if observed
        else "已固定双方活动实现和局部语义维度；差异方向与业务精度要求需要结合输入域判断。"
    )
    message_en = (
        "Errors against the trusted reference were recomputed under the explicit contract; "
        "the conclusion covers the recorded samples only."
        if observed
        else "Both active implementations and local semantic dimensions are fixed; "
        "the direction and business impact depend on the input domain."
    )
    identity = {
        "pair": pair["id"],
        "rule": pair["rule"],
        "version": COMPARISON_RULE_VERSION,
        "semantic": semantic,
    }
    return {
        "finding_id": stable_id("comparison-finding", identity),
        "finding_code": pair["rule"],
        "rule_version": COMPARISON_RULE_VERSION,
        "assessment_id": assessment.assessment_id,
        "category": "numerical-comparison",
        "severity": "medium",
        "confidence": "high" if pair["state"] == "verified" else "medium",
        "evidence_origin": "deterministic",
        "requires_human_confirmation": pair["state"] != "verified",
        "location": occurrences[0]["location"] if occurrences else None,
        "related_locations": [],
        "comparison_occurrences": occurrences,
        "affected_count": 1,
        "evidence": [reference.to_dict() for reference in assessment.evidence],
        "title": title,
        "title_en": title_en,
        "message": message,
        "message_en": message_en,
        "impact": "可能影响结果位型、误差或特殊值行为。",
        "impact_en": "May affect result bits, error, or special-value behavior.",
        "suggestion": "依据两端证据和项目误差合同审查对应计算。",
        "suggestion_en": "Review both endpoints against the project error contract.",
        "test_suggestion": "使用相同输入及独立参考验证边界与特殊值。",
        "test_suggestion_en": (
            "Test boundary and special values with shared inputs and an independent reference."
        ),
        "validation_plan": {
            "input_classes": ["contract-domain"],
            "error_metrics": [semantic["metric"]] if semantic.get("metric") else [],
            "threshold_source": "user-provided",
            "repeat_strategy": "same-input-independent-reference",
        },
        "semantic": dict(semantic),
    }


def attach_comparison(
    result: dict[str, Any],
    *,
    enabled_rules: Sequence[str],
    configurations: Sequence[Mapping[str, Any]],
    configuration_pairs: Sequence[Mapping[str, Any]],
    candidates: Sequence[Mapping[str, Any]],
    pairs: Sequence[Mapping[str, Any]],
    records: Sequence[Mapping[str, Any]],
    selection_audit: Sequence[Mapping[str, Any]],
) -> None:
    analysis = result["extensions"][EXTENSION_ANALYSIS]
    analysis["analysisMode"] = "cross_architecture"
    scope = "crossArchitectureComparison" if enabled_rules else "factsOnly"
    result["scan"]["analysisScope"] = analysis["analysisScope"] = scope
    analysis["enabledRules"] = list(enabled_rules)
    analysis["ruleVersions"] = {code: COMPARISON_RULE_VERSION for code in enabled_rules}
    analysis["ruleDependencies"] = [
        item for item in COMPARISON_REGISTRY if item["code"] in enabled_rules
    ]
    analysis["ruleRegistryDigest"] = COMPARISON_REGISTRY_DIGEST
    values = []
    for candidate in candidates:
        values.append(
            {
                "id": candidate["id"],
                "role": candidate["role"],
                "configuration": candidate["configuration"],
                "rule": candidate["rule"],
                "selection": candidate["selection"],
                "reason": candidate["selection_reason"],
                "entity": candidate["entity"],
                "locations": candidate["locations"],
                "references": [fact_ref(candidate, fact) for fact in candidate["facts"]],
            }
        )
    counts = Counter(pair["state"] for pair in pairs)
    catalog = {item["id"]: item for item in analysis["objects"]}
    for candidate in values:
        for reference in candidate["references"]:
            catalog[reference] = _typed_reference({"kind": "source_fact", "ref": reference})
    analysis["objects"] = sorted(catalog.values(), key=lambda item: (item["kind"], item["id"]))
    result["extensions"][COMPARISON_EXTENSION] = {
        "schemaVersion": "1.0",
        "analysisMode": "cross_architecture",
        "configurations": list(configurations),
        "configurationPairs": list(configuration_pairs),
        "selectionProofs": list(selection_audit),
        "candidates": sorted(values, key=lambda item: item["id"]),
        "pairs": list(records),
        "coverage": {
            "plannedConfigurations": len(configurations),
            "completedConfigurations": sum(item["status"] == "complete" for item in configurations),
            "failedConfigurations": sum(
                item["status"] in {"failed", "invalid_request", "internal_error"}
                for item in configurations
            ),
            "unknownConfigurations": sum(
                item["status"] not in {"complete", "failed", "invalid_request", "internal_error"}
                for item in configurations
            ),
            "sourceCandidates": sum(item["role"] == "source" for item in candidates),
            "targetCandidates": sum(item["role"] == "target" for item in candidates),
            "pairs": len(pairs),
            **{
                state: counts[state]
                for state in ("verified", "assumed", "unpaired", "ambiguous", "unknown")
            },
        },
        "responsibility": {"architecture-specific-fp-api": "KBscanner"},
    }
    refresh_semantic_digest(result)


def validate_comparison(document: Mapping[str, Any]) -> list[str]:
    extension = document.get("extensions", {}).get(COMPARISON_EXTENSION)
    if extension is None:
        return []
    errors = set()
    configuration_keys = {(item["role"], item["id"]) for item in extension["configurations"]}
    if len(configuration_keys) != len(extension["configurations"]):
        errors.add("duplicate-comparison-configuration")
    configuration_pairs = {item["id"]: item for item in extension["configurationPairs"]}
    if len(configuration_pairs) != len(extension["configurationPairs"]):
        errors.add("duplicate-configuration-pair")
    candidates = {item["id"]: item for item in extension["candidates"]}
    if len(candidates) != len(extension["candidates"]):
        errors.add("duplicate-comparison-candidate")
    assessments = {item["id"] for item in document["extensions"][EXTENSION_ANALYSIS]["assessments"]}
    catalog = {item["id"] for item in document["extensions"][EXTENSION_ANALYSIS]["objects"]}
    pairs = set()
    for item in extension["pairs"]:
        config_pair = configuration_pairs.get(item["configurationPair"])
        if config_pair is None:
            errors.add("dangling-configuration-pair")
        if item["id"] in pairs:
            errors.add("duplicate-comparison-pair")
        pairs.add(item["id"])
        if item["assessmentId"] not in assessments:
            errors.add("dangling-comparison-assessment")
        for role in ("source", "target"):
            identifier = item[role]
            if identifier and (
                identifier not in candidates or candidates[identifier]["role"] != role
            ):
                errors.add("dangling-comparison-candidate")
            if (
                identifier in candidates
                and config_pair
                and candidates[identifier]["configuration"] != config_pair[role]
            ):
                errors.add("comparison-candidate-configuration-mismatch")
    for candidate in candidates.values():
        if (candidate["role"], candidate["configuration"]) not in configuration_keys:
            errors.add("dangling-candidate-configuration")
    coverage = extension["coverage"]
    expected_counts = Counter(item["state"] for item in extension["pairs"])
    expected_counts.update(
        plannedConfigurations=len(extension["configurations"]),
        completedConfigurations=sum(
            item["status"] == "complete" for item in extension["configurations"]
        ),
        failedConfigurations=sum(
            item["status"] in {"failed", "invalid_request", "internal_error"}
            for item in extension["configurations"]
        ),
        unknownConfigurations=sum(
            item["status"] not in {"complete", "failed", "invalid_request", "internal_error"}
            for item in extension["configurations"]
        ),
    )
    expected_counts.update(
        sourceCandidates=sum(item["role"] == "source" for item in candidates.values()),
        targetCandidates=sum(item["role"] == "target" for item in candidates.values()),
        pairs=len(extension["pairs"]),
    )
    if any(coverage[key] != expected_counts[key] for key in coverage):
        errors.add("comparison-coverage-mismatch")
    if any(
        reference not in catalog
        for candidate in candidates.values()
        for reference in candidate["references"]
    ):
        errors.add("dangling-comparison-fact")
    return sorted(errors)
