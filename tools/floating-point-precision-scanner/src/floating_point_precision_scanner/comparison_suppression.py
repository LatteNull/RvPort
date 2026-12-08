"""按端角色、配置、计算对和任一该端位置应用 suppression。"""

from __future__ import annotations

import fnmatch
from collections.abc import Mapping, Sequence
from typing import Any

from .budget import BudgetCoordinator, BudgetExceeded
from .canonical import stable_id


def matches(policy: Mapping[str, Any], finding: Mapping[str, Any]) -> bool:
    if policy["code"] != finding["finding_code"]:
        return False
    if policy.get("pair") and policy["pair"] != finding["semantic"]["pair"]:
        return False
    for occurrence in finding["comparison_occurrences"]:
        if occurrence["role"] != policy["role"]:
            continue
        if policy.get("configuration") and occurrence["configuration"] != policy["configuration"]:
            continue
        location = occurrence["location"]
        if not fnmatch.fnmatchcase(location["path"], policy["path"]):
            continue
        if (
            "start_line" in policy
            and not policy["start_line"] <= location["line"] <= policy["end_line"]
        ):
            continue
        return True
    return False


def apply_comparison_suppressions(
    findings: Sequence[Mapping[str, Any]],
    policies: Sequence[Mapping[str, Any]],
    *,
    policy_as_of: str | None,
    max_records: int,
    budget: BudgetCoordinator | None = None,
) -> tuple[tuple[Mapping[str, Any], ...], tuple[Mapping[str, Any], ...]]:
    ordered = sorted(policies, key=lambda item: stable_id("comparison-policy", item))
    records: list[Mapping[str, Any]] = []
    visible = []
    used: set[int] = set()

    def record(policy: Mapping[str, Any], finding_id: str | None, status: str) -> None:
        scope = {key: policy.get(key) for key in ("role", "configuration", "pair")}
        identity = {
            "scope": scope,
            "code": policy["code"],
            "path": policy["path"],
            "start_line": policy.get("start_line"),
            "end_line": policy.get("end_line"),
            "finding": finding_id,
            "expires_on": policy.get("expires_on"),
        }
        records.append(
            {
                "suppression_id": stable_id("comparison-suppression", identity),
                "finding_id": finding_id,
                "finding_code": policy["code"],
                "path": policy["path"],
                "start_line": policy.get("start_line"),
                "end_line": policy.get("end_line"),
                "reason": policy["reason"],
                "reason_en": "Request policy: " + policy["reason"],
                "source": "request",
                "status": status,
                "expires_on": policy.get("expires_on"),
                "comparison_scope": scope,
            }
        )

    for finding in sorted(findings, key=lambda item: item["finding_id"]):
        suppressed = False
        for index, policy in enumerate(ordered):
            if not matches(policy, finding):
                continue
            if len(records) >= max_records:
                if budget:
                    budget.record_frontier(
                        "max_suppression_records",
                        scope="comparison-suppression",
                        frontier=finding["finding_id"],
                        used=len(records) + 1,
                    )
                continue
            if budget:
                try:
                    budget.consume(
                        "max_suppression_records",
                        scope="comparison-suppression",
                        frontier=finding["finding_id"],
                    )
                except BudgetExceeded:
                    continue
            used.add(index)
            expired = (
                policy.get("expires_on") is not None
                and policy_as_of is not None
                and policy_as_of > policy["expires_on"]
            )
            record(policy, finding["finding_id"], "expired" if expired else "applied")
            if not expired:
                suppressed = True
                break
        if not suppressed:
            visible.append(finding)
    for index, policy in enumerate(ordered):
        if index not in used and len(records) < max_records:
            record(policy, None, "unmatched")
        elif index not in used and budget:
            budget.record_frontier(
                "max_suppression_records",
                scope="comparison-suppression",
                frontier=None,
                used=len(records) + 1,
            )
    return tuple(visible), tuple(records)
