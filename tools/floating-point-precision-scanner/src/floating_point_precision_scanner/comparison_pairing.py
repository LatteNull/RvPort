"""配置内的索引匹配和完整分母；歧义桶不展开为笛卡尔积。"""

from __future__ import annotations

from collections import defaultdict
from collections.abc import Mapping, Sequence
from typing import Any

from .budget import BudgetCoordinator, BudgetExceeded
from .canonical import semantic_digest, stable_id

PAIRING_VERSION = "1.0"


def _selector(candidate: Mapping[str, Any], selector: Mapping[str, Any]) -> bool:
    entity = candidate.get("entity") or {}
    return bool(
        entity.get("symbol") == selector["symbol"]
        and entity.get("signature") == selector["signature"]
        and entity.get("location", {}).get("path") == selector["path"]
        and ("candidate_id" not in selector or candidate["id"] == selector["candidate_id"])
    )


def _same_source_key(candidate: Mapping[str, Any]) -> str | None:
    entity = candidate.get("entity")
    if not entity or not entity.get("source_digest") or candidate["selection"] != "selected":
        return None
    return semantic_digest(
        {
            "rule": candidate["rule"],
            "symbol": entity["symbol"],
            "signature": entity["signature"],
            "parameters": entity["parameters"],
            "source_digest": entity.get("definition_digest") or entity["source_digest"],
            "definition": entity["location"],
            "occurrences": candidate["locations"],
        }
    )


def _pair(
    config_pair: str,
    source: Mapping[str, Any] | None,
    target: Mapping[str, Any] | None,
    *,
    state: str,
    basis: str,
    hint: Mapping[str, Any] | None = None,
) -> dict[str, Any]:
    identity = {
        "version": PAIRING_VERSION,
        "configuration_pair": config_pair,
        "source": source["id"] if source else None,
        "target": target["id"] if target else None,
        "basis": basis,
        "hint": hint["id"] if hint else None,
    }
    return {
        "id": stable_id("numerical-comparison-pair", identity),
        **identity,
        "state": state,
        "rule": (source or target or {})["rule"],
        "source_candidate": source,
        "target_candidate": target,
    }


