"""性能门禁不能由冷暖差异、搬迁身份变化或新基线自动放宽。"""

import json
from pathlib import Path
from types import SimpleNamespace

import pytest
from tests.unit.test_comparison_application import Frontend, dual_request

from floating_point_precision_scanner import comparison_benchmark as benchmark
from floating_point_precision_scanner.application import Scanner


def samples(wall=1.0, cpu=1.0, rss=100000.0):
    return [{"wall_seconds": wall, "cpu_seconds": cpu, "rss_bytes": rss, "result_bytes": 100.0}] * 3


def test_fixed_absolute_hot_identity_and_regression_gates():
    cold, hot, digests = samples(), samples(0.5), ["same"] * 7
    report = benchmark.gates("S", cold, hot, digests)
    assert report["passed"]
    baseline = {**cold[0], "workload_digest": report["workload_digest"]}
    assert benchmark.gates("S", cold, hot, digests, baseline)["passed"]
    assert not benchmark.gates("S", cold, hot, digests, {**baseline, "wall_seconds": 0.5})["gates"][
        "regression"
    ]
    assert not benchmark.gates(
        "S", cold, hot, digests, {**baseline, "workload_digest": "different"}
    )["gates"]["regression"]
    assert not benchmark.gates("S", cold, hot, ["other", *digests[1:]])["gates"]["identity"]
    assert not benchmark.gates("S", cold, samples(0.61), digests)["gates"]["hot_ratio"]
    report = benchmark.gates("S", samples(121, 361, 4 * 1024**3 + 1), hot, digests)
    assert not report["passed"] and not any(report["gates"][key] for key in ("wall", "cpu", "rss"))
    with pytest.raises(ValueError, match="requires_three"):
        benchmark.gates("S", cold[:1], hot, digests)
    assert not benchmark.gates("S", samples(0), samples(0), digests)["passed"]


def test_workload_uses_explicit_dual_pairs_and_namespaced_cache(tmp_path):
    clang = tmp_path / "clang"
    clang.write_bytes(b"fixed")
    document = benchmark.workload(tmp_path / "S", "S", clang)
    assert document["budgets"]["max_matching_edges"] == 20
    assert document["cache"]["root"] == ".fp-comparison-cache"
    assert (
        document["endpoints"]["source"]["project_root"]
        != document["endpoints"]["target"]["project_root"]
    )
    assert (tmp_path / "S/source/main.c").read_text().count("float calculation_") == 20
    probe = benchmark.ambiguity_probe(50)
    assert probe["passed"] and probe["matching_edges"] == probe["assessments"] == 100


def test_real_measurement_wrapper_rejects_incomplete_or_invalid_results(tmp_path):
    document = dual_request(tmp_path)
    measured, identity = benchmark.sample(Scanner(Frontend()), document)
    assert len(identity) == 64 and measured["wall_seconds"] > 0 and measured["result_bytes"] > 0
    for result in ({"scan": {"status": "partial"}}, {"scan": {"status": "complete"}}):
        with pytest.raises(ValueError, match="incomplete_scan"):
            benchmark.sample(SimpleNamespace(scan=lambda request, value=result: value), document)


def test_repeat_counts_relocation_and_entrypoint(tmp_path, monkeypatch, capsys):
    clang = tmp_path / "clang"
    clang.write_bytes(b"fixed")
    requests = []

    def execute(scanner, request):
        requests.append(request)
        root = Path(request["endpoints"]["source"]["project_root"])
        cache = root / request["cache"]["root"]
        warm = cache.exists()
        cache.mkdir(exist_ok=True)
        return samples(0.5 if warm else 1)[0], "fixed-result"

    monkeypatch.setattr(benchmark, "sample", execute)
    monkeypatch.setattr(benchmark, "_environment_applicable", lambda: True)
    report = benchmark.run(clang, tiers=["S"])
    assert report["passed"] and len(requests) == 7
    assert (
        requests[0]["endpoints"]["source"]["project_root"]
        != requests[-1]["endpoints"]["source"]["project_root"]
    )
    baseline = {"S": {**samples()[0], "workload_digest": report["tiers"][0]["workload_digest"]}}
    assert benchmark.run(clang, tiers=["S"], baseline=baseline)["passed"]
    path = tmp_path / "baseline.json"
    path.write_text(json.dumps(baseline))
    monkeypatch.setattr(benchmark, "run", lambda *args, **kwargs: report)
    assert (
        benchmark.main(
            [
                "--clang",
                str(clang),
                "--baseline",
                str(path),
                "--tiers",
                "S",
                "--output",
                str(tmp_path / "result.json"),
            ]
        )
        == 0
    )
    assert json.loads(capsys.readouterr().out)["passed"]
