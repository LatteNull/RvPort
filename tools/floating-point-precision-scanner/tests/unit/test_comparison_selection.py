"""选择证明作用域、冲突与路径预算。"""

from copy import deepcopy

import pytest

from floating_point_precision_scanner.budget import BudgetCoordinator
from floating_point_precision_scanner.canonical import semantic_digest
from floating_point_precision_scanner.comparison_selection import apply_selection_evidence


def candidate():
    return {
        "role": "target",
        "configuration": "rv",
        "context": "a" * 64,
        "revision": "rev",
        "selection": "selected",
        "selection_reason": "active_ast_definition",
        "entity": {
            "entity_id": "entity",
            "symbol": "f",
            "location": {"path": "a.c"},
            "source_digest": "b" * 64,
            "dispatch": {"closed": True, "path_bound": 2, "reason": "bounded_ast_paths"},
        },
    }


def proof(**changes):
    value = {
        "schema_version": "1.0",
        "producer": "KBscanner",
        "producer_version": "fixed-adapter-fixture",
        "role": "target",
        "configuration": "rv",
        "context_id": "a" * 64,
        "use_id": "a" * 64,
        "revision": "rev",
        "path": "a.c",
        "symbol": "f",
        "source_digest": "b" * 64,
        "state": "selected",
        "complete": True,
        **changes,
    }
    value["proof_digest"] = semantic_digest(value)
    return value


def test_no_kb_report_and_reused_candidate_path_accounting():
    values = [candidate(), candidate()]
    budget = BudgetCoordinator({"max_dispatch_paths": 2})
    assert apply_selection_evidence(values, [], budget) == []
    assert all(item["selection"] == "selected" for item in values)
    assert budget.snapshot()["logical_used"]["max_dispatch_paths"] == 2


@pytest.mark.parametrize(
    "changes,disposition",
    [
        ({"state": "excluded"}, "contradiction"),
        ({"state": "unknown"}, "insufficient_proof"),
        ({"complete": False}, "incomplete_proof"),
        ({"revision": "old"}, "stale_or_different_use"),
        ({"source_digest": "c" * 64}, "stale_or_different_use"),
        ({"context_id": "c" * 64}, "stale_or_different_use"),
        ({"use_id": "c" * 64}, "stale_or_different_use"),
        ({}, "consistent"),
    ],
)
def test_proof_validation_and_local_conflicts(changes, disposition):
    values = [candidate(), candidate()]
    audit = apply_selection_evidence(values, [proof(**changes)], BudgetCoordinator({}))
    assert len(audit) == 1 and audit[0]["disposition"] == disposition
    assert values[0]["selection"] == ("unknown" if disposition == "contradiction" else "selected")


def test_tampered_proof_and_other_configuration_do_not_affect_selection():
    bad = proof()
    bad["complete"] = False
    item = candidate()
    audit = apply_selection_evidence(
        [item], [bad, proof(configuration="other")], BudgetCoordinator({})
    )
    assert {entry["disposition"] for entry in audit} == {"digest_mismatch", "no_active_candidate"}
    assert item["selection"] == "selected"


def test_unclosed_or_exhausted_paths_cannot_be_promoted_by_kb_claim():
    item = candidate()
    item["entity"]["dispatch"].update(closed=False, reason="indirect_dispatch_unresolved")
    apply_selection_evidence([item], [proof()], BudgetCoordinator({}))
    assert (
        item["selection"] == "unknown"
        and item["selection_reason"] == "indirect_dispatch_unresolved"
    )
    other = deepcopy(item)
    apply_selection_evidence([other], [], BudgetCoordinator({"max_dispatch_paths": 0}))
    assert other["selection_reason"] == "dispatch_path_budget_exceeded"
    other["entity"] = None
    assert apply_selection_evidence([other], [], BudgetCoordinator({})) == []
