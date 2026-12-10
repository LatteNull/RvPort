"""本地活动实现证据与可选 KB 适配证明的局部核对。"""

from __future__ import annotations

from collections.abc import Mapping, Sequence
from typing import Any

from .budget import BudgetCoordinator, BudgetExceeded
from .canonical import semantic_digest


def apply_selection_evidence(
    candidates: Sequence[dict[str, Any]],
    proofs: Sequence[Mapping[str, Any]],
    budget: BudgetCoordinator,
) -> list[dict[str, Any]]:
    index: dict[tuple[str, str, str, str], list[Mapping[str, Any]]] = {}
    for proof in proofs:
        index.setdefault(
            (proof["role"], proof["configuration"], proof["path"], proof["symbol"]), []
        ).append(proof)
    consumed: set[tuple[str, str, str, str]] = set()
    seen: set[str] = set()
    path_states: dict[tuple[str, str, str, str], str | None] = {}
    audit = []
    for candidate in candidates:
        entity = candidate.get("entity")
        if not entity:
            continue
        key = (
            candidate["role"],
            candidate["configuration"],
            entity["location"].get("path", ""),
            entity["symbol"],
        )
        use = (*key[:2], candidate["context"], entity["entity_id"])
        if use not in path_states:
            dispatch = entity.get("dispatch", {"closed": True, "path_bound": 1})
            reason = None if dispatch["closed"] else dispatch["reason"]
            try:
                budget.consume(
                    "max_dispatch_paths",
                    dispatch["path_bound"],
                    scope="selection",
                    frontier=entity["entity_id"],
                )
            except BudgetExceeded:
                reason = "dispatch_path_budget_exceeded"
            path_states[use] = reason
        if path_states[use]:
            candidate["selection"], candidate["selection_reason"] = "unknown", path_states[use]
        for proof in index.get(key, []):
            seen.add(proof["proof_digest"])
            expected_digest = semantic_digest(
                {field: value for field, value in proof.items() if field != "proof_digest"}
            )
            if proof["proof_digest"] != expected_digest:
                disposition = "digest_mismatch"
            elif (
                proof["revision"] != candidate["revision"]
                or proof["source_digest"] != entity["source_digest"]
                or proof["context_id"] != candidate["context"]
                or proof["use_id"] != candidate["context"]
            ):
                disposition = "stale_or_different_use"
            elif not proof["complete"]:
                disposition = "incomplete_proof"
            elif proof["state"] == "excluded":
                candidate["selection"], candidate["selection_reason"] = (
                    "unknown",
                    "contradictory_selection_proof",
                )
                disposition = "contradiction"
            else:
                # 外部声明不能把本地 unknown 提升为 selected，也不能证明数值等价。
                disposition = "consistent" if proof["state"] == "selected" else "insufficient_proof"
            audit_key = (*key[:2], proof["proof_digest"], disposition)
            if audit_key not in consumed:
                consumed.add(audit_key)
                audit.append(
                    {
                        "role": candidate["role"],
                        "configuration": candidate["configuration"],
                        "proofDigest": proof["proof_digest"],
                        "disposition": disposition,
                    }
                )
    for proof in proofs:
        if proof["proof_digest"] not in seen:
            audit.append(
                {
                    "role": proof["role"],
                    "configuration": proof["configuration"],
                    "proofDigest": proof["proof_digest"],
                    "disposition": "no_active_candidate",
                }
            )
    return sorted(audit, key=semantic_digest)
