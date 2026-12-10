"""原生 x86、QEMU RISC-V 与 MPFR 独立参考的固定程序验收。"""

import hashlib
import json
import subprocess
from copy import deepcopy
from fractions import Fraction
from pathlib import Path

import pytest

from floating_point_precision_scanner.application import Scanner
from floating_point_precision_scanner.canonical import semantic_digest
from floating_point_precision_scanner.comparison_corpus_runner import materialize
from floating_point_precision_scanner.comparison_protocol import COMPARISON_EXTENSION
from floating_point_precision_scanner.frontend import ClangFrontend
from floating_point_precision_scanner.numerical_accuracy import evaluate_accuracy
from floating_point_precision_scanner.protocol import SchemaRegistry
from floating_point_precision_scanner.result_v2 import EXTENSION_ANALYSIS


@pytest.mark.integration
def test_actual_dual_samples_against_mpfr_and_exact_rationals(tmp_path):
    fixtures = Path(__file__).parents[1] / "fixtures" / "comparison"
    source = fixtures / "numerical_samples.c"
    reference = fixtures / "reference_probe.c"
    oracle = json.loads((fixtures / "numerical-oracle.json").read_text())
    clang = Path("/usr/lib/llvm-21/bin/clang-21")
    request = materialize(
        {
            "case_id": "executed-accuracy",
            "rule": "numerical-accuracy-regression",
            "source": (fixtures / "numeric_calculation.c").read_text(),
            "flags": {"target": ["--gcc-toolchain=/usr", "-march=rv64gc", "-mabi=lp64d"]},
        },
        tmp_path / "scanned",
        clang,
    )
    selector = {
        "path": "main.c",
        "symbol": "calculate",
        "signature": "double (double, double, int)",
    }
    request["pairing_hints"] = [
        {
            "id": "calculate",
            "configuration_pair": "pair",
            "source": selector,
            "target": dict(selector),
            "basis": "explicit_mapping",
            "description": "固定双端计算边界",
            "description_en": "Fixed dual calculation boundary",
        }
    ]
    executables = {}
    outputs = {}
    commands = {"reference": ["clang-21", str(reference), "-lmpfr", "-lgmp"]}
    for role in ("source", "target"):
        endpoint = request["endpoints"][role]
        driver = Path(endpoint["project_root"]) / "driver.c"
        driver.write_text(source.read_text().replace('"numeric_calculation.c"', '"main.c"'))
        flags = endpoint["configurations"][0]["input"]["translation_units"][0]["arguments"][1:-1]
        commands[role] = [
            str(clang),
            *flags,
            *(["-static"] if role == "target" else []),
            str(driver),
        ]
    for role, command in commands.items():
        executable = tmp_path / role
        subprocess.run(
            [*command, "-o", str(executable)], check=True, capture_output=True, timeout=60
        )
        executables[role] = hashlib.sha256(executable.read_bytes()).hexdigest()
        prefix = ["qemu-riscv64"] if role == "target" else []
        outputs[role] = subprocess.run(
            [*prefix, str(executable)], check=True, capture_output=True, text=True, timeout=30
        ).stdout
    for role in ("source", "target"):
        request["endpoints"][role]["configurations"][0]["binary_digest"] = executables[role]
    scanner = Scanner(ClangFrontend(clang))
    initial = scanner.scan(request)
    assert not SchemaRegistry().validate("result", initial)
    assert initial["scan"]["status"] == "partial"
    identities = {
        item["role"]: item["identity"]
        for item in initial["extensions"][COMPARISON_EXTENSION]["configurations"]
    }
    values = {
        role: {
            (int(mode), int(index)): bits
            for mode, index, bits in (line.split() for line in outputs[role].splitlines())
        }
        for role in ("source", "target")
    }
    mpfr = {}
    for line in outputs["reference"].splitlines():
        index, digits, exponent = line.split()
        sign = -1 if digits.startswith("-") else 1
        magnitude = digits.lstrip("-")
        mpfr[int(index)] = (
            sign * Fraction(int(magnitude, 2)) * Fraction(2) ** (int(exponent) - len(magnitude))
        )
    expected_inputs = [
        (Fraction(sign * 2**power), Fraction(sign * 2**power, 2**24))
        for sign in (1, -1)
        for power in range(3)
    ]
    assert len(mpfr) == 6 and all(
        mpfr[index] == a + b for index, (a, b) in enumerate(expected_inputs)
    )
    reports = []
    pipeline_reports = []
    for case in oracle["cases"]:
        contract = {
            "id": f"mode-{case['mode']}",
            "domain": "六个固定输入",
            "metric": oracle["metric"],
            "tolerance": oracle["tolerance"],
            "allowed_regression": oracle["allowed_regression"],
            "nan_policy": "equal",
            "signed_zero": "distinct",
            "reference_method": oracle["reference"],
            "reference_precision": 256,
            "preconditions": ["finite-inputs"],
            "pairing_hint": "calculate",
            "input_domain": {
                "base": {"minimum": "-4", "maximum": "4"},
                "increment": {"minimum": "-1", "maximum": "1"},
                "mode": {"minimum": str(case["mode"]), "maximum": str(case["mode"])},
            },
        }
        identity = {
            "source": executables["source"],
            "target": executables["target"],
            "reference": executables["reference"],
        }
        samples = []
        for index, (a, b) in enumerate(expected_inputs):
            inputs = {"base": str(a), "increment": str(b), "mode": str(case["mode"])}
            samples.append(
                {
                    "inputs": inputs,
                    "input_digest": semantic_digest(inputs),
                    "source": {"format": "binary64", "bits": values["source"][case["mode"], index]},
                    "target": {"format": "binary64", "bits": values["target"][case["mode"], index]},
                    "reference": {
                        "kind": "finite",
                        "value": str(mpfr[index]),
                        "negative_zero": False,
                    },
                }
            )
        evidence = {
            "identity": identity,
            "contract_digest": semantic_digest(contract),
            "samples": samples,
        }
        result = evaluate_accuracy(
            contract,
            evidence,
            expected_identity=identity,
            trusted_digests=[semantic_digest(evidence)],
        )
        assert result.reason == case["expected"]
        if case["mode"] == 2:
            assert all(
                sample["sourceOutsideTolerance"]
                and sample["targetOutsideTolerance"]
                and not sample["regression"]
                for sample in result.samples
            )
        reports.append(
            {
                "mode": case["mode"],
                "contract": contract,
                "evidence": evidence,
                "reason": result.reason,
                "samples": result.samples,
            }
        )
        for sample in samples:
            current = deepcopy(request)
            current["accuracy_contracts"] = [contract]
            binding = {
                **identities,
                "source_binary": executables["source"],
                "target_binary": executables["target"],
                "pairing_hint": semantic_digest(current["pairing_hints"][0]),
                "reference": semantic_digest(
                    {key: contract[key] for key in ("reference_method", "reference_precision")}
                ),
            }
            attachment = {
                "contract_id": contract["id"],
                "contract_digest": semantic_digest(contract),
                "identity": binding,
                "producer": "fixed-dual-corpus@1.0",
                "environment": "Clang21.1.8/QEMU8.2.2/MPFR4.2.1-256bit",
                "samples": [sample],
            }
            current["accuracy_evidence"] = [attachment]
            current["trusted_evidence_digests"] = [semantic_digest(attachment)]
            scanned = scanner.scan(current)
            assert not SchemaRegistry().validate("result", scanned)
            assert scanned["scan"]["status"] == "complete", scanned["diagnostics"]
            pairs = scanned["extensions"][COMPARISON_EXTENSION]["pairs"]
            assert len(pairs) == 1 and pairs[0]["conclusion"] == case["expected"]
            assert len(scanned["findings"]) == (1 if case["mode"] == 0 else 0)
            pipeline_reports.append(
                {"mode": case["mode"], "inputDigest": sample["input_digest"], "pipeline": scanned}
            )
    unknown_cases = []
    for missing in ("trusted_evidence_digests", "accuracy_evidence", "accuracy_contracts"):
        invalid = deepcopy(current)
        invalid.pop(missing)
        if missing == "accuracy_contracts":
            invalid.pop("accuracy_evidence")
        scanned = scanner.scan(invalid)
        assert scanned["scan"]["status"] == "partial" and not scanned["findings"]
        assert {
            item["status"] for item in scanned["extensions"][EXTENSION_ANALYSIS]["assessments"]
        } == {"unknown"}
        unknown_cases.append({"missing": missing, "pipeline": scanned})
    tp = sum(item["mode"] == 0 and bool(item["pipeline"]["findings"]) for item in pipeline_reports)
    fp = sum(item["mode"] != 0 and bool(item["pipeline"]["findings"]) for item in pipeline_reports)
    fn = sum(item["mode"] == 0 and not item["pipeline"]["findings"] for item in pipeline_reports)
    negatives = sum(item["mode"] != 0 for item in pipeline_reports)
    assert tp >= 6 and negatives >= 6 and len(unknown_cases) >= 3
    assert fp == fn == 0
    (tmp_path / "numerical-report.json").write_text(
        json.dumps(
            {
                "oracleDigest": semantic_digest(oracle),
                "executables": executables,
                "cases": reports,
                "pipelineCases": pipeline_reports,
                "unknownCases": unknown_cases,
                "per_rule": {
                    "numerical-accuracy-regression": {
                        "tp": tp,
                        "fp": fp,
                        "fn": fn,
                        "negative": negatives,
                        "unknown": len(unknown_cases),
                        "strict_precision": tp / (tp + fp),
                        "strict_recall": tp / (tp + fn),
                        "supported_precision": tp / (tp + fp),
                        "supported_recall": tp / (tp + fn),
                        "abstention": len(unknown_cases)
                        / (len(pipeline_reports) + len(unknown_cases)),
                        "exact": 1 - (fp + fn) / (len(pipeline_reports) + len(unknown_cases)),
                    }
                },
            },
            ensure_ascii=False,
            indent=2,
        )
    )
