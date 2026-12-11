"""CMake 探测筛选：只认构建元数据与标准布局，保留未知及项目同名文件。"""
import json
from pathlib import Path

import pytest

from test_produce_bitcode import MODULE as m
from test_produce_bitcode_pipeline import pipeline  # noqa: F401


def fixture(root, language="CXX", abi=False, legacy=False):
    build = root / "build"
    cmake = root.parent / "installed-cmake"
    cmake.mkdir(exist_ok=True)
    suffix = "cpp" if language == "CXX" else "c"
    cache = build / "CMakeCache.txt"
    if abi:
        directory = build / "CMakeFiles" / ("CMakeTmp" if legacy else "CMakeScratch/TryCompile-abc_123")
        source = cmake / "Modules" / f"CMake{language}CompilerABI.{suffix}"
    else:
        directory = build / f"CMakeFiles/3.27.9/CompilerId{language}"
        source = directory / f"CMake{language}CompilerId.{suffix}"
    directory.mkdir(parents=True, exist_ok=True)
    source.parent.mkdir(parents=True, exist_ok=True)
    source.write_text("int main(void) { return 0; }")
    cache.write_text(f"CMAKE_HOME_DIRECTORY:INTERNAL={root}\nCMAKE_ROOT:INTERNAL={cmake}\n")
    return {"file": str(source), "directory": str(directory), "arguments": ["gcc", "-c", str(source)]}, cache


@pytest.mark.parametrize("language", ["C", "CXX"])
@pytest.mark.parametrize("abi,legacy", [(False, False), (True, False), (True, True)])
def test_verified_probe_layouts(tmp_path, language, abi, legacy):
    root = tmp_path / "source"
    root.mkdir()
    entry, _ = fixture(root, language, abi, legacy)
    assert m.cmake_probe_kind(entry, root) == ("CMAKE_COMPILER_ABI" if abi else "CMAKE_COMPILER_ID")
    if not abi:
        entry["file"] = Path(entry["file"]).name
        entry["directory"] = str(Path(entry["directory"]).relative_to(root))
        assert m.cmake_probe_kind(entry, root) == "CMAKE_COMPILER_ID"


@pytest.mark.parametrize("mutation", ["missing_cache", "large_cache", "no_home", "foreign_home", "missing_home",
                                     "missing_source", "wrong_directory", "source_symlink", "cache_symlink",
                                     "wrong_version", "suffix_mismatch", "ordinary_project_file"])
def test_unproven_identity_is_retained(tmp_path, mutation):
    root = tmp_path / "source"
    root.mkdir()
    entry, cache = fixture(root)
    source = Path(entry["file"])
    if mutation == "missing_cache":
        cache.unlink()
    elif mutation == "large_cache":
        cache.write_text("#" * (512 * 1024 + 1))
    elif mutation == "no_home":
        cache.write_text("CMAKE_HOME_DIRECTORY:INTERNAL=relative\n")
    elif mutation == "foreign_home":
        cache.write_text(f"CMAKE_HOME_DIRECTORY:INTERNAL={tmp_path}\n")
    elif mutation == "missing_home":
        cache.write_text(f"CMAKE_HOME_DIRECTORY:INTERNAL={root / 'missing'}\n")
    elif mutation == "missing_source":
        source.unlink()
    elif mutation == "wrong_directory":
        entry["directory"] = str(root)
    elif mutation == "source_symlink":
        actual = root / "actual.cpp"
        source.rename(actual)
        source.symlink_to(actual)
    elif mutation == "cache_symlink":
        actual = root / "cache.txt"
        cache.rename(actual)
        cache.symlink_to(actual)
    else:
        target = {"wrong_version": root / "build/CMakeFiles/custom/CompilerIdCXX/CMakeCXXCompilerId.cpp",
                  "suffix_mismatch": source.with_suffix(".c"),
                  "ordinary_project_file": root / "src/CMakeCXXCompilerId.cpp"}[mutation]
        target.parent.mkdir(parents=True, exist_ok=True)
        source.rename(target)
        entry.update(file=str(target), directory=str(target.parent))
    assert m.cmake_probe_kind(entry, root) is None


