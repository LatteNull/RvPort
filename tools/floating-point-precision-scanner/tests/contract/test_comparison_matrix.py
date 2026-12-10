"""机器校验规则去向、独立质量分母与生命周期验收入口未遗漏。"""

import ast
import json
from pathlib import Path

from floating_point_precision_scanner.comparison_registry import COMPARISON_RULES, DEPENDENCIES
from floating_point_precision_scanner.rules import DEFAULT_RULES


def test_rule_and_lifecycle_matrix_resolves_all_acceptance_tests():
    root = Path(__file__).parents[2]
    matrix = json.loads((root / "tests/fixtures/comparison/lifecycle-matrix.json").read_text())
    assert set(matrix["legacy_disposition"]) == set(DEFAULT_RULES)
    assert set(COMPARISON_RULES) == (
        set(DEFAULT_RULES) - {"architecture-specific-fp-api"} | {matrix["new_rule"]}
    )
    assert set(DEPENDENCIES) == set(COMPARISON_RULES)
    assert all(DEPENDENCIES.values())
    assert (root / matrix["legacy_corpus"]).is_file()
    assert len(matrix["lifecycle"]) >= 20
    for reference in matrix["lifecycle"].values():
        path, function = reference.split("::")
        source = ast.parse((root / path).read_text())
        assert any(
            isinstance(node, ast.FunctionDef) and node.name == function for node in source.body
        )
