"""仅在专用容器执行：搬迁后的锁定 bundle 与真实 GCC12/13 回归。"""
import importlib.util
import json
import os
from pathlib import Path
import shutil
import subprocess
import tarfile

import pytest

BACKEND = Path(__file__).parents[4]
SPEC = importlib.util.spec_from_file_location("producer", BACKEND / "src/main/resources/bitcode/produce_bitcode.py")
m = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(m)
FIXTURES = Path(__file__).parent


def run(*args, check=True):
    return subprocess.run([str(arg) for arg in args], text=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=check)


@pytest.fixture(scope="session")
def llvm(tmp_path_factory):
    directory = tmp_path_factory.mktemp("relocated-llvm")
    bundles = list(Path("/opt/rvport/toolchains").glob("*.tar.xz"))
    assert len(bundles) == 1
    run("tar", "-xJf", bundles[0], "-C", directory, "--strip-components=1")
    clang = directory / "bin/clang"
    assert "21.1.8" in run(clang, "--version").stdout
    resource = Path(run(clang, "-print-resource-dir").stdout.strip()).resolve()
    assert resource.is_relative_to(directory)
    return directory


@pytest.fixture(params=[12, 13])
def gcc(request, tmp_path):
    directory = tmp_path / "compiler"
    directory.mkdir()
    for name in ("gcc", "g++"):
        (directory / name).symlink_to(shutil.which(f"{name}-{request.param}"))
    return directory


def normalize(llvm, gcc, root, source="avx2.cpp", flags=()):
    compiler = gcc / ("gcc" if source.endswith(".c") else "g++")
    entry = {"directory": str(root), "file": source, "arguments": [str(compiler), *flags, "-c", source]}
    return m.normalized_entry(entry, root, root / "output.bc", str(llvm / "bin/clang"), str(llvm / "bin/clang++"))


