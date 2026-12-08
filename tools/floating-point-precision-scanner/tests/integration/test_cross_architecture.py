"""真实 Clang 双端 AST/BC；不注入 facts。"""

import hashlib
import json
from pathlib import Path

import pytest
from tests.helpers import RISCV, X86

from floating_point_precision_scanner.application import Scanner
from floating_point_precision_scanner.comparison_protocol import (
    COMPARISON_EXTENSION,
    parse_comparison_request,
)
from floating_point_precision_scanner.corpus_runner import _bitcode
from floating_point_precision_scanner.frontend import ClangFrontend
from floating_point_precision_scanner.ir_worker import IrWorker
from floating_point_precision_scanner.protocol import SchemaRegistry

CLANG = Path("/usr/lib/llvm-21/bin/clang-21")


def materialize(root, source, rule, *, bitcode=False):
    document = {
        "kind": "FloatingPointPrecisionScanRequest",
        "schema_version": "2.0",
        "analysis_mode": "cross_architecture",
        "request_id": "dual-integration",
        "endpoints": {},
        "configuration_pairs": [{"id": "pair", "source": "default", "target": "default"}],
        "rules": {"enabled": [rule]},
    }
    compiler_digest = hashlib.sha256(CLANG.resolve().read_bytes()).hexdigest()
    for role, profile, triple in (
        ("source", X86, "x86_64-unknown-linux-gnu"),
        ("target", RISCV, "riscv64-unknown-linux-gnu"),
    ):
        directory = root / role
        directory.mkdir(parents=True)
        (directory / "a.c").write_text(source)
        flags = [f"--target={triple}", "-std=c17", "-g", "-O0", "-ffp-contract=off"]
        configuration = {
            "id": "default",
            "profile": profile,
            "compiler": {
                "family": "clang",
                "version": "21.1.8",
                "target": triple,
                "toolchain_digest": compiler_digest,
            },
            "input": {
                "translation_units": [
                    {
                        "file": "a.c",
                        "directory": str(directory),
                        "arguments": ["clang", *flags, "a.c"],
                    }
                ]
            },
        }
        document["endpoints"][role] = {
            "role": role,
            "availability": "available",
            "project_root": str(directory),
            "source_revision": "fixed-source",
            "configurations": [configuration],
        }
    if bitcode:
        parsed, errors = parse_comparison_request(document, SchemaRegistry())
        assert parsed and not errors
        for role in ("source", "target"):
            adapted = parsed.endpoint_request(role, "default")
            flags = adapted["input"]["translation_units"][0]["arguments"][1:-1]
            _bitcode(adapted, CLANG, flags)
            document["endpoints"][role]["configurations"][0]["bitcode_artifact_set"] = adapted[
                "bitcode_artifact_set"
            ]
    return document


@pytest.mark.integration
def test_actual_dual_type_profiles(tmp_path):
    document = materialize(
        tmp_path, "long double f(long double x) { return x; }\n", "long-double-abi"
    )
    result = Scanner(ClangFrontend(CLANG)).scan(document)
    assert not SchemaRegistry().validate("result", result)
    assert result["scan"]["status"] == "complete", result["diagnostics"]
    assert len(result["findings"]) == 2
    assert result["extensions"][COMPARISON_EXTENSION]["coverage"]["verified"] == 2


@pytest.mark.integration
def test_actual_dual_bitcode_equal_fma_rounding_points(tmp_path):
    document = materialize(
        tmp_path,
        "double f(double a, double b, double c) { return a*b+c; }\n",
        "fma-contraction",
        bitcode=True,
    )
    result = Scanner(
        ClangFrontend(CLANG), ir_worker=IrWorker(Path("/workspace/build/fp-ir-worker"))
    ).scan(document)
    assert not SchemaRegistry().validate("result", result)
    assert result["scan"]["status"] == "complete", result["diagnostics"]
    assert not result["findings"]
    pairs = result["extensions"][COMPARISON_EXTENSION]["pairs"]
    assert len(pairs) == 1 and pairs[0]["conclusion"] == "no_difference_in_analyzed_scope"


@pytest.mark.integration
def test_profile_rejects_macro_overridden_numeric_type(tmp_path):
    document = materialize(
        tmp_path, "long double f(long double x) { return x; }\n", "long-double-abi"
    )
    document["endpoints"]["source"]["configurations"][0]["input"]["translation_units"][0][
        "arguments"
    ].insert(1, "-mlong-double-64")
    result = Scanner(ClangFrontend(CLANG)).scan(document)
    assert result["scan"]["status"] == "partial"
    assert "active_type_profile_mismatch" in {item["code"] for item in result["diagnostics"]}


@pytest.mark.integration
def test_handoff_complete_missing_partial_legacy_and_retry(tmp_path):
    fixtures = Path(__file__).parents[1] / "fixtures" / "comparison" / "handoff"
    results = {}
    for name in ("complete", "missing-target", "partial-target", "legacy", "retry"):
        document = json.loads((fixtures / f"{name}.json").read_text())
        endpoints = document.get(
            "endpoints",
            {
                "source": {
                    "availability": "available",
                    "project_root": document.get("project_root"),
                    "configurations": [{"input": document.get("input")}],
                }
            },
        )
        for role, endpoint in endpoints.items():
            if endpoint["availability"] == "missing":
                continue
            root = tmp_path / name / role
            root.mkdir(parents=True)
            (root / "a.c").write_bytes((fixtures / role / "a.c").read_bytes())
            endpoint["project_root"] = str(root)
            for config in endpoint["configurations"]:
                for unit in config["input"]["translation_units"]:
                    unit["directory"] = str(root)
            if name == "legacy":
                document["project_root"] = str(root)
        result = Scanner(ClangFrontend(CLANG)).scan(document)
        assert not SchemaRegistry().validate("result", result)
        assert result["scan"]["status"] == (
            "partial" if name in {"missing-target", "partial-target"} else "complete"
        ), result["diagnostics"]
        results[name] = result
    assert [item["id"] for item in results["complete"]["findings"]] == [
        item["id"] for item in results["retry"]["findings"]
    ]
    assert (
        results["legacy"]["extensions"]["org.rvport.floating-point-scanner.analysis"][
            "analysisMode"
        ]
        == "legacy_migration"
    )
