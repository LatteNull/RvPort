"""双端语料摄取与独立计分的单元测试；不以扫描器输出回填预期。"""

import json
from copy import deepcopy
from pathlib import Path
from types import SimpleNamespace

import pytest
from tests.unit.test_comparison_application import Frontend, dual_request

from floating_point_precision_scanner import comparison_corpus_runner as runner
from floating_point_precision_scanner.application import Scanner
from floating_point_precision_scanner.canonical import semantic_digest
from floating_point_precision_scanner.comparison_protocol import COMPARISON_EXTENSION
from floating_point_precision_scanner.result_v2 import EXTENSION_ANALYSIS

FIXTURES = Path(__file__).parents[1] / "fixtures" / "comparison"


def documents():
    return tuple(
        json.loads((FIXTURES / name).read_text())
        for name in ("static-inputs.json", "static-oracle.json")
    )


def test_all_inputs_have_independently_declared_denominators():
    inputs, oracle = documents()
    recipes = runner.expand_inputs(inputs)
    assert len(recipes) == 135
    assert {item["rule"] for item in recipes} == set(oracle["rules"])
    for family in inputs["families"]:
        group = [item for item in recipes if item["rule"] == family["rule"]]
        assert len(group) == 15 and len({item["source"] for item in group}) >= 6
    inputs["families"].append(deepcopy(inputs["families"][0]))
    with pytest.raises(ValueError, match="duplicate_dual_case_id"):
        runner.expand_inputs(inputs)


def test_materialization_pins_both_real_arguments_and_manifest_roles(tmp_path, monkeypatch):
    clang = tmp_path / "clang"
    clang.write_bytes(b"fixed executable")
    calls = []

    def compile_bc(document, executable, flags):
        calls.append((document, executable, flags))
        document["bitcode_artifact_set"] = {"manifest": "manifest.json"}

    monkeypatch.setattr(runner, "_bitcode", compile_bc)
    recipe = {
        "case_id": "unit",
        "rule": "math-library-variance",
        "source": "double f(double x) {return x;}",
        "standard": "c++20",
        "bitcode": True,
        "libm": {"source": {"accuracy_contract": "ulp<=1"}},
        "flags": {"target": ["-ffast-math"]},
    }
    result = runner.materialize(recipe, tmp_path / "out", clang)
    assert len(calls) == 2
    assert calls[0][0]["source_profile"] != calls[1][0]["source_profile"]
    assert "-ffast-math" in calls[1][2]
    assert result["endpoints"]["source"]["configurations"][0]["build_context"]["libm"]["value"] == {
        "accuracy_contract": "ulp<=1"
    }
    assert (tmp_path / "out/target/main.cpp").read_text() == recipe["source"]
    for scenario in ("missing-target", "missing-source", "unmapped-revision"):
        value = runner.materialize({**recipe, "scenario": scenario}, tmp_path / scenario, clang)
        if scenario.startswith("missing"):
            role = scenario.removeprefix("missing-")
            assert value["endpoints"][role]["availability"] == "missing"
            assert value["configuration_pairs"][0][role] is None
        else:
            assert (
                value["endpoints"]["source"]["source_revision"]
                != value["endpoints"]["target"]["source_revision"]
            )
    monkeypatch.setattr(runner, "parse_comparison_request", lambda *args: (None, []))
    with pytest.raises(ValueError, match="invalid_dual_corpus_request"):
        runner.materialize(recipe, tmp_path / "invalid", clang)


def observed_document(inputs, oracle):
    values = {}
    for recipe in runner.expand_inputs(inputs):
        identity = recipe["case_id"]
        status = (
            "unknown"
            if recipe.get("scenario")
            else "matched"
            if "-positive-" in identity
            else "notMatched"
        )
        values[identity] = {
            "scan": {"status": "partial" if status == "unknown" else "complete"},
            "extensions": {
                EXTENSION_ANALYSIS: {"assessments": [{"status": status}]},
                COMPARISON_EXTENSION: {"coverage": {"pairs": 1}},
            },
        }
    return {"inputs_digest": semantic_digest(inputs), "observations": values}


def test_score_preserves_unknown_false_negative_and_false_positive_denominators():
    inputs, oracle = documents()
    observed = observed_document(inputs, oracle)
    assert runner.evaluate(oracle, inputs, observed)["passed"]
    values = observed["observations"]
    for index in range(6):
        values[f"fma-contraction-positive-{index}"]["extensions"][EXTENSION_ANALYSIS][
            "assessments"
        ][0]["status"] = "unknown"
    negative = values["fma-contraction-negative-0"]
    negative["extensions"][EXTENSION_ANALYSIS]["assessments"][0]["status"] = "matched"
    values["long-double-abi-negative-0"]["extensions"][EXTENSION_ANALYSIS]["assessments"] = []
    report = runner.evaluate(oracle, inputs, observed)
    assert not report["passed"]
    score = report["per_rule"]["fma-contraction"]
    assert score["fn"] == 6 and score["fp"] == 1 and score["tp"] == 0
    assert score["strict_recall"] == 0 and score["supported_recall"] is None
    oracle["gates"] = {"exact": 0, "strict_precision": 0, "strict_recall": 0}
    assert not runner.evaluate(oracle, inputs, observed)["passed"]
    assert report["per_rule"]["long-double-abi"]["not_applicable"] == 1
    for category in ("positive", "negative"):
        values[f"math-library-variance-{category}-0"]["extensions"][EXTENSION_ANALYSIS][
            "assessments"
        ][0]["status"] = "notMatched"
    oracle["positive_indices"] = []
    with pytest.raises(ValueError, match="dual_corpus_identity_mismatch"):
        runner.evaluate(oracle, inputs, observed)


def test_observe_and_entrypoint_separate_scanning_from_oracle(tmp_path, monkeypatch, capsys):
    inputs, oracle = documents()
    result = Scanner(Frontend()).scan(dual_request(tmp_path))
    monkeypatch.setattr(runner, "expand_inputs", lambda document: [{"case_id": "only"}])
    monkeypatch.setattr(runner, "materialize", lambda *args: {})
    monkeypatch.setattr(
        runner, "Scanner", lambda *args, **kwargs: SimpleNamespace(scan=lambda request: result)
    )
    output = tmp_path / "observed.json"
    report = runner.observe(inputs, output, tmp_path / "clang", tmp_path / "worker")
    assert report["observations"]["only"] == result
    assert report["source_digests"] and output.is_file()
    assert (tmp_path / "cases/only.json").is_file()
    result["scan"]["status"] = "invalid-status"
    with pytest.raises(ValueError, match="invalid_dual_result"):
        runner.observe(inputs, output, tmp_path / "clang", tmp_path / "worker")
    monkeypatch.setattr(runner, "observe", lambda *args: report)
    monkeypatch.setattr(
        runner, "evaluate", lambda *args: {"passed": False, "exact": 0, "per_rule": {}}
    )
    for name, value in (("input.json", inputs), ("oracle.json", oracle)):
        (tmp_path / name).write_text(json.dumps(value))
    assert (
        runner.main(
            [
                "--inputs",
                str(tmp_path / "input.json"),
                "--oracle",
                str(tmp_path / "oracle.json"),
                "--output",
                str(tmp_path / "result.json"),
            ]
        )
        == 1
    )
    assert json.loads(capsys.readouterr().out)["passed"] is False
