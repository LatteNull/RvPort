"""双端 20/100/500 计算对的固定资源、缓存和搬迁性能门禁。"""

from __future__ import annotations

import argparse
import json
import shutil
import statistics
from collections.abc import Mapping, Sequence
from pathlib import Path
from tempfile import TemporaryDirectory
from typing import Any

from .application import Scanner
from .benchmark import BENCHMARK_ENVIRONMENT, BENCHMARK_TIERS
from .benchmark_runner import _environment_applicable, _resource_sample
from .budget import BudgetCoordinator
from .canonical import semantic_digest
from .comparison_corpus_runner import materialize
from .comparison_pairing import match_candidates
from .frontend import ClangFrontend
from .output import serialize_json, write_atomic
from .protocol import SchemaRegistry


def workload(root: Path, tier: str, clang: Path) -> dict[str, Any]:
    size = int(BENCHMARK_TIERS[tier]["translation_units"])
    source = (
        "\n".join(
            f"float calculation_{index}(double input) {{ return input; }}" for index in range(size)
        )
        + "\n"
    )
    request = materialize(
        {
            "case_id": f"dual-benchmark-{tier}",
            "source": source,
            "rule": "mixed-precision-conversion",
        },
        root,
        clang,
    )
    request["cache"] = {"mode": "read-write", "root": ".fp-comparison-cache"}
    request["budgets"] = {
        "max_dispatch_paths": 2 * size,
        "max_matching_edges": size,
        "wall_seconds": BENCHMARK_TIERS[tier]["wall_seconds"] * 2,
        "cpu_seconds": BENCHMARK_TIERS[tier]["cpu_seconds"] * 2,
        "max_memory_bytes": 4 * 1024**3,
    }
    return request


def sample(scanner: Scanner, request: Mapping[str, Any]) -> tuple[dict[str, float], str]:
    import time

    before, _ = _resource_sample()
    started = time.perf_counter()
    result = scanner.scan(request)
    wall = time.perf_counter() - started
    after, rss = _resource_sample()
    if result["scan"]["status"] != "complete" or SchemaRegistry().validate("result", result):
        raise ValueError("dual_benchmark_incomplete_scan")
    return {
        "wall_seconds": wall,
        "cpu_seconds": max(0, after - before),
        "rss_bytes": float(rss),
        "result_bytes": float(len(serialize_json(result))),
    }, result["scan"]["semanticDigest"]


def ambiguity_probe(count: int = 500) -> dict[str, Any]:
    # 只对生产匹配器施加高歧义压力；真实编译/扫描耗时由三档 workload 独立测量。
    entity = {
        "symbol": "same",
        "signature": "float (double)",
        "parameters": [{"name": "x", "type": "double"}],
        "source_digest": "a" * 64,
        "location": {"path": "a.c", "line": 1, "column": 1},
    }
    sides = {
        role: [
            {
                "id": f"{role}-{index}",
                "rule": "mixed-precision-conversion",
                "role": role,
                "selection": "selected",
                "entity": entity,
                "locations": [{"path": "a.c", "line": 1, "column": 40}],
            }
            for index in range(count)
        ]
        for role in ("source", "target")
    }
    budget = BudgetCoordinator({"max_matching_edges": count * 2})
    pairs = match_candidates("stress", sides["source"], sides["target"], [], budget)
    edges = budget.snapshot()["logical_used"].get("max_matching_edges", 0)
    return {
        "candidates_per_endpoint": count,
        "assessments": len(pairs),
        "matching_edges": edges,
        "passed": len(pairs) == 2 * count
        and edges == 2 * count
        and all(pair["state"] == "ambiguous" for pair in pairs),
    }


