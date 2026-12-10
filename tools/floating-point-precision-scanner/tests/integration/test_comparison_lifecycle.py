"""真实双端选择、跨文件、wrapper、缓存与共享制品故障验收。"""

import hashlib
import json
from copy import deepcopy
from pathlib import Path

import pytest

from floating_point_precision_scanner.application import Scanner
from floating_point_precision_scanner.comparison_corpus_runner import materialize
from floating_point_precision_scanner.comparison_protocol import COMPARISON_EXTENSION
from floating_point_precision_scanner.frontend import ClangFrontend
from floating_point_precision_scanner.ir_worker import IrWorker
from floating_point_precision_scanner.protocol import SchemaRegistry

CLANG = Path("/usr/lib/llvm-21/bin/clang-21")
WORKER = Path("/workspace/build/fp-ir-worker")


def scan(document):
    result = Scanner(ClangFrontend(CLANG), ir_worker=IrWorker(WORKER)).scan(document)
    assert not SchemaRegistry().validate("result", result)
    return result


@pytest.mark.integration
def test_macro_guarded_intrinsic_does_not_emit_architecture_finding(tmp_path):
    source = """
#if defined(__x86_64__)
#include <immintrin.h>
float calculation(float a, float b) {
    return _mm_cvtss_f32(_mm_add_ss(_mm_set_ss(a), _mm_set_ss(b)));
}
#elif defined(__riscv)
float calculation(float a, float b) { return a+b; }
#endif
"""
    document = materialize(
        {"case_id": "safe-intrinsic", "rule": "numerical-accuracy-regression", "source": source},
        tmp_path,
        CLANG,
    )
    document.pop("rules")
    result = scan(document)
    assert not result["findings"]
    assert result["extensions"][COMPARISON_EXTENSION]["responsibility"] == {
        "architecture-specific-fp-api": "KBscanner"
    }
    assert result["scan"]["status"] == "partial"


@pytest.mark.integration
def test_common_wrapper_proves_parameter_output_boundary(tmp_path):
    source = """
#if defined(__x86_64__)
static double kernel_x(double x) { return (float)x; }
#define ACTIVE kernel_x
#else
static double kernel_r(double x) { return x; }
#define ACTIVE kernel_r
#endif
double interface_value(double x) { return ACTIVE(x); }
"""
    document = materialize(
        {"case_id": "wrapper", "rule": "numerical-accuracy-regression", "source": source},
        tmp_path,
        CLANG,
    )
    result = scan(document)
    extension = result["extensions"][COMPARISON_EXTENSION]
    assert any(pair["basis"] == "verified_forwarding_boundary" for pair in extension["pairs"])
    assert extension["coverage"]["verified"] == 2
    assert not result["findings"] and result["scan"]["status"] == "partial"


@pytest.mark.integration
def test_cpp_template_alias_header_and_same_file_build_uses(tmp_path):
    document = materialize(
        {
            "case_id": "template",
            "rule": "mixed-precision-conversion",
            "standard": "c++20",
            "source": '#include "cast.hpp"\nfloat f(double x) { return narrow(x); }\n',
        },
        tmp_path,
        CLANG,
    )
    for endpoint in document["endpoints"].values():
        (Path(endpoint["project_root"]) / "cast.hpp").write_text(
            "typedef float Scalar; template<class T> Scalar narrow(T x) "
            "{ return static_cast<Scalar>(x); }\n"
        )
        units = endpoint["configurations"][0]["input"]["translation_units"]
        another = deepcopy(units[0])
        another["arguments"].insert(1, "-DSECOND_USE=1")
        units.append(another)
    result = scan(document)
    assert not result["findings"]
    assert result["extensions"][COMPARISON_EXTENSION]["coverage"]["ambiguous"] >= 4


@pytest.mark.integration
def test_header_changes_only_invalidate_the_affected_endpoint(tmp_path):
    document = materialize(
        {
            "case_id": "cache",
            "rule": "mixed-precision-conversion",
            "source": '#include "type.h"\n'
            "void f(double x) { volatile OUTPUT y=(OUTPUT)x; (void)y; }\n",
        },
        tmp_path,
        CLANG,
    )
    document["cache"] = {"mode": "read-write", "root": ".cache"}
    for endpoint in document["endpoints"].values():
        (Path(endpoint["project_root"]) / "type.h").write_text("#define OUTPUT float\n")
    cold, hot = scan(document), scan(document)
    assert cold["scan"]["semanticDigest"] == hot["scan"]["semanticDigest"]
    assert not hot["findings"]
    (tmp_path / "target/type.h").write_text("#define OUTPUT long double\n")
    changed = scan(document)
    assert changed["findings"]

    def identities(result):
        return {
            item["role"]: item["identity"]
            for item in result["extensions"][COMPARISON_EXTENSION]["configurations"]
        }

    assert identities(cold)["source"] == identities(changed)["source"]
    assert identities(cold)["target"] != identities(changed)["target"]


@pytest.mark.integration
@pytest.mark.parametrize(
    "fault", ["source-as-target", "source-preserving", "unknown-manifest", "partial-artifact"]
)
def test_role_and_capability_failures_keep_ast_denominator(tmp_path, fault):
    document = materialize(
        {
            "case_id": "artifacts",
            "rule": "fma-contraction",
            "bitcode": True,
            "source": "double f(double a,double b,double c) { return a*b+c; }\n",
        },
        tmp_path,
        CLANG,
    )
    source = document["endpoints"]["source"]["configurations"][0]
    target = document["endpoints"]["target"]["configurations"][0]
    if fault == "source-as-target":
        target["bitcode_artifact_set"] = deepcopy(source["bitcode_artifact_set"])
    else:
        descriptor = target["bitcode_artifact_set"]
        path = Path(descriptor["artifact_root"]) / descriptor["manifest"]
        manifest = json.loads(path.read_text())
        if fault == "source-preserving":
            manifest["members"][0]["profile"] = "source-preserving"
            descriptor["required_profiles"] = ["source-preserving"]
        elif fault == "unknown-manifest":
            manifest["schema_version"] = "99.0"
        else:
            member = manifest["members"][0]
            (Path(descriptor["artifact_root"]) / member["path"]).write_bytes(b"invalid bitcode")
        path.write_text(json.dumps(manifest))
        descriptor["manifest_sha256"] = hashlib.sha256(path.read_bytes()).hexdigest()
    result = scan(document)
    extension = result["extensions"][COMPARISON_EXTENSION]
    assert (
        extension["coverage"]["sourceCandidates"] == extension["coverage"]["targetCandidates"] == 1
    )
    assert not result["findings"] and result["scan"]["status"] == "partial"
    assert all(pair["conclusion"] == "insufficient_evidence" for pair in extension["pairs"])
