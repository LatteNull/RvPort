"""双端比较编排：事实分别摄取，配置显式配对，结论逐候选生成。"""

from __future__ import annotations

from collections.abc import Mapping
from typing import TYPE_CHECKING, Any, cast

from .budget import BudgetCoordinator, BudgetExceeded
from .canonical import semantic_digest, stable_id
from .comparison_entities import candidate_descriptors
from .comparison_inputs import collect_endpoint, endpoint_plan
from .comparison_pairing import match_candidates
from .comparison_protocol import (
    ComparisonRequest,
    parse_comparison_request,
    request_error,
)
from .comparison_registry import COMPARISON_RULE_VERSION
from .comparison_result import attach_comparison, fact_ref, finding, references
from .comparison_selection import apply_selection_evidence
from .comparison_semantics import compare_semantics
from .comparison_suppression import apply_comparison_suppressions
from .diagnostics import Diagnostic
from .frontend import FrontendFailure
from .numerical_accuracy import AccuracyInputError, evaluate_accuracy
from .result_v2 import EXTENSION_ANALYSIS, EXTENSION_ARTIFACTS, EXTENSION_PROFILES
from .rules import AssessmentStatus, RuleAssessment, RuleRun

if TYPE_CHECKING:
    from .application import Scanner


def validate_comparison_request(scanner: Scanner, document: Mapping[str, Any]) -> list[Diagnostic]:
    request, errors = parse_comparison_request(document, scanner.schemas)
    if request is None:
        return errors
    for role in ("source", "target"):
        for configuration in request.configurations(role):
            _, local = endpoint_plan(
                request, role, configuration, scanner.schemas, scanner.profiles
            )
            errors.extend(local)
            if not local:
                errors.extend(
                    scanner.validate_request(request.endpoint_request(role, configuration))
                )
    return errors


def _accuracy(
    request: ComparisonRequest,
    pair: Mapping[str, Any],
    snapshots: Mapping[tuple[str, str], Mapping[str, Any]],
) -> tuple[str, str, dict[str, Any]]:
    semantic: dict[str, Any] = {
        "conclusion": "insufficient_evidence",
        "domain": {"kind": "samples"},
    }
    if pair["state"] not in {"verified", "assumed"}:
        return "unknown", pair["basis"], semantic
    contract = next(
        (
            item
            for item in request.document.get("accuracy_contracts", [])
            if item["pairing_hint"] == pair["hint"]
        ),
        None,
    )
    evidence = next(
        (
            item
            for item in request.document.get("accuracy_evidence", [])
            if contract and item["contract_id"] == contract["id"]
        ),
        None,
    )
    hint = next(
        (item for item in request.document.get("pairing_hints", []) if item["id"] == pair["hint"]),
        None,
    )
    if contract:
        for role in ("source", "target"):
            entity = pair[f"{role}_candidate"]["entity"]
            if set(contract["input_domain"]) != {item["name"] for item in entity["parameters"]}:
                return "unknown", "accuracy_parameter_binding_mismatch", semantic
            output = entity["signature"].split("(", 1)[0].strip()
            expected_format = {
                "float": "binary32",
                "double": "binary64",
                "_Float16": "binary16",
            }.get(output)
            if expected_format is None:
                return "unknown", "unsupported_accuracy_output_format", semantic
            if evidence and any(
                sample[role]["format"] != expected_format for sample in evidence["samples"]
            ):
                return "unknown", "accuracy_output_format_mismatch", semantic
    identity = {
        "pairing_hint": semantic_digest(hint),
        "reference": semantic_digest(
            {key: contract[key] for key in ("reference_method", "reference_precision")}
        )
        if contract
        else "",
    }
    for role in ("source", "target"):
        candidate = pair[f"{role}_candidate"]
        configuration = candidate["configuration"]
        identity[role] = snapshots[role, configuration].get("identity", "")
        identity[f"{role}_binary"] = request.configurations(role)[configuration].get(
            "binary_digest", ""
        )
    try:
        result = evaluate_accuracy(
            contract,
            evidence,
            expected_identity=identity,
            trusted_digests=request.document.get("trusted_evidence_digests", []),
        )
    except AccuracyInputError as exc:
        return "unknown", str(exc), semantic
    semantic.update(
        conclusion=result.reason if result.status != "unknown" else "insufficient_evidence",
        samples=list(result.samples),
        contract=contract["id"] if contract else None,
        metric=contract["metric"] if contract else None,
    )
    semantic["domain"] = {
        "kind": "samples",
        "inputDigests": [sample["inputDigest"] for sample in result.samples],
        "contractDomain": contract["domain"] if contract else None,
    }
    return result.status, result.reason, semantic


