"""双端输入、精度附件、异常和预算完整链路的单元回归。"""

from copy import deepcopy

import pytest
from tests.unit.test_comparison_application import Frontend, dual_request
from tests.unit.test_comparison_protocol import accuracy_request

from floating_point_precision_scanner.application import Scanner
from floating_point_precision_scanner.budget import BudgetCoordinator
from floating_point_precision_scanner.canonical import semantic_digest
from floating_point_precision_scanner.comparison_protocol import COMPARISON_EXTENSION
from floating_point_precision_scanner.diagnostics import diagnostic
from floating_point_precision_scanner.frontend import FrontendFailure
from floating_point_precision_scanner.protocol import SchemaRegistry
from floating_point_precision_scanner.result_v2 import EXTENSION_ANALYSIS, EXTENSION_RUNTIME


class ScalarFrontend(Frontend):
    def ast(self, context):
        tree = super().ast(context)

        def replace(node):
            if "type" in node:
                node["type"]["qualType"] = node["type"]["qualType"].replace("long double", "float")
            for child in node.get("inner", []):
                replace(child)

        replace(tree)
        return tree


def accuracy_document(tmp_path):
    document = dual_request(tmp_path)
    document["rules"] = {"enabled": ["numerical-accuracy-regression"]}
    attachment = accuracy_request()
    for key in ("pairing_hints", "accuracy_contracts", "accuracy_evidence"):
        document[key] = attachment[key]
    for endpoint in document["endpoints"].values():
        endpoint["configurations"][0]["binary_digest"] = "b" * 64
    scanner = Scanner(ScalarFrontend())
    first = scanner.scan(document)
    evidence = document["accuracy_evidence"][0]
    for configuration in first["extensions"][COMPARISON_EXTENSION]["configurations"]:
        role = configuration["role"]
        evidence["identity"][role] = configuration["identity"]
        evidence["identity"][role + "_binary"] = "b" * 64
    evidence["identity"]["pairing_hint"] = semantic_digest(document["pairing_hints"][0])
    contract = document["accuracy_contracts"][0]
    evidence["identity"]["reference"] = semantic_digest(
        {key: contract[key] for key in ("reference_method", "reference_precision")}
    )
    document["trusted_evidence_digests"] = [semantic_digest(evidence)]
    return scanner, document


def reasons(result):
    return {item["reasonCode"] for item in result["extensions"][EXTENSION_ANALYSIS]["assessments"]}


def test_trusted_numeric_evidence_complete_pipeline(tmp_path):
    scanner, document = accuracy_document(tmp_path)
    result = scanner.scan(document)
    assert not SchemaRegistry().validate("result", result)
    assert result["scan"]["status"] == "complete"
    assert len(result["findings"]) == 1
    pair = result["extensions"][COMPARISON_EXTENSION]["pairs"][0]
    assert pair["conclusion"] == "observed_accuracy_regression"
    assert pair["domain"]["kind"] == "samples"
    assert pair["semantic"]["samples"][0]["targetError"] == "1/8388608"
    assert result["findings"][0]["conclusion"]["affectedCount"] == 1


@pytest.mark.parametrize(
    "change,expected",
    [
        (lambda d: d.pop("accuracy_contracts"), "accuracy_contract_missing"),
        (lambda d: d.pop("accuracy_evidence"), "accuracy_evidence_missing"),
        (lambda d: d.update(trusted_evidence_digests=[]), "accuracy_evidence_untrusted"),
        (
            lambda d: d["accuracy_contracts"][0].update(
                input_domain={"other": {"minimum": "0", "maximum": "1"}}
            ),
            "accuracy_parameter_binding_mismatch",
        ),
        (
            lambda d: d["accuracy_evidence"][0]["samples"][0].update(
                target={"format": "binary64", "bits": "3ff0000000000000"}
            ),
            "accuracy_output_format_mismatch",
        ),
        (
            lambda d: d["accuracy_evidence"][0]["identity"].update(target_binary="a" * 64),
            "accuracy_identity_mismatch",
        ),
    ],
)
def test_numeric_evidence_binding_errors(tmp_path, change, expected):
    scanner, document = accuracy_document(tmp_path)
    change(document)
    if "accuracy_contracts" not in document:
        document.pop("accuracy_evidence")
    if expected not in {
        "accuracy_evidence_untrusted",
        "accuracy_evidence_missing",
        "accuracy_contract_missing",
    }:
        document["trusted_evidence_digests"] = [semantic_digest(document["accuracy_evidence"][0])]
    result = scanner.scan(document)
    assert result["scan"]["status"] == "partial" and not result["findings"]
    assert expected in reasons(result)
    assert not SchemaRegistry().validate("result", result)


def test_accuracy_unsupported_result_type_and_unpaired(tmp_path):
    scanner, document = accuracy_document(tmp_path)
    for role in ("source", "target"):
        document["pairing_hints"][0][role]["signature"] = "long double (long double)"
    result = Scanner(Frontend()).scan(document)
    assert "unsupported_accuracy_output_format" in reasons(result)
    document["endpoints"]["target"] = {
        "role": "target",
        "availability": "missing",
        "reason": "未构建",
    }
    document["configuration_pairs"][0]["target"] = None
    result = scanner.scan(document)
    assert not result["findings"] and result["scan"]["status"] == "partial"
    assert all(
        item["conclusion"] == "insufficient_evidence"
        for item in result["extensions"][COMPARISON_EXTENSION]["pairs"]
    )


