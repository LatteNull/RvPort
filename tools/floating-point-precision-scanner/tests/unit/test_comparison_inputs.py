"""编译身份、预处理依赖和端点错误恢复，不启动外部编译器。"""

import hashlib
from types import SimpleNamespace

import pytest
from tests.helpers import QueueRunner
from tests.unit.test_comparison_application import dual_request

from floating_point_precision_scanner.budget import BudgetCoordinator
from floating_point_precision_scanner.comparison_inputs import (
    collect_endpoint,
    endpoint_plan,
    preprocessing_identity,
)
from floating_point_precision_scanner.comparison_protocol import parse_comparison_request
from floating_point_precision_scanner.frontend import ClangFrontend, FrontendFailure, ProcessResult
from floating_point_precision_scanner.profiles import ProfileRegistry
from floating_point_precision_scanner.protocol import SchemaRegistry


def parsed(document):
    request, errors = parse_comparison_request(document, SchemaRegistry())
    assert request and not errors
    return request


@pytest.mark.parametrize(
    "mutation,code",
    [
        (lambda c: c.update(profile="unknown@1.0"), "unknown_endpoint_profile"),
        (
            lambda c: c["compiler"].update(target="x86_64-pc-windows-msvc"),
            "profile_context_conflict",
        ),
        (
            lambda c: c["input"]["translation_units"][0].update(arguments=["clang", "a.c"]),
            "compile_target_must_match_endpoint",
        ),
        (
            lambda c: c["input"]["translation_units"][0]["arguments"].insert(1, "-mabi=bad"),
            "profile_context_conflict",
        ),
        (
            lambda c: c["compiler"].update(sysroot="/sysroot", sysroot_digest="a" * 64),
            "compile_sysroot_must_match_endpoint",
        ),
        (
            lambda c: c["input"].update(
                translation_units=[
                    {
                        "file": "a.txt",
                        "directory": ".",
                        "arguments": ["clang", "@missing.rsp", "a.txt"],
                    }
                ]
            ),
            "endpoint_compilation_plan_empty",
        ),
        (
            lambda c: c.update(input={"compile_commands": "absent.json"}),
            "invalid_compilation_database",
        ),
    ],
)
def test_invalid_endpoint_configuration(tmp_path, mutation, code):
    document = dual_request(tmp_path)
    mutation(document["endpoints"]["source"]["configurations"][0])
    _, errors = endpoint_plan(
        parsed(document), "source", "default", SchemaRegistry(), ProfileRegistry()
    )
    assert code in {item.diagnostic_code for item in errors}


def test_legacy_cache_validation_and_sysroot_binding(tmp_path):
    document = dual_request(tmp_path)
    document["cache"] = {"mode": "read-write"}
    assert endpoint_plan(
        parsed(document), "source", "default", SchemaRegistry(), ProfileRegistry()
    )[1]
    document.pop("cache")
    config = document["endpoints"]["source"]["configurations"][0]
    config["compiler"].update(sysroot="/sysroot", sysroot_digest="a" * 64)
    for flags in (["--sysroot=/sysroot"], ["--sysroot", "/sysroot"]):
        config["input"]["translation_units"][0]["arguments"] = [
            "clang",
            "--target=x86_64-unknown-linux-gnu",
            *flags,
            "a.c",
        ]
        assert not endpoint_plan(
            parsed(document), "source", "default", SchemaRegistry(), ProfileRegistry()
        )[1]


def test_preprocessor_records_actual_macro_order_and_movable_root(tmp_path):
    request = parsed(dual_request(tmp_path))
    plan, errors = endpoint_plan(request, "source", "default", SchemaRegistry(), ProfileRegistry())
    assert plan and not errors
    runner = QueueRunner(
        ProcessResult(
            0, f'# 1 "{tmp_path}/a.c"\n#define X 1\n#define X 2\n#define OLD 0\n#undef OLD\n', ""
        )
    )
    frontend = ClangFrontend(tmp_path / "clang", runner=runner)
    result = preprocessing_identity(
        frontend,
        plan,
        tmp_path,
        BudgetCoordinator({"wall_seconds": 10, "cpu_seconds": 10, "max_memory_bytes": 2**30}),
    )
    assert result[plan.contexts[0].context_id]["macros"] == {"X": "2"}
    assert "-E" in runner.calls[0] and "-dD" in runner.calls[0]


