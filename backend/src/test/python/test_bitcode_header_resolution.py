"""Clang 资源、搜索计划、隔离缓存与诊断单元，不依赖安装真实编译器。"""
import os
import sys
import subprocess
from pathlib import Path

import pytest

from test_produce_bitcode import MODULE as m


@pytest.fixture(autouse=True)
def caches():
    for cache in (m.RESOURCE_CACHE, m.HEADER_PLAN_CACHE, m.IMPLICIT_INCLUDE_CACHE, m.SENSITIVE_VALUES):
        cache.clear()
    yield
    for cache in (m.RESOURCE_CACHE, m.HEADER_PLAN_CACHE, m.IMPLICIT_INCLUDE_CACHE, m.SENSITIVE_VALUES):
        cache.clear()


@pytest.fixture
def resource(tmp_path, monkeypatch):
    compiler = tmp_path / "llvm/bin/clang"
    compiler.parent.mkdir(parents=True)
    compiler.write_text("compiler")
    headers = tmp_path / "llvm/lib/clang/21/include"
    headers.mkdir(parents=True)
    for name in m.RESOURCE_HEADERS:
        (headers / name).write_text(name)
    monkeypatch.setattr(m, "bounded_probe", lambda *args: (0, str(headers.parent), ""))
    return compiler, headers.parent


def test_bounded_process_capture_exit_and_overflow(tmp_path):
    code, out, err = m.bounded_probe([sys.executable, "-c", "import sys; print('out'); print('err', file=sys.stderr); sys.exit(2)"], tmp_path, "PROBE")
    assert (code, out.strip(), err.strip()) == (2, "out", "err")
    with pytest.raises(ValueError, match="output limit"):
        m.bounded_probe([sys.executable, "-c", "print('x'*100000)"], tmp_path, "PROBE", limit=20)
    with pytest.raises(ValueError, match="timed out"):
        m.bounded_probe([sys.executable, "-c", "import time; time.sleep(5)"], tmp_path, "PROBE", timeout=.01)
    with pytest.raises(ValueError, match="unavailable"):
        m.bounded_probe([str(tmp_path / "missing")], tmp_path, "PROBE")
    with pytest.raises(subprocess.TimeoutExpired):
        m.bounded_probe([sys.executable, "-c", "import time; time.sleep(5)"], tmp_path, "TU", timeout=.01, timeout_is_tu=True)
    # Driver 已退出但子进程仍持有管道，不能无限 join。
    code, _, _ = m.bounded_probe([sys.executable, "-c", "import subprocess; subprocess.Popen(['sleep','20'])"], tmp_path, "PROBE")
    assert code == 0


def test_resource_identity_cache_and_content(resource, tmp_path):
    compiler, directory = resource
    first = m.clang_resource(str(compiler), tmp_path)
    assert first[0] == directory and len(first[1]) == 64
    (directory / "include/indirect.h").write_text("new content")
    assert m.clang_resource(str(compiler), tmp_path) == first
    m.RESOURCE_CACHE.clear()
    assert m.clang_resource(str(compiler), tmp_path)[1] != first[1]


@pytest.mark.parametrize("reply", [(1, "", "error"), (0, "", ""), (0, "relative", ""), (0, "/one\n/two", "")])
def test_resource_probe_rejects_invalid_output(resource, monkeypatch, tmp_path, reply):
    monkeypatch.setattr(m, "bounded_probe", lambda *args: reply)
    with pytest.raises(ValueError, match="CLANG_RESOURCE_PROBE_FAILED"):
        m.clang_resource(str(resource[0]), tmp_path)


@pytest.mark.parametrize("mode", ["missing", "outside", "symlink", "unreadable", "io"])
def test_resource_boundary_and_missing_headers(resource, monkeypatch, tmp_path, mode):
    compiler, directory = resource
    path = directory / "include/stddef.h"
    if mode == "outside":
        monkeypatch.setattr(m, "bounded_probe", lambda *args: (0, str(tmp_path), ""))
    elif mode == "unreadable":
        monkeypatch.setattr(m.os, "access", lambda *args: False)
    elif mode == "io":
        monkeypatch.setattr(m, "file_digest", lambda *args: (_ for _ in ()).throw(OSError()))
    else:
        path.unlink()
        if mode == "symlink":
            outside = tmp_path / "outside.h"
            outside.write_text("external")
            path.symlink_to(outside)
    with pytest.raises(ValueError, match="CLANG_RESOURCE_INVALID"):
        m.clang_resource(str(compiler), tmp_path)


def test_resource_indirect_symlink_rejected(resource, tmp_path):
    outside = tmp_path / "other"
    outside.write_text("other")
    (resource[1] / "include/indirect.h").symlink_to(outside)
    with pytest.raises(ValueError, match="CLANG_RESOURCE_INVALID"):
        m.clang_resource(str(resource[0]), tmp_path)