@pytest.mark.parametrize(
    "key",
    [
        "max_configuration_pairs",
        "max_matching_edges",
        "max_rule_assessments",
        "max_dispatch_paths",
        "max_rule_evidence_refs",
    ],
)
def test_zero_budget_retains_coverage_and_frontier(tmp_path, key):
    document = dual_request(tmp_path)
    document["budgets"] = {key: 0}
    result = Scanner(Frontend()).scan(document)
    assert result["scan"]["status"] == "partial"
    assert not result["findings"]
    extension = result["extensions"][COMPARISON_EXTENSION]
    assert (
        extension["coverage"]["sourceCandidates"] == extension["coverage"]["targetCandidates"] == 2
    )
    assert key in {
        item["budget"] for item in result["extensions"][EXTENSION_RUNTIME]["budgets"]["frontiers"]
    }
    assert not SchemaRegistry().validate("result", result)


def test_endpoint_fault_and_global_deadline_are_local(tmp_path, monkeypatch):
    import floating_point_precision_scanner.comparison_application as application

    original = application.collect_endpoint

    def broken(scanner, request, role, config, budget):
        if role == "target":
            raise FrontendFailure(
                diagnostic("frontend_unavailable", "test", "不可用", "Unavailable")
            )
        return original(scanner, request, role, config, budget)

    monkeypatch.setattr(application, "collect_endpoint", broken)
    document = dual_request(tmp_path)
    result = Scanner(Frontend()).scan(document)
    assert result["scan"]["status"] == "partial"
    assert result["extensions"][COMPARISON_EXTENSION]["coverage"]["sourceCandidates"] == 2

    def exhausted(*args):
        BudgetCoordinator({"max_files": 0}).consume("max_files", scope="test")

    monkeypatch.setattr(application, "collect_endpoint", exhausted)
    result = Scanner(Frontend()).scan(document)
    assert result["scan"]["status"] == "failed"
    assert not SchemaRegistry().validate("result", result)


def test_validate_rejects_structural_and_semantic_endpoint_errors(tmp_path):
    document = dual_request(tmp_path)
    document["unexpected"] = 1
    assert Scanner(Frontend()).validate_request(document)
    document.pop("unexpected")
    document["endpoints"]["target"]["configurations"][0]["input"]["translation_units"][0][
        "arguments"
    ] = ["clang", "a.c"]
    assert "compile_target_must_match_endpoint" in {
        item.diagnostic_code for item in Scanner(Frontend()).validate_request(document)
    }


def test_dual_cache_corruption_and_atomic_publish_failure_recompute(tmp_path, monkeypatch):
    from floating_point_precision_scanner import application
    from floating_point_precision_scanner.cache import AnalysisCache

    document = dual_request(tmp_path)
    document["cache"] = {"mode": "read-write", "root": ".cache"}
    scanner = Scanner(Frontend())
    cold = scanner.scan(document)
    paths = list((tmp_path / ".cache").rglob("*.json"))
    assert len(paths) == 2
    for path in paths:
        path.write_text("{broken")
    repaired = scanner.scan(document)
    assert repaired["findings"] == cold["findings"]
    assert "cache_entry_corrupt" in {item["code"] for item in repaired["diagnostics"]}

    def broken_replace(*args):
        raise OSError("atomic publication unavailable")

    monkeypatch.setattr(
        application, "AnalysisCache", lambda config: AnalysisCache(config, replace=broken_replace)
    )
    document["cache"]["mode"] = "write-only"
    failed_write = scanner.scan(document)
    assert failed_write["findings"] == cold["findings"]
    assert "cache_publish_failed" in {item["code"] for item in failed_write["diagnostics"]}
    assert not list((tmp_path / ".cache").rglob("*.tmp"))
    assert not SchemaRegistry().validate("result", failed_write)


@pytest.mark.parametrize(
    "mutation,expected",
    [
        (
            lambda e: e["configurations"].append(deepcopy(e["configurations"][0])),
            "duplicate-comparison-configuration",
        ),
        (
            lambda e: e["configurationPairs"].append(deepcopy(e["configurationPairs"][0])),
            "duplicate-configuration-pair",
        ),
        (
            lambda e: e["candidates"].append(deepcopy(e["candidates"][0])),
            "duplicate-comparison-candidate",
        ),
        (
            lambda e: e["pairs"][0].update(configurationPair="missing"),
            "dangling-configuration-pair",
        ),
        (lambda e: e["pairs"].append(deepcopy(e["pairs"][0])), "duplicate-comparison-pair"),
        (lambda e: e["pairs"][0].update(assessmentId="f" * 64), "dangling-comparison-assessment"),
        (
            lambda e: e["candidates"][0].update(configuration="missing"),
            "dangling-candidate-configuration",
        ),
        (
            lambda e: e["configurationPairs"][0].update(source="other"),
            "comparison-candidate-configuration-mismatch",
        ),
        (lambda e: e["coverage"].update(pairs=99), "comparison-coverage-mismatch"),
        (lambda e: e["candidates"][0]["references"].append("f" * 64), "dangling-comparison-fact"),
    ],
)
def test_comparison_reference_invariants(tmp_path, mutation, expected):
    result = Scanner(Frontend()).scan(dual_request(tmp_path))
    mutation(result["extensions"][COMPARISON_EXTENSION])
    assert expected in {
        item.diagnostic_code for item in SchemaRegistry().validate("result", result)
    }
