"""双端编排单元测试，前端仅在边界注入 AST。"""

from copy import deepcopy

from tests.helpers import RISCV, X86
from tests.unit.test_comparison_protocol import request_document

from floating_point_precision_scanner.application import Scanner
from floating_point_precision_scanner.comparison_protocol import COMPARISON_EXTENSION
from floating_point_precision_scanner.protocol import SchemaRegistry


class Frontend:
    def verify(self):
        pass

    def ast(self, context):
        path = str(context.absolute_file)
        location = {"file": path, "line": 1, "col": 1}
        return {
            "kind": "TranslationUnitDecl",
            "inner": [
                {
                    "kind": "FunctionDecl",
                    "name": "f",
                    "mangledName": "f",
                    "loc": location,
                    "type": {"qualType": "long double (long double)"},
                    "inner": [
                        {
                            "kind": "ParmVarDecl",
                            "name": "x",
                            "loc": {**location, "col": 20},
                            "type": {"qualType": "long double"},
                        },
                        {
                            "kind": "CompoundStmt",
                            "inner": [
                                {
                                    "kind": "ReturnStmt",
                                    "inner": [
                                        {
                                            "kind": "DeclRefExpr",
                                            "type": {"qualType": "long double"},
                                            "loc": {**location, "col": 39},
                                        },
                                    ],
                                }
                            ],
                        },
                    ],
                }
            ],
        }


def dual_request(tmp_path):
    document = request_document()
    (tmp_path / "a.c").write_text("long double f(long double x) { return x; }\n")
    for role, profile in (("source", X86), ("target", RISCV)):
        endpoint = document["endpoints"][role]
        endpoint["project_root"] = str(tmp_path)
        config = endpoint["configurations"][0]
        config["profile"] = profile
        unit = config["input"]["translation_units"][0]
        unit["directory"] = str(tmp_path)
        unit["arguments"] = ["clang", "--target=" + config["compiler"]["target"], "a.c"]
    document["rules"] = {"enabled": ["long-double-abi"]}
    return document


def test_dual_real_profile_precision_and_distinct_roles(tmp_path):
    document = dual_request(tmp_path)
    scanner = Scanner(Frontend())
    assert not scanner.validate_request(document)
    result = scanner.scan(document)
    errors = SchemaRegistry().validate("result", result)
    assert not errors, [item.to_dict() for item in errors]
    assert result["scan"]["status"] == "complete"
    assert len(result["findings"]) == 2
    extension = result["extensions"][COMPARISON_EXTENSION]
    assert extension["coverage"]["verified"] == 2
    assert {item["conclusion"] for item in extension["pairs"]} == {"semantic_difference"}
    for item in result["findings"]:
        assert item["conclusion"]["affectedCount"] == 1
        assert len(item["occurrences"]) == 2
        assert [occurrence["configuration"] for occurrence in item["occurrences"]] == [
            "target:default",
            "source:default",
        ]


def test_explicit_target_missing_retains_unknown_denominator(tmp_path):
    document = dual_request(tmp_path)
    document["endpoints"]["target"] = {
        "role": "target",
        "availability": "missing",
        "reason": "未构建",
    }
    document["configuration_pairs"][0]["target"] = None
    result = Scanner(Frontend()).scan(document)
    assert result["scan"]["status"] == "partial" and not result["findings"]
    assert result["extensions"][COMPARISON_EXTENSION]["coverage"]["unpaired"] == 2
    assert not SchemaRegistry().validate("result", result)


def test_facts_only_and_unsupported_api_rule(tmp_path):
    document = dual_request(tmp_path)
    document["rules"]["enabled"] = []
    result = Scanner(Frontend()).scan(document)
    assert result["scan"]["analysisScope"] == "factsOnly"
    assert result["scan"]["status"] == "complete" and not result["findings"]
    document["rules"]["enabled"] = ["architecture-specific-fp-api"]
    result = Scanner(Frontend()).scan(document)
    assert result["scan"]["status"] == "invalid_request"


def test_comparison_result_rejects_dangling_identity(tmp_path):
    result = Scanner(Frontend()).scan(dual_request(tmp_path))
    changed = deepcopy(result)
    changed["extensions"][COMPARISON_EXTENSION]["pairs"][0]["source"] = "missing"
    assert "dangling-comparison-candidate" in {
        item.diagnostic_code for item in SchemaRegistry().validate("result", changed)
    }