def test_search_options_preserve_order_and_last_value():
    args = ["-DSECRET=opaque", "-I", "one", "-isystemtwo", "--sysroot=/a", "-isysroot", "/b", "-m32", "-mabi=lp64", "-stdlib=libc++", "-resource-dir", "/r", "-nostdinc", "-nobuiltininc", "-x", "c++", "-std=c++20", "object.a"]
    assert m.search_options(args) == args[1:-1]
    assert m.option_value(args, ("--sysroot", "-isysroot")) == "/b"
    assert m.option_value(args, ("--target",)) is None
    with pytest.raises(ValueError, match="missing option value"):
        m.search_options(["-I"])


def test_search_cache_context_and_environment(tmp_path, monkeypatch):
    calls = []
    def run(cmd, *args):
        calls.append(cmd)
        return 0, "", f"#include <...> search starts here:\n{tmp_path}\nEnd of search list."
    monkeypatch.setattr(m, "bounded_probe", run)
    for options in (["--sysroot=/a"], ["--sysroot=/a"], ["--sysroot=/b"]):
        assert m.include_search("gcc", "c", tmp_path, options) == [str(tmp_path)]
    assert len(calls) == 2
    monkeypatch.setenv("CPATH", "changed")
    m.include_search("gcc", "c", tmp_path, ["--sysroot=/a"])
    m.include_search("gcc", "c", tmp_path / "different", ["--sysroot=/a"])
    assert len(calls) == 4


@pytest.mark.parametrize("reply", [(1, "", "error: bad option"), (0, "", "malformed")])
def test_search_failure_not_cached(tmp_path, monkeypatch, reply):
    monkeypatch.setattr(m, "bounded_probe", lambda *args: reply)
    with pytest.raises(ValueError, match="HEADER_SEARCH_PROBE_FAILED"):
        m.include_search("gcc", "c", tmp_path, [])
    assert not m.IMPLICIT_INCLUDE_CACHE


def test_private_directories_use_compiler_report_not_substring(tmp_path, monkeypatch):
    path = tmp_path / "vendor-internals"
    path.mkdir()
    monkeypatch.setattr(m, "bounded_probe", lambda cmd, *args: (0, str(path) if cmd[-1].endswith("=include") else "include-fixed", ""))
    assert m.gcc_private_directories("gcc", tmp_path, []) == [str(path)]
    monkeypatch.setattr(m, "bounded_probe", lambda *args: (1, "bad", ""))
    with pytest.raises(ValueError, match="HEADER_SEARCH_PROBE_FAILED"):
        m.gcc_private_directories("gcc", tmp_path, [])


@pytest.fixture
def plan(resource, monkeypatch, tmp_path):
    compiler, res = resource
    private = str(tmp_path / "gcc-private")
    fallback = str(tmp_path / "libstdc++")
    monkeypatch.setattr(m, "gcc_private_directories", lambda *args: [private])
    calls = []
    def search(cc, lang, cwd, options):
        calls.append((cc, lang, cwd, options))
        return [str(res / "include")] if cc == str(compiler) else [private, fallback]
    monkeypatch.setattr(m, "include_search", search)
    return compiler, res, private, fallback, calls


def test_plan_removes_only_implicit_private_and_keeps_identity(plan, tmp_path):
    clang, res, private, fallback, calls = plan
    result = m.header_plan("gcc", str(clang), "c++", tmp_path, ["-I", "project", "-mavx2"], tmp_path)
    assert result[0] == ["-idirafter", fallback] and result[2] == [private]
    assert m.header_plan("gcc", str(clang), "c++", tmp_path, ["-I", "project", "-mavx2"], tmp_path) == result
    assert len(calls) == 4
    changed = m.header_plan("gcc", str(clang), "c++", tmp_path, ["-mavx2", "-I", "project"], tmp_path)
    assert changed[1] != result[1]


@pytest.mark.parametrize("flags", [["-nostdinc"], ["-stdlib=libc++"], ["--target=x86_64-linux"], ["--gcc-toolchain=/chosen"]])
def test_no_default_fallback_when_driver_selection_or_disabled(plan, tmp_path, flags):
    result = m.header_plan("gcc", str(plan[0]), "c++", tmp_path, flags, tmp_path)
    assert result[0] == []
    assert len(plan[-1]) == 2


@pytest.mark.parametrize("joined", [True, False])
def test_matching_resource_not_passed_to_gcc(plan, tmp_path, joined):
    clang, res, *_ = plan
    flags = ["-resource-dir=" + str(res)] if joined else ["-resource-dir", str(res)]
    m.header_plan("gcc", str(clang), "c++", tmp_path, [*flags, "-nobuiltininc", "-nostdinc++"], tmp_path)
    gcc_options = next(call[3] for call in plan[-1] if call[0] == "gcc")
    assert gcc_options == ["-nostdinc++"]
    m.header_plan("gcc", str(clang), "c++", tmp_path,
                  ["-resource-dir", "/old", "-resource-dir", str(res)], tmp_path)
    assert all("-resource-dir" not in call[3] for call in plan[-1] if call[0] == "gcc")
    with pytest.raises(ValueError, match="HEADER_SEARCH_CONFLICT"):
        m.header_plan("gcc", str(clang), "c++", tmp_path, ["-resource-dir", "/other"], tmp_path)


