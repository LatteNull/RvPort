"""双端请求的语义校验与单端事实输入适配。"""

from __future__ import annotations

from collections.abc import Mapping
from copy import deepcopy
from dataclasses import dataclass
from pathlib import Path, PurePosixPath
from typing import Any

from . import CLANG_VERSION
from .canonical import semantic_digest
from .comparison_registry import COMPARISON_RULE_VERSION, COMPARISON_RULES
from .diagnostics import Diagnostic, diagnostic
from .numerical_accuracy import AccuracyInputError, validate_contract
from .protocol import SchemaRegistry

COMPARISON_EXTENSION = "org.rvport.floating-point-scanner.comparison"


@dataclass(frozen=True)
class ComparisonRequest:
    document: Mapping[str, Any]
    enabled_rules: tuple[str, ...]

    @property
    def request_id(self) -> str:
        return str(self.document["request_id"])

    def configurations(self, role: str) -> dict[str, Mapping[str, Any]]:
        return {
            item["id"]: item for item in self.document["endpoints"][role].get("configurations", [])
        }

    def endpoint_request(self, role: str, configuration_id: str) -> dict[str, Any]:
        endpoint = self.document["endpoints"][role]
        configuration = self.configurations(role)[configuration_id]
        result = {
            "kind": "FloatingPointPrecisionScanRequest",
            "schema_version": "1.4",
            "request_id": self.request_id,
            "project_root": endpoint["project_root"],
            "source_revision": endpoint["source_revision"],
            "source_profile": configuration["profile"],
            "target_profile": configuration["profile"],
            "input": deepcopy(configuration["input"]),
            "rules": {"enabled": []},
            "budgets": {
                key: value
                for key, value in self.document.get("budgets", {}).items()
                if key
                not in {"max_configuration_pairs", "max_matching_edges", "max_dispatch_paths"}
            },
        }
        if "bitcode_artifact_set" in configuration:
            result["bitcode_artifact_set"] = deepcopy(configuration["bitcode_artifact_set"])
        if "build_context" in configuration:
            result["build_contexts"] = {"source": deepcopy(configuration["build_context"])}
        if "cache" in self.document:
            result["cache"] = deepcopy(self.document["cache"])
            if result["cache"].get("root"):
                result["cache"]["root"] = str(
                    Path(endpoint["project_root"])
                    / result["cache"]["root"]
                    / role
                    / configuration_id
                )
        return result


def request_error(code: str) -> Diagnostic:
    if code == "rules_not_available":
        return diagnostic(
            code,
            "comparison_request",
            "新模式只接受数值比较规则；intrinsic 架构兼容性由 KBscanner 判断。",
            "This mode accepts numerical comparison rules; "
            "KBscanner owns intrinsic architecture compatibility.",
        )
    return diagnostic(
        code,
        "comparison_request",
        f"双端比较请求无效：{code}。",
        f"Invalid cross-architecture comparison request: {code}.",
    )


def safe_selector_path(path: str, *, pattern: bool = False) -> bool:
    value = PurePosixPath(path)
    return bool(
        path.strip()
        and "\\" not in path
        and ":" not in path
        and not value.is_absolute()
        and ".." not in value.parts
        and path not in {".", "*", "**", "**/*"}
        and (pattern or not any(character in path for character in "*?[]"))
    )


