"""抑制只改变可见问题，端点、配置与非主位置都参与匹配。"""

from copy import deepcopy

from tests.unit.test_comparison_application import Frontend, dual_request

from floating_point_precision_scanner.application import Scanner
from floating_point_precision_scanner.budget import BudgetCoordinator
from floating_point_precision_scanner.comparison_protocol import COMPARISON_EXTENSION
from floating_point_precision_scanner.comparison_suppression import (
    apply_comparison_suppressions,
    matches,
)
from floating_point_precision_scanner.protocol import SchemaRegistry


def finding():
    return {
        "finding_id": "finding",
        "finding_code": "fma-contraction",
        "semantic": {"pair": "p"},
        "comparison_occurrences": [
            {"role": "target", "configuration": "r", "location": {"path": "rv.c", "line": 5}},
            {"role": "source", "configuration": "x", "location": {"path": "x.c", "line": 8}},
        ],
    }


def policy(**changes):
    value = {"code": "fma-contraction", "role": "source", "path": "x.c", "reason": "已审查"}
    value.update(changes)
    return value


def test_scope_and_source_reference_location():
    item = finding()
    assert matches(policy(configuration="x", pair="p", start_line=8, end_line=8), item)
    for bad in (
        policy(code="reduction-reassociation"),
        policy(role="target"),
        policy(pair="other"),
        policy(configuration="wrong"),
        policy(path="other.c"),
        policy(start_line=1, end_line=7),
    ):
        assert not matches(bad, item)


def test_expiry_budget_and_unmatched_audit():
    expired = policy(expires_on="2026-12-01")
    visible, audit = apply_comparison_suppressions(
        [finding()], [expired], policy_as_of="2026-12-04", max_records=10
    )
    assert len(visible) == 1 and audit[0]["status"] == "expired"
    visible, audit = apply_comparison_suppressions(
        [finding()], [policy()], policy_as_of=None, max_records=0
    )
    assert len(visible) == 1 and not audit
    visible, audit = apply_comparison_suppressions(
        [finding()], [policy(), policy(path="absent.c")], policy_as_of=None, max_records=10
    )
    assert not visible and {item["status"] for item in audit} == {"applied", "unmatched"}
    assert all(item["comparison_scope"]["role"] == "source" for item in audit)


def test_integration_preserves_comparison_coverage(tmp_path):
    document = dual_request(tmp_path)
    scanner = Scanner(Frontend())
    original = scanner.scan(document)
    changed = deepcopy(document)
    changed["suppressions"] = [
        {
            "code": "long-double-abi",
            "role": "source",
            "configuration": "default",
            "path": "a.c",
            "reason": "已审查",
        }
    ]
    result = scanner.scan(changed)
    assert not result["findings"]
    assert (
        result["extensions"][COMPARISON_EXTENSION]["coverage"]
        == original["extensions"][COMPARISON_EXTENSION]["coverage"]
    )
    assert not SchemaRegistry().validate("result", result)


def test_shared_suppression_budget_preserves_findings_and_audit_gap():
    for maximum, limit in ((0, 0), (10, 0)):
        budget = BudgetCoordinator({"max_suppression_records": limit})
        visible, audit = apply_comparison_suppressions(
            [finding()], [policy()], policy_as_of=None, max_records=maximum, budget=budget
        )
        assert len(visible) == 1 and not any(item["status"] == "applied" for item in audit)
        assert budget.snapshot()["frontiers"][0]["budget"] == "max_suppression_records"
