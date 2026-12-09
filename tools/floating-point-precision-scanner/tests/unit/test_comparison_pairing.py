"""配对关系的正反例、歧义和有界规模测试。"""

from copy import deepcopy

from floating_point_precision_scanner.budget import BudgetCoordinator
from floating_point_precision_scanner.comparison_pairing import match_candidates


def candidate(role, identity, *, digest="a" * 64, line=2, symbol="f", signature="float (float)"):
    return {
        "id": identity,
        "role": role,
        "rule": "mixed-precision-conversion",
        "selection": "selected",
        "locations": [{"path": "a.c", "line": line, "column": 1}],
        "entity": {
            "symbol": symbol,
            "signature": signature,
            "parameters": [{"name": "x", "type": "float"}],
            "source_digest": digest,
            "location": {"path": "a.c", "line": 1, "column": 1},
        },
    }


def hint(**changes):
    value = {
        "id": "mapping",
        "configuration_pair": "config",
        "basis": "explicit_mapping",
        "source": {"path": "a.c", "symbol": "f", "signature": "float (float)"},
        "target": {"path": "a.c", "symbol": "g", "signature": "float (float)"},
    }
    value.update(changes)
    return value


def test_same_source_and_order_invariance():
    left = [candidate("source", "s1"), candidate("source", "s2", line=3)]
    right = [candidate("target", "t2", line=3), candidate("target", "t1")]
    result = match_candidates("config", left, right, [], BudgetCoordinator({}))
    assert len(result) == 2 and {item["state"] for item in result} == {"verified"}
    assert {(item["source"], item["target"]) for item in result} == {("s1", "t1"), ("s2", "t2")}
    assert result == match_candidates("config", left[::-1], right[::-1], [], BudgetCoordinator({}))


def test_same_name_different_revision_and_missing_source_proof_do_not_pair():
    left, right = candidate("source", "s"), candidate("target", "t", digest="b" * 64)
    result = match_candidates("config", [left], [right], [], BudgetCoordinator({}))
    assert len(result) == 2 and {item["state"] for item in result} == {"unpaired"}
    right["entity"]["source_digest"] = None
    assert len(match_candidates("config", [left], [right], [], BudgetCoordinator({}))) == 2
    right["entity"] = None
    assert len(match_candidates("config", [left], [right], [], BudgetCoordinator({}))) == 2


def test_explicit_intent_does_not_prove_algorithm_equivalence():
    left, right = candidate("source", "s"), candidate("target", "t", symbol="g", digest="b" * 64)
    result = match_candidates("config", [left], [right], [hint()], BudgetCoordinator({}))
    assert len(result) == 1 and result[0]["state"] == "assumed"
    right["entity"]["parameters"][0]["name"] = "other"
    result = match_candidates("config", [left], [right], [hint()], BudgetCoordinator({}))
    assert result[0]["state"] == "unknown" and result[0]["basis"] == "interface_contract_mismatch"


def test_multiple_candidates_require_explicit_child_identity():
    left = [candidate("source", "s1"), candidate("source", "s2", line=3)]
    right = [candidate("target", "t", symbol="g")]
    result = match_candidates("config", left, right, [hint()], BudgetCoordinator({}))
    assert len(result) == 3 and {item["state"] for item in result} == {"ambiguous"}
    selected = hint()
    selected["source"]["candidate_id"] = "s2"
    result = match_candidates("config", left, right, [selected], BudgetCoordinator({}))
    assert {(item["source"], item["target"], item["state"]) for item in result} == {
        ("s2", "t", "assumed"),
        ("s1", None, "unpaired"),
    }


def test_hint_missing_target_wrong_config_and_selector():
    left = [candidate("source", "s")]
    result = match_candidates("config", left, [], [hint()], BudgetCoordinator({}))
    assert result[0]["basis"] == "explicit_mapping_unresolved"
    result = match_candidates(
        "config", left, [], [hint(configuration_pair="other")], BudgetCoordinator({})
    )
    assert result[0]["basis"] == "source_only"


