"""双端输入的严格结构、引用关系和旧链路适配。"""

from copy import deepcopy

import pytest

from floating_point_precision_scanner import CLANG_VERSION
from floating_point_precision_scanner.comparison_protocol import (
    COMPARISON_RULES,
    parse_comparison_request,
    safe_selector_path,
)
from floating_point_precision_scanner.protocol import SchemaRegistry, parse_request


def request_document():
    endpoints = {}
    for role, arch, profile in (
        ("source", "x86_64", "x86_64-linux-gnu"),
        ("target", "riscv64", "riscv64-linux-gnu"),
    ):
        endpoints[role] = {
            "role": role,
            "availability": "available",
            "project_root": "/project",
            "source_revision": "revision-1",
            "configurations": [
                {
                    "id": "default",
                    "profile": profile + "@1.0",
                    "compiler": {
                        "family": "clang",
                        "version": CLANG_VERSION,
                        "target": arch + "-unknown-linux-gnu",
                        "toolchain_digest": "a" * 64,
                    },
                    "input": {
                        "translation_units": [
                            {"file": "a.c", "directory": "/project", "arguments": ["clang", "a.c"]}
                        ]
                    },
                }
            ],
        }
    return {
        "kind": "FloatingPointPrecisionScanRequest",
        "schema_version": "2.0",
        "analysis_mode": "cross_architecture",
        "request_id": "test",
        "endpoints": endpoints,
        "configuration_pairs": [{"id": "pair", "source": "default", "target": "default"}],
    }


def test_defaults_isolation_and_adaptation():
    document = request_document()
    parsed, errors = parse_comparison_request(document, SchemaRegistry())
    assert parsed and not errors and len(parsed.enabled_rules) == 10
    assert "architecture-specific-fp-api" not in parsed.enabled_rules
    document["request_id"] = "changed"
    assert parsed.request_id == "test"
    for role in ("source", "target"):
        legacy = parsed.endpoint_request(role, "default")
        assert legacy["rules"] == {"enabled": []}
        assert legacy["source_profile"] == legacy["target_profile"]
        adapted, errors = parse_request(legacy, SchemaRegistry())
        assert adapted and not errors and adapted.rules_enabled == ()


@pytest.mark.parametrize(
    "rules,expected",
    [
        ({"enabled": []}, ()),
        ({"enabled": ["numerical-accuracy-regression"]}, ("numerical-accuracy-regression",)),
        ({"disabled": ["numerical-accuracy-regression"]}, COMPARISON_RULES[:-1]),
    ],
)
def test_explicit_rule_sets(rules, expected):
    document = request_document()
    document["rules"] = rules
    parsed, errors = parse_comparison_request(document, SchemaRegistry())
    assert not errors and parsed.enabled_rules == expected


@pytest.mark.parametrize(
    "rules,code",
    [
        ({"enabled": ["architecture-specific-fp-api"]}, "rules_not_available"),
        ({"versions": {"not-real": "2.0"}}, "rules_not_available"),
        ({"versions": {"fma-contraction": "1.2"}}, "rule_version_unsupported"),
        (
            {"enabled": ["fma-contraction"], "disabled": ["fma-contraction"]},
            "conflicting_rule_selection",
        ),
    ],
)
def test_rule_errors(rules, code):
    document = request_document()
    document["rules"] = rules
    parsed, errors = parse_comparison_request(document, SchemaRegistry())
    assert parsed is None and code in {item.diagnostic_code for item in errors}


@pytest.mark.parametrize(
    "field,value",
    [
        ("schema_version", "3.0"),
        ("analysis_mode", "legacy"),
        ("extra", True),
        ("configuration_pairs", []),
        ("budgets", {"arbitrary": 10}),
    ],
)
def test_strict_schema(field, value):
    document = request_document()
    document[field] = value
    assert parse_comparison_request(document, SchemaRegistry())[0] is None


def test_missing_endpoint_is_explicit():
    document = request_document()
    document["endpoints"]["target"] = {
        "role": "target",
        "availability": "missing",
        "reason": "未构建",
    }
    assert parse_comparison_request(document, SchemaRegistry())[0] is None
    document["configuration_pairs"][0]["target"] = None
    parsed, errors = parse_comparison_request(document, SchemaRegistry())
    assert parsed and not errors and parsed.configurations("target") == {}
    document["endpoints"]["target"]["configurations"] = []
    assert parse_comparison_request(document, SchemaRegistry())[0] is None


@pytest.mark.parametrize(
    "field,value,code",
    [
        ("role", "target", "endpoint_role_mismatch"),
        ("version", "20.0", "compiler_version_mismatch"),
        ("target", "riscv64-linux-gnu", "configuration_architecture_mismatch"),
    ],
)
def test_endpoint_identity(field, value, code):
    document = request_document()
    endpoint = document["endpoints"]["source"]
    if field == "role":
        endpoint[field] = value
    else:
        endpoint["configurations"][0]["compiler"][field] = value
    assert code in {
        item.diagnostic_code for item in parse_comparison_request(document, SchemaRegistry())[1]
    }