def scan_comparison(scanner: Scanner, document: Mapping[str, Any]) -> dict[str, Any]:
    request, errors = parse_comparison_request(document, scanner.schemas)
    if request is None:
        return scanner._result(
            str(document.get("request_id", "invalid-request")),
            "invalid_request",
            0,
            0,
            0,
            0,
            [],
            errors,
            {},
            {},
            request_schema_version="2.0",
        )
    budget = BudgetCoordinator(
        {
            "max_configuration_pairs": 10000,
            "max_matching_edges": 100000,
            "max_dispatch_paths": 1024,
            "max_rule_assessments": 100000,
            "max_suppression_records": 1000,
            "max_rule_evidence_refs": 128,
            **request.document.get("budgets", {}),
        }
    )
    snapshots: dict[tuple[str, str], dict[str, Any]] = {}
    configurations: list[dict[str, Any]] = []
    candidates = []
    diagnostics: list[Diagnostic] = []
    for role in ("source", "target"):
        endpoint = request.document["endpoints"][role]
        if endpoint["availability"] == "missing":
            configurations.append(
                {"role": role, "id": "missing", "status": "unknown", "identity": None}
            )
            diagnostics.append(request_error(f"{role}_endpoint_missing"))
        for configuration_id in sorted(request.configurations(role)):
            try:
                snapshot = collect_endpoint(scanner, request, role, configuration_id, budget)
            except (FrontendFailure, BudgetExceeded) as exc:
                diagnostic = (
                    exc.diagnostic
                    if isinstance(exc, FrontendFailure)
                    else scanner._budget_diagnostic(exc)
                )
                snapshot = {"facts": [], "status": "failed", "diagnostics": [diagnostic]}
            snapshots[role, configuration_id] = snapshot
            diagnostics.extend(snapshot.get("diagnostics", []))
            configurations.append(
                {
                    "role": role,
                    "id": configuration_id,
                    "status": snapshot["status"],
                    "identity": snapshot.get("identity"),
                    "evidence": {
                        "profile": snapshot.get("result", {})
                        .get("extensions", {})
                        .get(EXTENSION_PROFILES, {}),
                        "artifacts": snapshot.get("result", {})
                        .get("extensions", {})
                        .get(EXTENSION_ARTIFACTS, {}),
                        "bundleDigests": snapshot.get("result", {})
                        .get("extensions", {})
                        .get(EXTENSION_ANALYSIS, {})
                        .get("bundleDigests", {}),
                        "preprocessing": snapshot.get("preprocessing", {}),
                    },
                }
            )
            for bundle in snapshot["facts"]:
                candidates.extend(
                    candidate_descriptors(
                        bundle,
                        role=role,
                        configuration=configuration_id,
                        revision=endpoint["source_revision"],
                        rules=request.enabled_rules,
                    )
                )
    selection_audit = apply_selection_evidence(
        candidates, request.document.get("selection_evidence", []), budget
    )
    pairs = []
    for config_pair in sorted(request.document["configuration_pairs"], key=lambda item: item["id"]):
        configuration_exhausted = False
        try:
            budget.consume(
                "max_configuration_pairs", scope="configuration-pairs", frontier=config_pair["id"]
            )
        except BudgetExceeded as exc:
            diagnostics.append(scanner._budget_diagnostic(exc))
            configuration_exhausted = True
        sides = {
            role: [
                candidate
                for candidate in candidates
                if candidate["role"] == role and candidate["configuration"] == config_pair[role]
            ]
            for role in ("source", "target")
        }
        pairs.extend(
            match_candidates(
                config_pair["id"],
                sides["source"],
                sides["target"],
                request.document.get("pairing_hints", []),
                budget,
                exhausted=configuration_exhausted,
            )
        )
    assessments, findings, records = [], [], []
    for pair in pairs:
        status, reason = "unknown", "rule_budget_exceeded"
        semantic: dict[str, Any] = {
            "conclusion": "insufficient_evidence",
            "domain": {"kind": "static-dimensions"},
        }
        try:
            budget.check_resources("comparison", pair["id"])
            budget.consume("max_rule_assessments", scope="comparison", frontier=pair["id"])
            if pair["rule"] == "numerical-accuracy-regression":
                status, reason, semantic = _accuracy(request, pair, snapshots)
            else:
                endpoint_snapshots = {
                    role: snapshots.get((role, pair[f"{role}_candidate"]["configuration"]), {})
                    if pair[f"{role}_candidate"]
                    else {}
                    for role in ("source", "target")
                }
                evaluation = compare_semantics(
                    pair, endpoint_snapshots["source"], endpoint_snapshots["target"]
                )
                status, reason = evaluation.status, evaluation.reason
                semantic.update(
                    conclusion=evaluation.conclusion,
                    source=evaluation.source,
                    target=evaluation.target,
                    dimensions=list(evaluation.dimensions),
                )
        except BudgetExceeded as exc:
            diagnostics.append(scanner._budget_diagnostic(exc))
        ref_count = len(
            {
                fact_ref(candidate, fact)
                for candidate in (pair.get("source_candidate"), pair.get("target_candidate"))
                if candidate
                for fact in candidate["facts"]
            }
        )
        ref_limit = min(128, int(budget.limits["max_rule_evidence_refs"]))
        if ref_count > ref_limit:
            budget.record_frontier(
                "max_rule_evidence_refs", scope="comparison", frontier=pair["id"], used=ref_count
            )
            status, reason = "unknown", "comparison_evidence_limit"
            semantic = {
                "conclusion": "insufficient_evidence",
                "domain": {"kind": "static-dimensions"},
            }
        assessment = RuleAssessment(
            stable_id(
                "comparison-assessment", {"pair": pair["id"], "version": COMPARISON_RULE_VERSION}
            ),
            pair["rule"],
            COMPARISON_RULE_VERSION,
            pair["id"],
            cast(AssessmentStatus, status),
            reason,
            references(pair)[:ref_limit],
        )
        assessments.append(assessment)
        semantic["pair"] = pair["id"]
        if status == "matched":
            findings.append(finding(pair, assessment, semantic))
        records.append(
            {
                "id": pair["id"],
                "configurationPair": pair["configuration_pair"],
                "source": pair["source"],
                "target": pair["target"],
                "state": pair["state"],
                "basis": pair["basis"],
                "assessmentId": assessment.assessment_id,
                "conclusion": semantic["conclusion"],
                "domain": semantic["domain"],
                "semantic": semantic,
            }
        )
    visible, suppressions = apply_comparison_suppressions(
        findings,
        request.document.get("suppressions", []),
        policy_as_of=request.document.get("policy_as_of"),
        max_records=int(budget.limits.get("max_suppression_records", 1000)),
        budget=budget,
    )
    rule_run = RuleRun(tuple(assessments), visible, (), tuple(findings))
    projected_facts = []
    for snapshot in snapshots.values():
        for bundle in snapshot["facts"]:
            projected_facts.append({"semantic_digest": bundle["semantic_digest"], "facts": []})
    for candidate in candidates:
        projected_facts.append(
            {
                "semantic_digest": semantic_digest(candidate),
                "facts": [
                    {**fact, "fact_id": fact_ref(candidate, fact)} for fact in candidate["facts"]
                ],
            }
        )
    counts = rule_run.counts
    complete_configs = sum(item["status"] == "complete" for item in configurations)
    failed_configs = sum(
        item["status"] in {"failed", "invalid_request", "internal_error"} for item in configurations
    )
    unknown_configs = len(configurations) - complete_configs - failed_configs
    status = (
        "failed"
        if failed_configs == len(configurations) and not counts["completed"]
        else "partial"
        if failed_configs or unknown_configs or counts["unknown"] or budget.snapshot()["frontiers"]
        else "complete"
    )
    result = scanner._result(
        request.request_id,
        status,
        len(configurations) + counts["planned"],
        complete_configs + counts["completed"],
        failed_configs,
        unknown_configs + counts["unknown"],
        projected_facts,
        diagnostics,
        {},
        {},
        rule_run=rule_run,
        enabled_rules=(),
        request_schema_version="2.0",
        budget_snapshot=budget.snapshot(),
        layers={
            "source": {
                "planned": len(configurations),
                "completed": complete_configs,
                "failed": failed_configs,
                "unknown": unknown_configs,
            }
        },
        policy_as_of=request.document.get("policy_as_of"),
        suppression_records=suppressions,
    )
    attach_comparison(
        result,
        enabled_rules=request.enabled_rules,
        configurations=configurations,
        configuration_pairs=request.document["configuration_pairs"],
        candidates=candidates,
        pairs=pairs,
        records=records,
        selection_audit=selection_audit,
    )
    return result
