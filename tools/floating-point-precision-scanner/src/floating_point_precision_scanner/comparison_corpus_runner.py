"""固定双端语料的真实编译、观测与独立 oracle 验收入口。"""

from __future__ import annotations

import argparse
import copy
import hashlib
import json
import os
import tempfile
from collections.abc import Mapping
from pathlib import Path
from typing import Any

from .application import Scanner
from .canonical import semantic_digest
from .comparison_protocol import COMPARISON_EXTENSION, parse_comparison_request
from .corpus_runner import RISCV, X86, _bitcode, _context, source_digests
from .frontend import ClangFrontend
from .ir_worker import IrWorker
from .output import write_atomic
from .profiles import ProfileRegistry
from .protocol import SchemaRegistry
from .result_v2 import EXTENSION_ANALYSIS


def expand_inputs(document: Mapping[str, Any]) -> list[dict[str, Any]]:
    """只展开输入，不读取 oracle 或扫描结果。"""
    result = []
    for family in document["families"]:
        for category in ("positive", "negative"):
            sources = family.get(category)
            if sources is None:
                sources = [
                    family["template"].replace("EXPRESSION", expression)
                    for expression in family["expressions"]
                ]
                for old, new in family.get(f"{category}_replace", {}).items():
                    sources = [source.replace(old, new) for source in sources]
            for index, source in enumerate(sources):
                result.append(
                    {
                        "case_id": f"{family['rule']}-{category}-{index}",
                        "rule": family["rule"],
                        "source": source + "\n",
                        "bitcode": family.get("bitcode", False),
                        "flags": family.get(f"{category}_flags", {}),
                        "libm": family.get(f"{category}_libm", {}),
                    }
                )
        base = copy.deepcopy(result[-len(sources) * 2])
        for scenario in document["unknown_scenarios"]:
            result.append({**base, "case_id": f"{family['rule']}-{scenario}", "scenario": scenario})
    if len({item["case_id"] for item in result}) != len(result):
        raise ValueError("duplicate_dual_case_id")
    return result


def materialize(recipe: Mapping[str, Any], root: Path, clang: Path) -> dict[str, Any]:
    document: dict[str, Any] = {
        "kind": "FloatingPointPrecisionScanRequest",
        "schema_version": "2.0",
        "analysis_mode": "cross_architecture",
        "request_id": recipe["case_id"],
        "endpoints": {},
        "configuration_pairs": [{"id": "pair", "source": "default", "target": "default"}],
        "rules": {"enabled": [recipe["rule"]]},
    }
    compiler_digest = hashlib.sha256(clang.resolve().read_bytes()).hexdigest()
    for role, profile, triple in (
        ("source", X86, "x86_64-unknown-linux-gnu"),
        ("target", RISCV, "riscv64-unknown-linux-gnu"),
    ):
        if recipe.get("scenario") == f"missing-{role}":
            document["endpoints"][role] = {
                "role": role,
                "availability": "missing",
                "reason": "固定缺失端反例",
            }
            document["configuration_pairs"][0][role] = None
            continue
        directory = root / role
        directory.mkdir(parents=True, exist_ok=True)
        standard = recipe.get("standard", "c17")
        filename = "main.cpp" if standard.startswith("c++") else "main.c"
        source = recipe.get(f"{role}_source", recipe["source"])
        if role == "target" and recipe.get("scenario") == "unmapped-revision":
            source = "/* 未提供跨修订对应关系 */\n" + source
        (directory / filename).write_text(source, encoding="utf-8")
        flags = [
            f"--target={triple}",
            f"-std={standard}",
            "-g",
            "-O0",
            "-ffp-contract=off",
            *recipe.get("flags", {}).get(role, []),
        ]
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
                        "file": filename,
                        "directory": str(directory),
                        "arguments": ["clang", *flags, filename],
                    }
                ]
            },
        }
        if role in recipe.get("libm", {}):
            configuration["build_context"] = _context(
                ProfileRegistry().get(profile), recipe["libm"][role]
            )
        document["endpoints"][role] = {
            "role": role,
            "availability": "available",
            "project_root": str(directory),
            "source_revision": semantic_digest(source),
            "configurations": [configuration],
        }
    parsed, errors = parse_comparison_request(document, SchemaRegistry())
    if errors or parsed is None:
        raise ValueError("invalid_dual_corpus_request")
    if recipe.get("bitcode"):
        for role in ("source", "target"):
            for configuration_id in parsed.configurations(role):
                adapted = parsed.endpoint_request(role, configuration_id)
                flags = adapted["input"]["translation_units"][0]["arguments"][1:-1]
                _bitcode(adapted, clang, flags)
                document["endpoints"][role]["configurations"][0]["bitcode_artifact_set"] = adapted[
                    "bitcode_artifact_set"
                ]
    return document


def observe(inputs: Mapping[str, Any], output: Path, clang: Path, worker: Path) -> dict[str, Any]:
    observations = {}
    for recipe in expand_inputs(inputs):
        with tempfile.TemporaryDirectory(prefix="fp-dual-corpus-") as directory:
            request = materialize(recipe, Path(directory), clang)
            result = Scanner(ClangFrontend(clang), ir_worker=IrWorker(worker)).scan(request)
        errors = SchemaRegistry().validate("result", result)
        if errors:
            raise ValueError(
                f"invalid_dual_result:{recipe['case_id']}:"
                f"{[item.diagnostic_code for item in errors]}"
            )
        observations[recipe["case_id"]] = result
        write_atomic(result, output.parent / "cases" / f"{recipe['case_id']}.json")
    report = {
        "kind": "FloatingPointDualObservations",
        "schema_version": "1.0",
        "inputs_digest": semantic_digest(inputs),
        "source_digests": source_digests(),
        "observations": observations,
    }
    write_atomic(report, output)
    return report