def test_duplicate_and_dangling_configuration():
    document = request_document()
    configs = document["endpoints"]["source"]["configurations"]
    configs.append(deepcopy(configs[0]))
    assert "duplicate_configuration_id" in {
        e.diagnostic_code for e in parse_comparison_request(document, SchemaRegistry())[1]
    }
    document = request_document()
    document["configuration_pairs"].append(
        {"id": "other", "source": "default", "target": "default"}
    )
    assert "duplicate_configuration_pair" in {
        e.diagnostic_code for e in parse_comparison_request(document, SchemaRegistry())[1]
    }
    document["configuration_pairs"][1]["source"] = "absent"
    assert "configuration_pair_reference_invalid" in {
        e.diagnostic_code for e in parse_comparison_request(document, SchemaRegistry())[1]
    }


@pytest.mark.parametrize("path", ["../a", "/a", "C:/a", r"a\b", "*", "**/*", ".", "a?.c", ""])
def test_unsafe_selector(path):
    assert not safe_selector_path(path)


def test_cache_and_budget_adaptation():
    document = request_document()
    document["cache"] = {"mode": "read-write", "root": ".cache"}
    document["budgets"] = {
        "max_configuration_pairs": 1,
        "max_matching_edges": 2,
        "max_dispatch_paths": 3,
        "max_files": 4,
    }
    parsed, errors = parse_comparison_request(document, SchemaRegistry())
    assert parsed and not errors
    adapted = parsed.endpoint_request("target", "default")
    assert adapted["cache"]["root"] == "/project/.cache/target/default"
    assert adapted["budgets"] == {"max_files": 4}
    document["cache"]["root"] = "../escape"
    assert parse_comparison_request(document, SchemaRegistry())[0] is None


def accuracy_request():
    from tests.unit.test_numerical_accuracy import contract, evidence

    document = request_document()
    selector = {"path": "a.c", "symbol": "f", "signature": "float (float)"}
    document["pairing_hints"] = [
        {
            "id": "hint",
            "configuration_pair": "pair",
            "source": selector,
            "target": dict(selector),
            "basis": "explicit_mapping",
            "description": "相同计算",
            "description_en": "Same computation",
        }
    ]
    policy = contract(pairing_hint="hint", preconditions=[], reference_precision=256)
    document["accuracy_contracts"] = [policy]
    samples = evidence(policy)
    samples.update(
        contract_id=policy["id"],
        producer="offline-validator@1.0",
        environment="fixed-container",
        identity={
            key: "a" * 64
            for key in (
                "source",
                "target",
                "source_binary",
                "target_binary",
                "pairing_hint",
                "reference",
            )
        },
    )
    document["accuracy_evidence"] = [samples]
    return document


@pytest.mark.parametrize(
    "mutation,code",
    [
        (
            lambda d: d["pairing_hints"].append(deepcopy(d["pairing_hints"][0])),
            "duplicate_pairing_hint",
        ),
        (
            lambda d: d["pairing_hints"][0].update(configuration_pair="missing"),
            "pairing_hint_reference_invalid",
        ),
        (
            lambda d: d["pairing_hints"][0]["source"].update(path="../escape.c"),
            "pairing_selector_path_invalid",
        ),
        (
            lambda d: d["accuracy_contracts"].append(deepcopy(d["accuracy_contracts"][0])),
            "duplicate_accuracy_contract",
        ),
        (
            lambda d: d["accuracy_contracts"][0].update(pairing_hint="absent"),
            "accuracy_hint_reference_invalid",
        ),
        (lambda d: d["accuracy_contracts"][0].update(tolerance="-1"), "negative_error_threshold"),
        (
            lambda d: d["accuracy_evidence"].append(deepcopy(d["accuracy_evidence"][0])),
            "duplicate_accuracy_evidence",
        ),
        (
            lambda d: d["accuracy_evidence"][0].update(contract_id="absent"),
            "accuracy_contract_reference_invalid",
        ),
    ],
)
def test_accuracy_reference_integrity(mutation, code):
    document = accuracy_request()
    assert parse_comparison_request(document, SchemaRegistry())[0]
    mutation(document)
    assert code in {
        item.diagnostic_code for item in parse_comparison_request(document, SchemaRegistry())[1]
    }


@pytest.mark.parametrize(
    "extra",
    [
        {"code": "not-a-rule"},
        {"path": "../escape"},
        {"reason": " "},
        {"start_line": 9, "end_line": 1},
        {"expires_on": "2026-01-01"},
        {"configuration": "absent"},
    ],
)
def test_suppression_semantic_errors(extra):
    document = request_document()
    document["suppressions"] = [
        {"code": "fma-contraction", "role": "source", "path": "a.c", "reason": "accepted", **extra}
    ]
    assert "invalid_comparison_suppression" in {
        item.diagnostic_code for item in parse_comparison_request(document, SchemaRegistry())[1]
    }


def test_duplicate_suppression_and_optional_endpoint_payload():
    document = request_document()
    policy = {"code": "fma-contraction", "role": "source", "path": "a.c", "reason": "accepted"}
    document["suppressions"] = [policy, {**policy, "reason": "duplicate scope"}]
    assert parse_comparison_request(document, SchemaRegistry())[0] is None
    document.pop("suppressions")
    config = document["endpoints"]["source"]["configurations"][0]
    config["build_context"] = {"context_id": "context"}
    config["bitcode_artifact_set"] = {
        "artifact_root": "/artifacts",
        "manifest": "manifest.json",
        "manifest_sha256": "a" * 64,
    }
    request, errors = parse_comparison_request(document, SchemaRegistry())
    assert request and not errors
    adapted = request.endpoint_request("source", "default")
    assert adapted["build_contexts"]["source"] == config["build_context"]
    assert adapted["bitcode_artifact_set"] == config["bitcode_artifact_set"]
