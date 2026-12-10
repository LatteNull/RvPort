"""实现定义、活动函数边界与候选选择，不使用名字近似作为证明。"""

from copy import deepcopy
from types import SimpleNamespace

from tests.unit.test_comparison_application import Frontend

from floating_point_precision_scanner.comparison_entities import (
    _forwarding,
    candidate_descriptors,
    definition_digest,
    function_entities,
    point,
)


def ast(tmp_path):
    source = tmp_path / "a.c"
    source.write_text("long double f(long double x) { return x; }\n")
    return Frontend().ast(SimpleNamespace(absolute_file=source)), source


def test_definitions_only_and_unreadable_source(tmp_path):
    document, source = ast(tmp_path)
    definition = document["inner"][0]
    declaration = deepcopy(definition)
    declaration["inner"] = declaration["inner"][:1]
    foreign = deepcopy(definition)
    foreign["loc"]["file"] = "/foreign/header.h"
    document["inner"].extend([declaration, foreign])
    values = function_entities(document, tmp_path, "a" * 64)
    assert len(values) == 1
    entity = next(iter(values.values()))
    assert entity["parameters"] == [{"name": "x", "type": "long double"}]
    assert len(entity["source_digest"]) == 64 and entity["dispatch"]["closed"]
    source.unlink()
    assert (
        next(iter(function_entities(document, tmp_path, "a" * 64).values()))["source_digest"]
        is None
    )


def test_template_pattern_is_not_an_instantiated_implementation(tmp_path):
    document, _ = ast(tmp_path)
    template = document["inner"][0]
    template.pop("mangledName")
    wrapped = {
        "kind": "TranslationUnitDecl",
        "inner": [{"kind": "FunctionTemplateDecl", "inner": [template]}],
    }
    assert not function_entities(wrapped, tmp_path, "a" * 64)


def test_runtime_dispatch_closure(tmp_path):
    document, _ = ast(tmp_path)
    body = document["inner"][0]["inner"][-1]
    body["inner"].append(
        {
            "kind": "IfStmt",
            "inner": [
                {
                    "kind": "CallExpr",
                    "inner": [
                        {
                            "kind": "DeclRefExpr",
                            "referencedDecl": {"kind": "FunctionDecl", "name": "callee"},
                        },
                    ],
                }
            ],
        }
    )
    entity = next(iter(function_entities(document, tmp_path, "a" * 64).values()))
    assert entity["dispatch"]["closed"] and entity["dispatch"]["path_bound"] == 2
    body["inner"][-1]["inner"][0]["inner"][0]["referencedDecl"]["kind"] = "ParmVarDecl"
    assert (
        next(iter(function_entities(document, tmp_path, "a" * 64).values()))["dispatch"]["reason"]
        == "indirect_dispatch_unresolved"
    )
    body["inner"] = [{"kind": "GotoStmt"}]
    assert (
        next(iter(function_entities(document, tmp_path, "a" * 64).values()))["dispatch"]["reason"]
        == "unstructured_control_flow"
    )


def test_candidate_globals_and_missing_location_remain_unknown():
    fact = {
        "fact_id": "fact",
        "fact_kind": "type",
        "type": "long double",
        "function_id": None,
        "location": None,
        "payload": {"is_long_double": True, "boundary_kind": "global"},
    }
    bundle = {
        "facts": [fact, {"fact_id": "s", "fact_kind": "suppression"}],
        "context_id": "context",
        "compile_context": {},
    }
    values = candidate_descriptors(
        bundle,
        role="source",
        configuration="x",
        revision="rev",
        rules=["long-double-abi", "numerical-accuracy-regression"],
    )
    assert len(values) == 2 and all(
        item["selection"] == "unknown" and not item["locations"] for item in values
    )
    assert point(None) == {}
    assert point({"expansion": {"path": "a.c"}, "spelling": {"path": "macro.h"}}) == {"path": "a.c"}
    assert point({"spelling": {"path": "macro.h"}}) == {"path": "macro.h"}