def test_ambiguity_does_not_expand_cartesian_product():
    left = [candidate("source", f"s{i}") for i in range(300)]
    right = [candidate("target", f"t{i}") for i in range(300)]
    budget = BudgetCoordinator({"max_matching_edges": 601})
    result = match_candidates("config", left, right, [], budget)
    assert len(result) == 600 and {item["state"] for item in result} == {"ambiguous"}
    assert budget.snapshot()["logical_used"]["max_matching_edges"] == 600


def test_budget_keeps_all_candidate_denominators():
    left = [candidate("source", f"s{i}", line=i + 2) for i in range(4)]
    right = [candidate("target", f"t{i}", line=i + 2) for i in range(4)]
    budget = BudgetCoordinator({"max_matching_edges": 0})
    result = match_candidates("config", left, right, [], budget)
    assert {item["source"] for item in result if item["source"]} == {item["id"] for item in left}
    assert {item["target"] for item in result if item["target"]} == {item["id"] for item in right}
    assert {item["state"] for item in result} == {"unknown"}
    assert budget.snapshot()["frontiers"][0]["budget"] == "max_matching_edges"


def test_selection_unknown_and_signature_change():
    left, right = candidate("source", "s"), candidate("target", "t")
    right["selection"] = "unknown"
    assert len(match_candidates("config", [left], [right], [], BudgetCoordinator({}))) == 2


def test_overlapping_hints_preserve_ambiguity_independent_of_order():
    left = [candidate("source", "s")]
    right = [candidate("target", "t", symbol="g"), candidate("target", "t2", symbol="h")]
    first, second = hint(), hint(id="other")
    second["target"]["symbol"] = "h"
    results = [
        match_candidates("config", left, right, hints, BudgetCoordinator({}))
        for hints in ([first, second], [second, first])
    ]
    assert results[0] == results[1]
    assert len(results[0]) == 3
    assert {pair["state"] for pair in results[0]} == {"ambiguous"}
    assert {pair["basis"] for pair in results[0]} == {"overlapping_explicit_mappings"}


def test_explicit_hint_cannot_promote_unknown_selection():
    left, right = candidate("source", "s"), candidate("target", "t", symbol="g")
    right["selection"] = "unknown"
    result = match_candidates("config", [left], [right], [hint()], BudgetCoordinator({}))
    assert result[0]["state"] == "unknown"
    assert result[0]["basis"] == "selection_incomplete"


def test_proven_wrapper_pairs_one_computation_and_rejects_multiple_children():
    source, target = (
        candidate("source", "s", symbol="x86"),
        candidate("target", "t", symbol="rv", digest="b" * 64),
    )
    for item in (source, target):
        item["entity"]["forwarded_by"] = ["common-wrapper-contract"]
    pairs = match_candidates("config", [source], [target], [], BudgetCoordinator({}))
    assert pairs[0]["state"] == "verified" and pairs[0]["basis"] == "verified_forwarding_boundary"
    extra = deepcopy(source)
    extra["id"] = "other-loop"
    pairs = match_candidates("config", [source, extra], [target], [], BudgetCoordinator({}))
    assert len(pairs) == 3 and all(item["state"] == "unpaired" for item in pairs)
    exhausted = match_candidates(
        "config", [source], [target], [], BudgetCoordinator({}), exhausted=True
    )
    assert len(exhausted) == 2 and all(item["state"] == "unknown" for item in exhausted)


def test_unrelated_function_changes_do_not_unpair_same_definition():
    source, target = candidate("source", "s"), candidate("target", "t", digest="b" * 64)
    for item in (source, target):
        item["entity"]["definition_digest"] = "fixed-function-bytes"
    pair = match_candidates("config", [source], [target], [], BudgetCoordinator({}))[0]
    assert pair["state"] == "verified"
    right = deepcopy(source)
    right["id"], right["role"] = "t", "target"
    right["entity"]["signature"] = "double (double)"
    assert len(match_candidates("config", [source], [right], [], BudgetCoordinator({}))) == 2