def verify(llvm, command, cwd):
    result = subprocess.run(command, cwd=cwd, text=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    assert result.returncode == 0, result.stderr
    assert Path(command[-1]).stat().st_size > 4
    assert "target triple" in run(llvm / "bin/llvm-dis", "-o", "-", command[-1]).stdout


def test_real_gcc_avx2_old_failure_and_fixed_standard_libraries(llvm, gcc, tmp_path):
    source = tmp_path / "avx2.cpp"
    shutil.copy(FIXTURES / source.name, source)
    release = run(gcc / "g++", "-dumpversion").stdout.strip().split(".")[0]
    with source.open("a") as stream:
        stream.write(f"\nstatic_assert(_GLIBCXX_RELEASE == {release}, \"wrong original standard library\");\n")
    compiler = gcc / "g++"
    run(compiler, "-std=c++17", "-mavx2", "-msse4.2", "-c", source, "-o", tmp_path / "gcc.o")
    private = run(compiler, "-print-file-name=include").stdout.strip()
    old = run(llvm / "bin/clang++", "-mavx2", "-isystem", private, "-emit-llvm", "-c", source, "-o", tmp_path / "old.bc", check=False)
    assert old.returncode != 0 and ("builtin" in old.stderr or "argument" in old.stderr)
    command, cwd, *_ = normalize(llvm, gcc, tmp_path, flags=("-std=c++17", "-mavx2", "-msse4.2"))
    verify(llvm, command, cwd)
    trace = run(*command[:command.index("-emit-llvm")], "-E", "-H", source, "-o", os.devnull)
    assert str(llvm / "lib/clang/21/include/immintrin.h") in trace.stderr
    assert private + "/immintrin.h" not in trace.stderr
    shutil.copy(FIXTURES / "standard.c", tmp_path / "standard.c")
    command, cwd, *_ = normalize(llvm, gcc, tmp_path, "standard.c", ("-std=c11",))
    verify(llvm, command, cwd)


def test_explicit_private_conflict_and_project_wrapper(llvm, gcc, tmp_path):
    shutil.copy(FIXTURES / "avx2.cpp", tmp_path / "avx2.cpp")
    private = run(gcc / "g++", "-print-file-name=include").stdout.strip()
    for option in ("-I", "-isystem"):
        with pytest.raises(ValueError, match="HEADER_SEARCH_CONFLICT"):
            normalize(llvm, gcc, tmp_path, flags=("-mavx2", option, private))
    wrapper = tmp_path / "wrapper"
    wrapper.mkdir()
    (wrapper / "immintrin.h").write_text("#define PROJECT_WRAPPER 1\n#include_next <immintrin.h>\n")
    with (tmp_path / "avx2.cpp").open("a") as stream:
        stream.write("\n#ifndef PROJECT_WRAPPER\n#error wrapper ignored\n#endif\n")
    command, cwd, *_ = normalize(llvm, gcc, tmp_path, flags=("-mavx2", "-I", "wrapper", "-iquote", "wrapper", "-idirafter", private))
    verify(llvm, command, cwd)


@pytest.mark.parametrize("option", ["-nostdinc", "-nostdinc++", "-nobuiltininc"])
def test_disabled_search_positive_negative(llvm, gcc, tmp_path, option):
    (tmp_path / "empty.cpp").write_text("int value = 42;\n")
    command, cwd, *_ = normalize(llvm, gcc, tmp_path, "empty.cpp", (option,))
    verify(llvm, command, cwd)
    source = tmp_path / "needs.cpp"
    source.write_text("#include <vector>\n" if option == "-nostdinc++" else "#include <immintrin.h>\n")
    try:
        command, cwd, *_ = normalize(llvm, gcc, tmp_path, source.name, (option, "-mavx2"))
    except ValueError as error:
        assert "TRANSLATION_UNIT_FAILED" in str(error) or "HEADER_SEARCH_CONFLICT" in str(error)
    else:
        assert subprocess.run(command, cwd=cwd, capture_output=True).returncode != 0


def test_resource_selection_and_missing_standard_library(llvm, gcc, tmp_path):
    (tmp_path / "a.cpp").write_text("int value;\n")
    resource = str(llvm / "lib/clang/21")
    command, cwd, *_ = normalize(llvm, gcc, tmp_path, "a.cpp", ("-resource-dir", resource))
    verify(llvm, command, cwd)
    with pytest.raises(ValueError, match="HEADER_SEARCH_CONFLICT"):
        normalize(llvm, gcc, tmp_path, "a.cpp", ("-resource-dir=/untrusted",))
    (tmp_path / "a.cpp").write_text("#include <vector>\n")
    command, cwd, *_ = normalize(llvm, gcc, tmp_path, "a.cpp", ("-stdlib=libc++",))
    assert subprocess.run(command, cwd=cwd, capture_output=True).returncode != 0


def test_two_sysroots_response_and_equivalent_relocation(llvm, gcc, tmp_path):
    (tmp_path / "a.c").write_text("#include <selected.h>\nint value = SELECTED;\n")
    identities = []
    for index in (1, 2):
        sysroot = tmp_path / f"sysroot{index}"
        include = sysroot / "usr/include"
        include.mkdir(parents=True)
        (include / "selected.h").write_text(f"#define SELECTED {index}\n")
        (tmp_path / "flags.rsp").write_text(f"--sysroot={sysroot} -nostdinc -isystem {include} -m64")
        command, cwd, _, _, stable, *_ = normalize(llvm, gcc, tmp_path, "a.c", ("@flags.rsp",))
        verify(llvm, command, cwd)
        identities.append(stable["header_resolution_digest"])
    assert identities[0] != identities[1]


def test_pipeline_mixed_outside_cmake_preserves_partial(llvm, gcc, tmp_path):
    shutil.copy(FIXTURES / "avx2.cpp", tmp_path / "avx2.cpp")
    entry = {"directory": str(tmp_path), "file": "avx2.cpp", "arguments": [str(gcc / "g++"), "-mavx2", "-std=c++17", "-c", "avx2.cpp"]}
    (tmp_path / "compile_commands.json").write_text(json.dumps([entry, {**entry, "file": "/usr/share/cmake/Modules/CMakeCXXCompilerABI.cpp"}]))
    args = {"compile-db": tmp_path / "compile_commands.json", "source-root": tmp_path, "output-dir": tmp_path / "out",
            "clang": llvm / "bin/clang", "clangxx": llvm / "bin/clang++", "llvm-dis": llvm / "bin/llvm-dis",
            "manifest": tmp_path / "manifest.json", "bundle": tmp_path / "bundle.tgz", "toolchain-id": "llvm-21.1.8-linux-x64",
            "toolchain-version": "21.1.8", "max-tu": 20, "max-tu-bytes": 10000000, "max-total-bytes": 20000000,
            "tu-timeout": 60, "total-timeout": 300}
    run("python3", SPEC.origin, *[str(value) for key, value in args.items() for value in ("--" + key, value)])
    manifest = json.loads((tmp_path / "manifest.json").read_text())
    assert manifest["status"] == "PARTIAL" and manifest["counts"]["produced"] == manifest["counts"]["failed"] == 1
    assert next(r for r in manifest["records"] if r["status"] == "failed")["diagnostic"]["code"] == "PATH_OUTSIDE_SOURCE_ROOT"
    with tarfile.open(tmp_path / "bundle.tgz") as bundle:
        assert json.load(bundle.extractfile("manifest.json")) == manifest


def test_relocated_resource_identity_and_corruption(llvm, gcc, tmp_path):
    moved = tmp_path / "moved-toolchain"
    run("cp", "-a", llvm, moved)
    source = tmp_path / "source"
    source.mkdir()
    (source / "simple.c").write_text("#include <stddef.h>\nsize_t value;\n")
    first = normalize(llvm, gcc, source, "simple.c")
    second = normalize(moved, gcc, source, "simple.c")
    assert first[4]["header_resolution_digest"] == second[4]["header_resolution_digest"]
    verify(moved, second[0], second[1])
    (moved / "lib/clang/21/include/immintrin.h").unlink()
    m.RESOURCE_CACHE.clear()
    with pytest.raises(ValueError, match="CLANG_RESOURCE_INVALID"):
        normalize(moved, gcc, source, "simple.c")


def test_real_cmake_c_and_cxx_probes_excluded_from_plan(llvm, gcc, tmp_path):
    root = tmp_path / "source"
    root.mkdir()
    for name in ("avx2.cpp", "standard.c"):
        shutil.copy(FIXTURES / name, root / name)
    (root / "CMakeLists.txt").write_text('''cmake_minimum_required(VERSION 3.20)
project(HeaderProbeRegression LANGUAGES C CXX)
add_library(example STATIC avx2.cpp standard.c)
target_compile_options(example PRIVATE -mavx2)
set_property(TARGET example PROPERTY CXX_STANDARD 17)
''')
    database = root / "compile_commands.json"
    run("bear", "--output", database, "--", "cmake", "-S", root, "-B", root / "build",
        f"-DCMAKE_C_COMPILER={gcc / 'gcc'}", f"-DCMAKE_CXX_COMPILER={gcc / 'g++'}")
    run("bear", "--append", "--output", database, "--", "cmake", "--build", root / "build", "-j2")
    entries = json.loads(database.read_text())
    probes = [m.cmake_probe_kind(entry, root) for entry in entries]
    assert probes.count("CMAKE_COMPILER_ID") >= 2
    assert probes.count("CMAKE_COMPILER_ABI") >= 2
    args = {"compile-db": database, "source-root": root, "output-dir": tmp_path / "output",
            "clang": llvm / "bin/clang", "clangxx": llvm / "bin/clang++", "llvm-dis": llvm / "bin/llvm-dis",
            "manifest": tmp_path / "manifest.json", "bundle": tmp_path / "bundle.tgz",
            "toolchain-id": "llvm-21.1.8-linux-x64", "toolchain-version": "21.1.8",
            "max-tu": 10, "max-tu-bytes": 10000000, "max-total-bytes": 20000000,
            "tu-timeout": 60, "total-timeout": 300}
    result = run("python3", SPEC.origin, *[str(v) for key, value in args.items() for v in ("--" + key, value)])
    manifest = json.loads((tmp_path / "manifest.json").read_text())
    assert manifest["status"] == "READY" and manifest["counts"]["produced"] == 2
    assert manifest["counts"]["failed"] == 0 and manifest["counts"]["planned_records"] == 2
    assert {r["source"]["path"] for r in manifest["records"]} == {"avx2.cpp", "standard.c"}
    assert "BITCODE_INPUT_EXCLUDED" in result.stdout
    for record in manifest["records"]:
        assert "target triple" in run(llvm / "bin/llvm-dis", "-o", "-", tmp_path / "output" / record["bitcode"]["path"]).stdout
