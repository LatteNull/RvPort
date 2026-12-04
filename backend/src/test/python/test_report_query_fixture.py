import importlib.util
import json
from pathlib import Path
import pytest

spec = importlib.util.spec_from_file_location("report_query_fixture", Path(__file__).parents[1] / "fixtures/report_query_fixture.py")
fixture = importlib.util.module_from_spec(spec)
spec.loader.exec_module(fixture)


def test_large_snapshot_unique_identity_and_public_body():
    for size in (38_000_000, 53_000_000):
        data = fixture.fixture(size)
        manifest = data["manifest"]
        assert len(manifest["items"]) == len({item["id"] for item in manifest["items"]}) == 800
        assert len(manifest["source"]["files"]) == 100
        assert len(json.dumps(manifest, ensure_ascii=False).encode()) >= size
        assert data["report"] == fixture.identity(str(size) + "/report")
        assert {item["decision"]["state"] for item in manifest["items"]} == {"TO_FIX", "PENDING_REVIEW", "EXCLUDED"}
        assert all(item["id"] in manifest["displayEvidence"]["items"] for item in manifest["items"])


def test_sql_quotes_and_relationships():
    data = fixture.fixture(1000, 20)
    script = fixture.sql(data)
    assert script.startswith("BEGIN;") and script.endswith("COMMIT;")
    assert script.count("insert into report_review_items(") == 20
    assert script.count("insert into report_file_contexts(") == 100
    assert data["report"] in script and "'EVALUATION'" in script
    assert fixture.literal("a'b\\c") == "'a''b\\c'"
    assert fixture.literal(None) == "NULL"
    assert fixture.literal(3) == "3"
    assert fixture.literal(["x"]) == "'[\"x\"]'"
    for size, count in ((0, 1), (1, 0)):
        with pytest.raises(ValueError):
            fixture.fixture(size, count)


def test_contract_fixture_matches_generated_identity_and_no_store():
    contract = json.loads((Path(__file__).parents[1] / "fixtures/report_query_contract.json").read_text())
    assert contract["reportId"] == fixture.identity("38000000/report")
    assert contract["headers"] == {"Cache-Control": "no-store"}
    assert len(contract["cases"]) == 7
    assert all(case["path"].startswith("/api/reports/{reportId}/") for case in contract["cases"])