def test_clang_original_uses_own_search(plan, tmp_path):
    assert m.header_plan("clang", str(plan[0]), "c", tmp_path, [], tmp_path)[0] == []


def test_original_cxx_library_precedes_another_clang_default(plan, tmp_path, monkeypatch):
    clang, resource, private, library, _ = plan
    def paths(cc, lang, cwd, options):
        if cc == str(clang):
            return [str(resource / "include"), "/newer-library"]
        return [private, library] if lang == "c++" else [private]
    monkeypatch.setattr(m, "include_search", paths)
    assert m.header_plan("gcc", str(clang), "c++", tmp_path, [], tmp_path)[0] == ["-isystem", library]


def test_trace_checks_actual_selection_and_preserves_wrapper(tmp_path, monkeypatch):
    private = tmp_path / "gcc/include"
    monkeypatch.setattr(m, "bounded_probe", lambda *args: (0, "", f". {tmp_path}/project/immintrin.h\n.. {tmp_path}/llvm/immintrin.h"))
    m.validate_header_trace(["clang"], tmp_path, tmp_path / "a.cc", [str(private)], tmp_path)
    monkeypatch.setattr(m, "bounded_probe", lambda *args: (1, "", f".. {private}/immintrin.h\nerror: builtin"))
    with pytest.raises(ValueError, match="HEADER_SEARCH_CONFLICT"):
        m.validate_header_trace(["clang"], tmp_path, tmp_path / "a.cc", [str(private)], tmp_path)
    monkeypatch.setattr(m, "bounded_probe", lambda *args: (1, "", "error: project header missing"))
    with pytest.raises(ValueError, match="TRANSLATION_UNIT_FAILED"):
        m.validate_header_trace(["clang"], tmp_path, tmp_path / "a.cc", [str(private)], tmp_path)


def test_diagnostics_redact_keep_first_error_and_bilingual(tmp_path, monkeypatch):
    monkeypatch.setenv("API_KEY", "canary-env-secret")
    m.SENSITIVE_VALUES.add("canary-macro-value")
    raw = "/home/private/a.cpp:3: error: token=other-value canary-env-secret canary-macro-value\n 3 | source secret\n" + "noise\n" * 30
    value = m.sanitize(raw, tmp_path)
    assert all(secret not in value for secret in ("/home/private", "canary", "other-value", "source secret"))
    assert "error:" in value and "truncated" in value
    for code in ("CLANG_RESOURCE_PROBE_FAILED", "CLANG_RESOURCE_INVALID", "HEADER_SEARCH_PROBE_FAILED", "HEADER_SEARCH_CONFLICT"):
        error = m.diagnostic(code, "safe")
        assert error["detail"] != error["detail_en"] and error["suggestion"] != error["suggestion_en"]


def test_normalization_failure_keeps_tu_context_and_secret(tmp_path, monkeypatch):
    (tmp_path / "a.c").write_text("int value;")
    monkeypatch.setattr(m, "header_plan", lambda *args: (_ for _ in ()).throw(ValueError("CLANG_RESOURCE_INVALID")))
    monkeypatch.setattr(m, "compiler_info", lambda *args: {"family": "gcc"})
    with pytest.raises(ValueError) as failure:
        m.normalized_entry({"file": "a.c", "arguments": ["gcc", "-DMACRO=canary-private", "a.c"]}, tmp_path, tmp_path / "a.bc", "clang", "clang++")
    assert failure.value.compile_context[0] == tmp_path / "a.c"
    assert "canary-private" not in m.sanitize("error: canary-private", tmp_path)


def test_explicit_language_identity_overrides_suffix(tmp_path, monkeypatch):
    (tmp_path / "a.c").write_text("int value;")
    monkeypatch.setattr(m, "header_plan", lambda *args: ([], "a" * 64, []))
    monkeypatch.setattr(m, "compiler_info", lambda *args: {"family": "gcc"})
    for selected, expected in (("c++", "c++"), ("none", "c")):
        entry = {"file": "a.c", "arguments": ["gcc", "-x", selected, "a.c"]}
        result = m.normalized_entry(entry, tmp_path, tmp_path / "a.bc", "clang", "clang++")
        assert result[3] == result[4]["language"] == expected
    with pytest.raises(ValueError, match="UNSUPPORTED_LANGUAGE"):
        m.normalized_entry({"file": "a.c", "arguments": ["gcc", "-x", "assembler", "a.c"]}, tmp_path, tmp_path / "a.bc", "clang", "clang++")