@pytest.mark.parametrize("mutation", ["missing_cmake_root", "relative_cmake_root", "project_cmake_root",
                                     "different_modules", "wrong_scratch", "outside_workdir", "missing_directory"])
def test_unproven_abi_is_retained(tmp_path, mutation):
    root = tmp_path / "source"
    root.mkdir()
    entry, cache = fixture(root, abi=True)
    if mutation in {"missing_cmake_root", "relative_cmake_root", "project_cmake_root"}:
        value = {"missing_cmake_root": "", "relative_cmake_root": "relative", "project_cmake_root": str(root)}[mutation]
        cache.write_text(f"CMAKE_HOME_DIRECTORY:INTERNAL={root}\nCMAKE_ROOT:INTERNAL={value}\n")
    elif mutation == "different_modules":
        wrong = tmp_path / "other/Modules/CMakeCXXCompilerABI.cpp"
        wrong.parent.mkdir(parents=True)
        wrong.write_text("project file")
        entry["file"] = str(wrong)
    else:
        where = {"wrong_scratch": root / "build/CMakeFiles/project", "outside_workdir": tmp_path,
                 "missing_directory": root / "missing"}[mutation]
        if mutation != "missing_directory":
            where.mkdir(parents=True, exist_ok=True)
        entry["directory"] = str(where)
    assert m.cmake_probe_kind(entry, root) is None


def test_probe_filter_does_not_hide_normalization_failures_or_secrets(pipeline, capsys):
    identity, _ = fixture(pipeline.root)
    abi, _ = fixture(pipeline.root, abi=True)
    pipeline.args.max_tu = 1
    manifest = pipeline.execute([identity, abi, pipeline.entry()])
    assert manifest["status"] == "READY"
    assert manifest["counts"]["planned_records"] == manifest["counts"]["produced"] == 1
    lines = [json.loads(line) for line in capsys.readouterr().out.splitlines()]
    assert [line["reasonCode"] for line in lines[:-1]] == ["CMAKE_COMPILER_ID", "CMAKE_COMPILER_ABI"]
    assert all(line["message"] and line["message_en"] and str(pipeline.root) not in str(line) for line in lines[:-1])
    assert lines[-1]["excluded"] == 2
    # 原始数据库摘要仍包含被排除记录；最终语义身份仅反映真正的项目计划。
    raw = manifest["compile_context"]["raw_compile_commands_sha256"]
    again = pipeline.execute([pipeline.entry()])
    assert raw != again["compile_context"]["raw_compile_commands_sha256"]
    assert manifest["artifact_set_id"] == again["artifact_set_id"]
    only = pipeline.execute([identity, abi])
    assert only["counts"]["planned_records"] == 0 and not only["records"]
    assert only["status"] != "READY"
    # 未经 CMake 工作目录证实的外部源码仍应失败，不能只按文件名忽略。
    pipeline.args.max_tu = 10
    unrelated = {**abi, "directory": str(pipeline.root)}
    mixed = pipeline.execute([identity, pipeline.entry(), unrelated])
    assert mixed["status"] == "PARTIAL" and mixed["counts"]["failed"] == 1
    assert next(item for item in mixed["records"] if item["status"] == "failed")["diagnostic"]["code"] == "PATH_OUTSIDE_SOURCE_ROOT"


def test_metadata_read_error_and_oversized_read_are_conservative(tmp_path, monkeypatch):
    root = tmp_path / "source"
    root.mkdir()
    entry, cache = fixture(root)
    original = Path.open
    def denied(self, *args, **kwargs):
        if self == cache:
            raise PermissionError("unreadable")
        return original(self, *args, **kwargs)
    monkeypatch.setattr(Path, "open", denied)
    assert m.cmake_probe_kind(entry, root) is None
    import io
    monkeypatch.setattr(Path, "open", lambda self, *args, **kwargs: io.StringIO("#" * (512 * 1024 + 1)) if self == cache else original(self, *args, **kwargs))
    assert m.cmake_probe_kind(entry, root) is None


def test_removed_abi_work_directory_still_has_cache_proof(tmp_path):
    root = tmp_path / "source"
    root.mkdir()
    entry, _ = fixture(root, abi=True)
    Path(entry["directory"]).rmdir()
    assert m.cmake_probe_kind(entry, root) == "CMAKE_COMPILER_ABI"