@pytest.mark.parametrize(
    "response",
    [ProcessResult(1, "", "failure"), ProcessResult(0, "truncated", "", stdout_truncated=True)],
)
def test_preprocessor_failure_does_not_create_identity(tmp_path, response):
    plan, errors = endpoint_plan(
        parsed(dual_request(tmp_path)), "source", "default", SchemaRegistry(), ProfileRegistry()
    )
    assert plan and not errors
    with pytest.raises(FrontendFailure, match="preprocessing_identity_unavailable"):
        preprocessing_identity(
            ClangFrontend(tmp_path / "clang", runner=QueueRunner(response)),
            plan,
            tmp_path,
            BudgetCoordinator({}),
        )


def collecting_scanner(tmp_path, macro_text):
    executable = tmp_path / "clang"
    executable.write_bytes(b"locked compiler fixture")
    runner = QueueRunner(
        ProcessResult(0, "clang version 21.1.8", ""), ProcessResult(0, macro_text, "")
    )

    def collect(document, **kwargs):
        assert kwargs["shared_budget"]
        assert kwargs["cache_identity"]["preprocessing"]
        kwargs["capture"]["facts"] = [{"context_id": "captured"}]
        return {"scan": {"status": "complete"}}

    return SimpleNamespace(
        frontend=ClangFrontend(executable, runner=runner),
        schemas=SchemaRegistry(),
        profiles=ProfileRegistry(),
        _scan_single=collect,
    )


def macros(role="source"):
    return "#define __FLT_MANT_DIG__ 24\n#define __DBL_MANT_DIG__ 53\n" + (
        "#define __LDBL_MANT_DIG__ 64\n#define __x86_64__ 1\n"
        if role == "source"
        else "#define __LDBL_MANT_DIG__ 113\n#define __riscv 1\n"
    )


@pytest.mark.parametrize("role", ["source", "target"])
def test_collect_binds_role_revision_compiler_and_preprocessing(tmp_path, role):
    document = dual_request(tmp_path)
    scanner = collecting_scanner(tmp_path, macros(role))
    document["endpoints"][role]["configurations"][0]["compiler"]["toolchain_digest"] = (
        hashlib.sha256(scanner.frontend.executable.read_bytes()).hexdigest()
    )
    snapshot = collect_endpoint(scanner, parsed(document), role, "default", BudgetCoordinator({}))
    assert snapshot["status"] == "complete" and snapshot["facts"] == [{"context_id": "captured"}]
    assert len(snapshot["identity"]) == 64 and snapshot["preprocessing"]


@pytest.mark.parametrize("failure", ["unavailable", "mismatch", "type", "architecture", "plan"])
def test_collect_rejects_unverifiable_identity(tmp_path, failure):
    document = dual_request(tmp_path)
    text = macros()
    if failure == "type":
        text = text.replace("__LDBL_MANT_DIG__ 64", "__LDBL_MANT_DIG__ 53")
    if failure == "architecture":
        text = text.replace("__x86_64__ 1", "__other__ 1")
    scanner = collecting_scanner(tmp_path, text)
    config = document["endpoints"]["source"]["configurations"][0]
    config["compiler"]["toolchain_digest"] = hashlib.sha256(
        scanner.frontend.executable.read_bytes()
    ).hexdigest()
    if failure == "unavailable":
        scanner.frontend.executable.unlink()
    if failure == "mismatch":
        config["compiler"]["toolchain_digest"] = "b" * 64
    if failure == "plan":
        config["input"] = {"compile_commands": "missing.json"}
    snapshot = collect_endpoint(
        scanner, parsed(document), "source", "default", BudgetCoordinator({})
    )
    assert snapshot["status"] == "failed" and snapshot["diagnostics"] and not snapshot["facts"]


def test_invalid_shared_manifest_preserves_independent_ast(tmp_path):
    from tests.unit.test_comparison_application import Frontend

    from floating_point_precision_scanner.application import Scanner
    from floating_point_precision_scanner.result_v2 import EXTENSION_ARTIFACTS

    document = dual_request(tmp_path)
    config = document["endpoints"]["target"]["configurations"][0]
    config["bitcode_artifact_set"] = {
        "artifact_root": str(tmp_path),
        "manifest": "absent.json",
        "manifest_sha256": "a" * 64,
        "required_profiles": ["build-faithful"],
        "source_mapping": "best-effort",
    }
    snapshot = collect_endpoint(
        Scanner(Frontend()), parsed(document), "target", "default", BudgetCoordinator({})
    )
    assert snapshot["facts"] and snapshot["status"] == "partial"
    assert snapshot["diagnostics"]
    assert snapshot["result"]["extensions"][EXTENSION_ARTIFACTS]["irAnalysis"]["status"] == "failed"
