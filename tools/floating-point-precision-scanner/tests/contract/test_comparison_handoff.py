"""后端交接输入合同独立于当前后端工作区实现。"""

import json
from pathlib import Path

import pytest

from floating_point_precision_scanner.comparison_protocol import parse_comparison_request
from floating_point_precision_scanner.protocol import SchemaRegistry, parse_request

FIXTURES = Path(__file__).parents[1] / "fixtures" / "comparison" / "handoff"


@pytest.mark.parametrize(
    "name", ["complete", "missing-target", "partial-target", "retry", "legacy"]
)
def test_handoff_contract(name):
    document = json.loads((FIXTURES / f"{name}.json").read_text())
    parser = parse_request if name == "legacy" else parse_comparison_request
    request, errors = parser(document, SchemaRegistry())
    assert request is not None and not errors


def test_retry_retains_immutable_input_snapshot():
    original = json.loads((FIXTURES / "complete.json").read_text())
    retried = json.loads((FIXTURES / "retry.json").read_text())
    assert original.pop("request_id") != retried.pop("request_id")
    assert original == retried


def test_current_legacy_input_cannot_silently_become_dual_mode():
    legacy = json.loads((FIXTURES / "legacy.json").read_text())
    legacy["schema_version"] = "2.0"
    legacy["analysis_mode"] = "cross_architecture"
    assert parse_comparison_request(legacy, SchemaRegistry())[0] is None
