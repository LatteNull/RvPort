"""活动 AST 的函数身份与规则候选；不按名称或邻近位置猜测跨端关系。"""

from __future__ import annotations

import hashlib
from collections.abc import Mapping, Sequence
from pathlib import Path
from typing import Any

from .candidates import Candidate, construct
from .canonical import semantic_digest, stable_id
from .facts import (
    _FUNCTION_KINDS,
    _children,
    _qual_type,
    _walk,
    _walk_with_function,
    source_location,
    source_range,
)

ENTITY_VERSION = "1.0"


def _forwarding(node: Mapping[str, Any], body: Mapping[str, Any]) -> dict[str, Any] | None:
    statements = _children(body)
    if len(statements) != 1 or statements[0].get("kind") != "ReturnStmt":
        return None
    children = _children(statements[0])
    if len(children) != 1:
        return None
    call = children[0]
    if call.get("kind") != "CallExpr" or not _children(call):
        return None
    callee, *arguments = _children(call)
    declarations = [
        part["referencedDecl"]
        for part in _walk(callee)
        if isinstance(part.get("referencedDecl"), Mapping)
        and part["referencedDecl"].get("kind") == "FunctionDecl"
    ]
    parameters = [part for part in _children(node) if part.get("kind") == "ParmVarDecl"]
    if len(declarations) != 1 or len(arguments) != len(parameters):
        return None
    for argument, parameter in zip(arguments, parameters, strict=True):
        while argument.get("kind") in {"ImplicitCastExpr", "ParenExpr"}:
            if argument.get("kind") == "ImplicitCastExpr" and argument.get("castKind") not in {
                "LValueToRValue",
                "NoOp",
            }:
                return None
            children = _children(argument)
            if len(children) != 1:
                return None
            argument = children[0]
        declaration = argument.get("referencedDecl") or {}
        if (
            argument.get("kind") != "DeclRefExpr"
            or not parameter.get("id")
            or declaration.get("id") != parameter["id"]
        ):
            return None
    return {
        "callee": declarations[0].get("mangledName") or declarations[0].get("name"),
        "signature": _qual_type(declarations[0]),
    }


def point(location: Mapping[str, Any] | None) -> dict[str, Any]:
    if not location:
        return {}
    return dict(location.get("expansion") or location.get("spelling") or location)


def definition_digest(node: Mapping[str, Any], content: bytes) -> str | None:
    span = node.get("range") or {}
    begin, end = span.get("begin") or {}, span.get("end") or {}
    begin = begin.get("expansionLoc") or begin.get("spellingLoc") or begin
    end = end.get("expansionLoc") or end.get("spellingLoc") or end
    start, stop = begin.get("offset"), end.get("offset")
    length = end.get("tokLen", 1)
    if not isinstance(start, int) or not isinstance(stop, int) or not isinstance(length, int):
        return None
    if not (0 <= start <= stop < stop + length <= len(content)):
        return None
    return hashlib.sha256(content[start : stop + length]).hexdigest()