def forwarding_ast(tmp_path):
    document, _ = ast(tmp_path)
    wrapper = document["inner"][0]
    parameter = wrapper["inner"][0]
    parameter["id"] = "parameter"
    callee = {
        "kind": "DeclRefExpr",
        "referencedDecl": {
            "kind": "FunctionDecl",
            "name": "implementation",
            "type": {"qualType": "long double (long double)"},
        },
    }
    argument = {
        "kind": "ImplicitCastExpr",
        "castKind": "LValueToRValue",
        "inner": [
            {"kind": "DeclRefExpr", "referencedDecl": {"kind": "ParmVarDecl", "id": "parameter"}}
        ],
    }
    body = {
        "kind": "CompoundStmt",
        "inner": [
            {"kind": "ReturnStmt", "inner": [{"kind": "CallExpr", "inner": [callee, argument]}]}
        ],
    }
    wrapper["inner"][-1] = body
    return document, wrapper, body


def test_forwarding_requires_exact_input_output_binding(tmp_path):
    document, wrapper, body = forwarding_ast(tmp_path)
    assert _forwarding(wrapper, body) == {
        "callee": "implementation",
        "signature": "long double (long double)",
    }
    implementation = deepcopy(wrapper)
    implementation["name"] = implementation["mangledName"] = "implementation"
    implementation["loc"]["line"] = 2
    implementation["inner"][-1] = {"kind": "CompoundStmt", "inner": []}
    document["inner"].append(implementation)
    entities = function_entities(document, tmp_path, "a" * 64)
    callee = next(item for item in entities.values() if item["symbol"] == "implementation")
    assert len(callee["forwarded_by"]) == 1
    implementation["type"]["qualType"] = "double (long double)"
    assert all(
        "forwarded_by" not in item
        for item in function_entities(document, tmp_path, "a" * 64).values()
    )
    for mutation in (
        lambda b: b["inner"].append({"kind": "NullStmt"}),
        lambda b: b["inner"][0].update(kind="DeclStmt"),
        lambda b: b["inner"][0].update(inner=[]),
        lambda b: b["inner"][0]["inner"][0].update(kind="BinaryOperator"),
        lambda b: b["inner"][0]["inner"][0].update(inner=[]),
        lambda b: b["inner"][0]["inner"][0]["inner"].pop(),
        lambda b: b["inner"][0]["inner"][0]["inner"][1].update(castKind="FloatingCast"),
        lambda b: b["inner"][0]["inner"][0]["inner"][1].update(inner=[]),
        lambda b: b["inner"][0]["inner"][0]["inner"][1]["inner"][0]["referencedDecl"].update(
            id="other"
        ),
    ):
        changed = deepcopy(body)
        mutation(changed)
        assert _forwarding(wrapper, changed) is None


def test_definition_digest_ignores_unrelated_source_bytes():
    node = {"range": {"begin": {"offset": 2}, "end": {"offset": 4, "tokLen": 1}}}
    assert definition_digest(node, b"abcdef") == definition_digest(node, b"abcdef unrelated")
    assert definition_digest({}, b"abcdef") is None
    assert definition_digest(node, b"ab") is None
    node["range"]["end"] = {"expansionLoc": {"offset": 4, "tokLen": 1}}
    assert definition_digest(node, b"abcdef")


def test_switch_paths_and_unclosed_large_dispatch(tmp_path):
    document, _ = ast(tmp_path)
    body = document["inner"][0]["inner"][-1]
    body["inner"] = [{"kind": "SwitchStmt", "inner": [{"kind": "CaseStmt"}] * 4}]
    entity = next(iter(function_entities(document, tmp_path, "x").values()))
    assert entity["dispatch"]["path_bound"] == 5
    body["inner"] = [{"kind": "IfStmt"}] * 21
    entity = next(iter(function_entities(document, tmp_path, "x").values()))
    assert not entity["dispatch"]["closed"]
    assert entity["dispatch"]["reason"] == "dispatch_set_too_large"