def match_candidates(
    config_pair: str,
    source: Sequence[Mapping[str, Any]],
    target: Sequence[Mapping[str, Any]],
    hints: Sequence[Mapping[str, Any]],
    budget: BudgetCoordinator,
    *,
    exhausted: bool = False,
) -> list[dict[str, Any]]:
    """显式 hint 先绑定；匹配失败也保留每端每个候选的独立记录。"""
    ordered = {
        "source": sorted(source, key=lambda value: value["id"]),
        "target": sorted(target, key=lambda value: value["id"]),
    }
    remaining = {role: {item["id"]: item for item in values} for role, values in ordered.items()}
    indexed: dict[str, dict[tuple[str, str, str], list[Mapping[str, Any]]]] = {}
    for role, values in ordered.items():
        index: dict[tuple[str, str, str], list[Mapping[str, Any]]] = defaultdict(list)
        for item in values:
            entity = item.get("entity") or {}
            key = (
                entity.get("location", {}).get("path", ""),
                entity.get("symbol", ""),
                entity.get("signature", ""),
            )
            index[key].append(item)
        indexed[role] = index
    output = []

    def append(
        source_item: Mapping[str, Any] | None,
        target_item: Mapping[str, Any] | None,
        state: str,
        basis: str,
        hint: Mapping[str, Any] | None = None,
    ) -> None:
        nonlocal exhausted
        pair = _pair(config_pair, source_item, target_item, state=state, basis=basis, hint=hint)
        try:
            budget.check_resources("pairing", pair["id"])
            budget.consume("max_matching_edges", scope="pairing", frontier=pair["id"])
        except BudgetExceeded:
            exhausted = True
            pair["state"], pair["basis"] = "unknown", "matching_budget_exceeded"
        output.append(pair)
        for role, item in (("source", source_item), ("target", target_item)):
            if item:
                remaining[role].pop(item["id"], None)

    relevant_hints = sorted(
        (hint for hint in hints if hint["configuration_pair"] == config_pair),
        key=lambda value: value["id"],
    )
    claims: dict[str, set[str]] = defaultdict(set)
    resolved: dict[str, dict[str, list[Mapping[str, Any]]]] = {}
    for hint in relevant_hints if not exhausted else []:
        resolved[hint["id"]] = {}
        for role in ("source", "target"):
            selector = hint[role]
            key = (selector["path"], selector["symbol"], selector["signature"])
            values = [item for item in indexed[role].get(key, []) if _selector(item, selector)]
            resolved[hint["id"]][role] = values
            for item in values:
                claims[item["id"]].add(hint["id"])
    conflicting = {hint for values in claims.values() if len(values) > 1 for hint in values}
    for role, values in ordered.items():
        for item in values:
            if claims[item["id"]] & conflicting:
                append(
                    item if role == "source" else None,
                    item if role == "target" else None,
                    "ambiguous",
                    "overlapping_explicit_mappings",
                )
    for hint in relevant_hints:
        if exhausted:
            continue
        if hint["id"] in conflicting:
            continue
        sides = {
            role: [item for item in resolved[hint["id"]][role] if item["id"] in remaining[role]]
            for role in ("source", "target")
        }
        codes = sorted({item["rule"] for values in sides.values() for item in values})
        for code in codes:
            left = [item for item in sides["source"] if item["rule"] == code]
            right = [item for item in sides["target"] if item["rule"] == code]
            if len(left) == len(right) == 1:
                compatible = (
                    left[0]["entity"]["signature"] == right[0]["entity"]["signature"]
                    and left[0]["entity"]["parameters"] == right[0]["entity"]["parameters"]
                )
                selected = left[0]["selection"] == right[0]["selection"] == "selected"
                append(
                    left[0],
                    right[0],
                    "assumed" if compatible and selected else "unknown",
                    "selection_incomplete"
                    if not selected
                    else "explicit_mapping"
                    if compatible
                    else "interface_contract_mismatch",
                    hint,
                )
            else:
                for role, items in (("source", left), ("target", right)):
                    for item in items:
                        append(
                            item if role == "source" else None,
                            item if role == "target" else None,
                            "ambiguous" if left and right else "unpaired",
                            "explicit_mapping_unresolved",
                            hint,
                        )

    boundaries: dict[str, dict[str, list[Mapping[str, Any]]]] = defaultdict(
        lambda: {"source": [], "target": []}
    )
    for role in ("source", "target"):
        for item in remaining[role].values():
            entity = item.get("entity") or {}
            forwarding = entity.get("forwarded_by", [])
            if item["selection"] == "selected" and len(forwarding) == 1:
                boundary = semantic_digest({"wrapper": forwarding[0], "rule": item["rule"]})
                boundaries[boundary][role].append(item)
    for boundary in sorted(boundaries):
        group = boundaries[boundary]
        if exhausted:
            break
        if len(group["source"]) == len(group["target"]) == 1:
            append(
                group["source"][0], group["target"][0], "verified", "verified_forwarding_boundary"
            )

    buckets: dict[str, dict[str, list[Mapping[str, Any]]]] = defaultdict(
        lambda: {"source": [], "target": []}
    )
    for role in ("source", "target"):
        for item in remaining[role].values():
            source_key = _same_source_key(item)
            if source_key:
                buckets[source_key][role].append(item)
    for source_key in sorted(buckets):
        bucket = buckets[source_key]
        if exhausted:
            break
        if len(bucket["source"]) == len(bucket["target"]) == 1:
            append(bucket["source"][0], bucket["target"][0], "verified", "same_source_entity")
        elif bucket["source"] and bucket["target"]:
            for role in ("source", "target"):
                for item in bucket[role]:
                    append(
                        item if role == "source" else None,
                        item if role == "target" else None,
                        "ambiguous",
                        "multiple_build_uses",
                    )
    for role in ("source", "target"):
        for item in list(remaining[role].values()):
            output.append(
                _pair(
                    config_pair,
                    item if role == "source" else None,
                    item if role == "target" else None,
                    state="unknown" if exhausted else "unpaired",
                    basis="matching_budget_exceeded" if exhausted else f"{role}_only",
                )
            )
    return sorted(output, key=lambda item: item["id"])