def function_entities(
    ast: Mapping[str, Any],
    root: Path,
    context_id: str,
) -> dict[str, dict[str, Any]]:
    """只收录活动且有函数体的项目定义；声明、系统头与模板模式不是实现。"""
    result: dict[str, dict[str, Any]] = {}
    content: dict[str, bytes] = {}
    for node, function, symbol, metadata, _, _, member, _ in _walk_with_function(
        ast,
        None,
        None,
        None,
        context_id,
        root,
    ):
        if (
            not member
            or node.get("kind") not in _FUNCTION_KINDS
            or not function
            or not any(child.get("kind") == "CompoundStmt" for child in _children(node))
            or metadata
            and metadata.get("template_pattern")
        ):
            continue
        location = point(source_location(node, root))
        span = source_range(node, root) or {}
        path = location.get("path")
        source_hash = None
        if isinstance(path, str):
            try:
                if path not in content:
                    resolved = (root / path).resolve()
                    resolved.relative_to(root.resolve())
                    content[path] = resolved.read_bytes()
                source_hash = hashlib.sha256(content[path]).hexdigest()
            except (OSError, ValueError):
                pass
        parameters = [
            {"name": child.get("name"), "type": _qual_type(child)}
            for child in _children(node)
            if child.get("kind") == "ParmVarDecl"
        ]
        descriptor: dict[str, Any] = {
            "symbol": symbol,
            "signature": _qual_type(node),
            "parameters": parameters,
            "location": location,
            "range": span,
            "source_digest": source_hash,
            "definition_digest": definition_digest(node, content[path])
            if path in content
            else None,
            "external": bool(metadata and metadata.get("external")),
        }
        body = next(child for child in _children(node) if child.get("kind") == "CompoundStmt")
        descriptor["forwarding"] = _forwarding(node, body)
        branches = [
            child
            for child in _walk(body)
            if child.get("kind") in {"IfStmt", "ConditionalOperator", "SwitchStmt"}
        ]
        calls = [
            child for child in _walk(body) if child.get("kind") in {"CallExpr", "CXXMemberCallExpr"}
        ]
        indirect = any(
            not _children(call)
            or not any(
                isinstance(descendant.get("referencedDecl"), Mapping)
                and descendant["referencedDecl"].get("kind") in _FUNCTION_KINDS
                for descendant in _walk(_children(call)[0])
            )
            for call in calls
        )
        unstructured = any(
            child.get("kind") in {"GotoStmt", "IndirectGotoStmt", "RecoveryExpr"}
            for child in _walk(body)
        )
        path_bound = 1
        for branch in branches:
            alternatives = (
                (1 + sum(child.get("kind") == "CaseStmt" for child in _walk(branch)))
                if branch["kind"] == "SwitchStmt"
                else 2
            )
            path_bound = min(path_bound * alternatives, 1048577)
        descriptor["dispatch"] = {
            "closed": not indirect and not unstructured and path_bound <= 1048576,
            "path_bound": path_bound,
            "predicates": [
                {"kind": child["kind"], "location": source_location(child, root)}
                for child in branches
            ],
            "reason": "indirect_dispatch_unresolved"
            if indirect
            else "unstructured_control_flow"
            if unstructured
            else "dispatch_set_too_large"
            if path_bound > 1048576
            else "bounded_ast_paths",
        }
        descriptor["entity_id"] = stable_id(
            "comparison-function",
            {
                "version": ENTITY_VERSION,
                "symbol": symbol,
                "signature": _qual_type(node),
                "path": path,
                "parameters": parameters,
            },
        )
        result[function] = descriptor
    by_symbol: dict[str, list[dict[str, Any]]] = {}
    for entity in result.values():
        by_symbol.setdefault(str(entity["symbol"]), []).append(entity)
    for wrapper in result.values():
        relation = wrapper["forwarding"]
        if not relation or not wrapper["source_digest"]:
            continue
        for implementation in by_symbol.get(relation["callee"], []):
            if (
                implementation["signature"] == relation["signature"] == wrapper["signature"]
                and implementation["parameters"] == wrapper["parameters"]
            ):
                boundary = {
                    key: wrapper[key] for key in ("symbol", "signature", "parameters", "location")
                }
                boundary["definition"] = wrapper["definition_digest"] or wrapper["source_digest"]
                implementation.setdefault("forwarded_by", []).append(semantic_digest(boundary))
    return result


def candidate_descriptors(
    bundle: Mapping[str, Any],
    *,
    role: str,
    configuration: str,
    revision: str,
    rules: Sequence[str],
) -> list[dict[str, Any]]:
    """每个既有候选保持局部事实；独立函数/循环不会因同一规则而合并。"""
    entities = bundle.get("comparison_entities", {})
    facts = bundle.get("facts", [])
    by_function: dict[str, list[Mapping[str, Any]]] = {}
    for fact in facts:
        function = fact.get("function_id")
        if fact.get("fact_kind") != "suppression":
            by_function.setdefault(str(function or "global:" + fact["fact_id"]), []).append(fact)
    result = []
    for function, members in sorted(by_function.items()):
        entity = entities.get(function)
        for code in rules:
            candidates = (
                [Candidate(stable_id("accuracy-boundary", {"function": function}), tuple(members))]
                if code == "numerical-accuracy-regression"
                else construct(code, members, str(bundle["context_id"]))
            )
            for candidate in candidates:
                locations = [point(fact.get("location")) for fact in candidate.facts]
                locations = sorted((value for value in locations if value), key=semantic_digest)
                # 原始 AST 引用按角色与配置命名，避免同路径/同 context 两端发生 ID 碰撞。
                identity = {
                    "version": ENTITY_VERSION,
                    "role": role,
                    "configuration": configuration,
                    "revision": revision,
                    "context": bundle["context_id"],
                    "rule": code,
                    "candidate": candidate.identity,
                }
                result.append(
                    {
                        "id": stable_id("comparison-candidate", identity),
                        **identity,
                        "entity": entity,
                        "locations": locations,
                        "facts": list(candidate.facts),
                        "dependencies": list(candidate.dependencies),
                        "selection": "selected" if entity else "unknown",
                        "selection_reason": "active_ast_definition"
                        if entity
                        else "implementation_identity_missing",
                        "compile_context": bundle["compile_context"],
                    }
                )
    return sorted(result, key=lambda item: item["id"])