def parse_comparison_request(
    document: Mapping[str, Any], schemas: SchemaRegistry
) -> tuple[ComparisonRequest | None, list[Diagnostic]]:
    errors = schemas.validate("comparison_request", document)
    if errors:
        return None, errors
    rules = document.get("rules", {})
    enabled = rules.get("enabled", COMPARISON_RULES)
    disabled = rules.get("disabled", [])
    versions = rules.get("versions", {})
    if (set(enabled) | set(disabled) | set(versions)) - set(COMPARISON_RULES):
        errors.append(request_error("rules_not_available"))
    if "enabled" in rules and set(enabled) & set(disabled):
        errors.append(request_error("conflicting_rule_selection"))
    if any(value != COMPARISON_RULE_VERSION for value in versions.values()):
        errors.append(request_error("rule_version_unsupported"))
    selected = tuple(code for code in COMPARISON_RULES if code in enabled and code not in disabled)
    configurations: dict[str, set[str]] = {}
    for role, endpoint in document["endpoints"].items():
        if endpoint["role"] != role:
            errors.append(request_error("endpoint_role_mismatch"))
        ids = [item["id"] for item in endpoint.get("configurations", [])]
        configurations[role] = set(ids)
        if len(ids) != len(set(ids)):
            errors.append(request_error("duplicate_configuration_id"))
        for configuration in endpoint.get("configurations", []):
            compiler = configuration["compiler"]
            if compiler["version"] != CLANG_VERSION:
                errors.append(request_error("compiler_version_mismatch"))
            family = "x86_64" if role == "source" else "riscv64"
            if compiler["target"].split("-")[0] != family:
                errors.append(request_error("configuration_architecture_mismatch"))
    pairs = document["configuration_pairs"]
    pair_ids = {item["id"] for item in pairs}
    pair_members = {(item["source"], item["target"]) for item in pairs}
    if len(pair_ids) != len(pairs) or len(pair_members) != len(pairs):
        errors.append(request_error("duplicate_configuration_pair"))
    for pair in pairs:
        for role in ("source", "target"):
            missing = document["endpoints"][role]["availability"] == "missing"
            if (missing and pair[role] is not None) or (
                not missing and pair[role] not in configurations[role]
            ):
                errors.append(request_error("configuration_pair_reference_invalid"))
    for role in ("source", "target"):
        if configurations[role] - {pair[role] for pair in pairs}:
            errors.append(request_error("configuration_not_compared"))
    hints = document.get("pairing_hints", [])
    hint_ids = {item["id"] for item in hints}
    if len(hint_ids) != len(hints):
        errors.append(request_error("duplicate_pairing_hint"))
    for hint in hints:
        if hint["configuration_pair"] not in pair_ids:
            errors.append(request_error("pairing_hint_reference_invalid"))
        if any(not safe_selector_path(hint[role]["path"]) for role in ("source", "target")):
            errors.append(request_error("pairing_selector_path_invalid"))
    contracts = document.get("accuracy_contracts", [])
    contract_ids = {item["id"] for item in contracts}
    if len(contract_ids) != len(contracts):
        errors.append(request_error("duplicate_accuracy_contract"))
    if len({item["pairing_hint"] for item in contracts}) != len(contracts):
        errors.append(request_error("multiple_contracts_for_pairing_hint"))
    for contract in contracts:
        if contract["pairing_hint"] not in hint_ids:
            errors.append(request_error("accuracy_hint_reference_invalid"))
        try:
            validate_contract(contract)
        except AccuracyInputError as exc:
            errors.append(request_error(str(exc)))
    evidence = document.get("accuracy_evidence", [])
    if len({item["contract_id"] for item in evidence}) != len(evidence):
        errors.append(request_error("duplicate_accuracy_evidence"))
    for item in evidence:
        if item["contract_id"] not in contract_ids:
            errors.append(request_error("accuracy_contract_reference_invalid"))
    cache_root = document.get("cache", {}).get("root")
    if cache_root is not None and not safe_selector_path(cache_root):
        errors.append(request_error("cache_root_must_be_relative"))
    scopes: set[str] = set()
    for proof in document.get("selection_evidence", []):
        if proof["configuration"] not in configurations[proof["role"]] or not safe_selector_path(
            proof["path"]
        ):
            errors.append(request_error("selection_proof_scope_invalid"))
    for item in document.get("suppressions", []):
        scope = semantic_digest({key: value for key, value in item.items() if key != "reason"})
        if (
            item["code"] not in selected
            or not safe_selector_path(item["path"], pattern=True)
            or not item["reason"].strip()
            or scope in scopes
            or item.get("end_line", 1) < item.get("start_line", 1)
            or ("expires_on" in item and "policy_as_of" not in document)
            or (
                "configuration" in item
                and item["configuration"] not in configurations[item["role"]]
            )
        ):
            errors.append(request_error("invalid_comparison_suppression"))
        scopes.add(scope)
    if errors:
        return None, errors
    return ComparisonRequest(deepcopy(dict(document)), selected), []