def gates(
    tier: str,
    cold: Sequence[Mapping[str, float]],
    hot: Sequence[Mapping[str, float]],
    digests: Sequence[str],
    baseline: Mapping[str, Any] | None = None,
) -> dict[str, Any]:
    if len(cold) != 3 or len(hot) != 3 or len(digests) != 7:
        raise ValueError("dual_benchmark_requires_three_cold_hot_and_relocation")
    medians = {
        kind: {
            metric: statistics.median(sample[metric] for sample in samples)
            for metric in ("wall_seconds", "cpu_seconds", "rss_bytes", "result_bytes")
        }
        for kind, samples in (("cold", cold), ("hot", hot))
    }
    measured = medians["cold"]
    workload_digest = semantic_digest(
        {
            "generator": "dual-conversion-functions-1.0",
            "pairs": BENCHMARK_TIERS[tier]["translation_units"],
        }
    )
    checks = {
        "wall": measured["wall_seconds"] <= 2 * BENCHMARK_TIERS[tier]["wall_seconds"],
        "cpu": measured["cpu_seconds"] <= 2 * BENCHMARK_TIERS[tier]["cpu_seconds"],
        "rss": measured["rss_bytes"] <= 4 * 1024**3,
        "hot_ratio": measured["wall_seconds"] > 0
        and medians["hot"]["wall_seconds"] / measured["wall_seconds"] <= 0.6,
        "identity": len(set(digests)) == 1,
        "regression": baseline is None
        or (
            baseline.get("workload_digest") == workload_digest
            and all(
                baseline[metric] > 0 and measured[metric] / baseline[metric] <= 1.2
                for metric in ("wall_seconds", "cpu_seconds", "rss_bytes")
            )
        ),
    }
    return {
        "tier": tier,
        "workload_digest": workload_digest,
        "medians": medians,
        "cold": list(cold),
        "hot": list(hot),
        "semantic_digests": list(digests),
        "gates": checks,
        "passed": all(checks.values()),
    }


def run(
    clang: Path,
    *,
    tiers: Sequence[str] = ("S", "M", "L"),
    baseline: Mapping[str, Any] | None = None,
) -> dict[str, Any]:
    reports = []
    with TemporaryDirectory(prefix="fp-dual-benchmark-") as directory:
        root = Path(directory)
        for tier in tiers:
            request = workload(root / tier, tier, clang)
            scanner = Scanner(ClangFrontend(clang))
            cold, hot, digests = [], [], []
            for _ in range(3):
                for endpoint in request["endpoints"].values():
                    cache = Path(endpoint["project_root"]) / request["cache"]["root"]
                    if cache.exists():
                        shutil.rmtree(cache)
                value, digest = sample(scanner, request)
                cold.append(value)
                digests.append(digest)
            for _ in range(3):
                value, digest = sample(scanner, request)
                hot.append(value)
                digests.append(digest)
            moved = workload(root / f"{tier}-relocated", tier, clang)
            _, digest = sample(Scanner(ClangFrontend(clang)), moved)
            digests.append(digest)
            reports.append(
                gates(tier, cold, hot, digests, baseline.get(tier) if baseline else None)
            )
    ambiguity = ambiguity_probe()
    applicable = _environment_applicable()
    return {
        "kind": "FloatingPointDualBenchmark",
        "environment": BENCHMARK_ENVIRONMENT,
        "environment_applicable": applicable,
        "tiers": reports,
        "ambiguity": ambiguity,
        "passed": applicable and ambiguity["passed"] and all(item["passed"] for item in reports),
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--clang", type=Path, default=Path("/usr/lib/llvm-21/bin/clang-21"))
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--baseline", type=Path)
    parser.add_argument(
        "--tiers", nargs="+", choices=tuple(BENCHMARK_TIERS), default=["S", "M", "L"]
    )
    args = parser.parse_args(argv)
    baseline = json.loads(args.baseline.read_text()) if args.baseline else None
    report = run(args.clang, tiers=args.tiers, baseline=baseline)
    write_atomic(report, args.output)
    print(json.dumps(report))
    return 0 if report["passed"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