def classify(result: Mapping[str, Any]) -> str:
    assessments = result["extensions"][EXTENSION_ANALYSIS]["assessments"]
    statuses = {item["status"] for item in assessments}
    if "matched" in statuses:
        return "matched"
    if statuses - {"notMatched"} or result["scan"]["status"] != "complete":
        return "unknown"
    return "not_matched"


def evaluate(
    oracle: Mapping[str, Any], inputs: Mapping[str, Any], observed: Mapping[str, Any]
) -> dict[str, Any]:
    from .comparison_registry import COMPARISON_RULES

    if (
        set(oracle["rules"]) != set(COMPARISON_RULES) - {"numerical-accuracy-regression"}
        or len(oracle["rules"]) != 9
        or len(set(oracle["positive_indices"])) < 6
        or len(set(oracle["negative_indices"])) < 6
        or len(set(oracle["unknown_scenarios"])) < 3
        or oracle["expected"]
        != {"positive": "matched", "negative": "not_matched", "unknown": "unknown"}
    ):
        raise ValueError("dual_corpus_identity_mismatch:required_denominators")
    expected = {}
    for rule in oracle["rules"]:
        for category in ("positive", "negative"):
            for index in oracle[f"{category}_indices"]:
                expected[f"{rule}-{category}-{index}"] = (rule, oracle["expected"][category])
        for scenario in oracle["unknown_scenarios"]:
            expected[f"{rule}-{scenario}"] = (rule, "unknown")
    actual = observed["observations"]
    input_ids = {item["case_id"] for item in expand_inputs(inputs)}
    if (
        set(actual) != set(expected)
        or input_ids != set(expected)
        or observed["inputs_digest"] != semantic_digest(inputs)
    ):
        raise ValueError("dual_corpus_identity_mismatch")
    results, per_rule = [], {}
    for identity, (rule, status) in sorted(expected.items()):
        result = actual[identity]
        classification = classify(result)
        assessments = result["extensions"][EXTENSION_ANALYSIS]["assessments"]
        results.append(
            {
                "case_id": identity,
                "rule": rule,
                "expected": status,
                "observed": classification,
                "exact": status == classification,
                "assessments": len(assessments),
                "pairs": result["extensions"][COMPARISON_EXTENSION]["coverage"],
            }
        )
    for rule in oracle["rules"]:
        rows = [item for item in results if item["rule"] == rule]
        tp = sum(item["expected"] == item["observed"] == "matched" for item in rows)
        fp = sum(item["expected"] != "matched" and item["observed"] == "matched" for item in rows)
        fn = sum(item["expected"] == "matched" and item["observed"] != "matched" for item in rows)
        unsupported = sum(
            item["expected"] == "matched" and item["observed"] == "unknown" for item in rows
        )
        precision = tp / (tp + fp) if tp + fp else 1.0
        recall = tp / (tp + fn) if tp + fn else 1.0
        per_rule[rule] = {
            "tp": tp,
            "fp": fp,
            "fn": fn,
            "strict_precision": precision,
            "strict_recall": recall,
            "supported_precision": precision,
            "supported_recall": tp / (tp + fn - unsupported) if tp + fn > unsupported else None,
            "abstention": sum(item["observed"] == "unknown" for item in rows) / len(rows),
            "not_applicable": sum(item["assessments"] == 0 for item in rows),
            "exact": sum(item["exact"] for item in rows) / len(rows),
        }
    exact = sum(item["exact"] for item in results) / len(results)
    gates = oracle["gates"]
    passed = exact >= max(0.95, gates["exact"]) and all(
        item["strict_precision"] >= max(0.90, gates["strict_precision"])
        and item["strict_recall"] >= max(0.90, gates["strict_recall"])
        for item in per_rule.values()
    )
    return {
        "kind": "FloatingPointDualValidation",
        "oracle_digest": semantic_digest(oracle),
        "inputs_digest": semantic_digest(inputs),
        "observed_digest": semantic_digest(observed),
        "passed": passed,
        "exact": exact,
        "per_rule": per_rule,
        "cases": results,
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--inputs", required=True, type=Path)
    parser.add_argument("--oracle", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args(argv)
    inputs = json.loads(args.inputs.read_text(encoding="utf-8"))
    oracle = json.loads(args.oracle.read_text(encoding="utf-8"))
    observed = observe(
        inputs,
        args.output.with_name("current-observed.json"),
        Path(os.environ.get("FP_SCANNER_CLANG", "/usr/lib/llvm-21/bin/clang-21")),
        Path(os.environ.get("FP_SCANNER_IR_WORKER", "/workspace/build/fp-ir-worker")),
    )
    report = evaluate(oracle, inputs, observed)
    write_atomic(report, args.output)
    print(
        json.dumps(
            {"passed": report["passed"], "exact": report["exact"], "per_rule": report["per_rule"]}
        )
    )
    return 0 if report["passed"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
