#!/usr/bin/env python3
"""在 source/x86 构建目录重放 compile database，发布共享 LLVM BC v2 制品。"""

from __future__ import annotations

import argparse
import datetime as dt
import gzip
import hashlib
import io
import json
import os
import re
import shlex
import shutil
import signal
import subprocess
import threading
import tarfile
import time
from pathlib import Path

KIND = "SharedLlvmBitcodeArtifactSet"
SCHEMA_VERSION = "2.1"
PROFILE = {"name": "source-preserving", "version": "1"}
SOURCE_SUFFIXES = {".c": "c", ".cc": "c++", ".cp": "c++", ".cpp": "c++", ".cxx": "c++", ".c++": "c++"}
COMPILERS = {"cc", "c++", "gcc", "g++", "clang", "clang++", "clang-21", "clang++-21"}
WRAPPERS = {"ccache", "sccache", "distcc"}
PAIR_FLAGS = {"-o", "-MF", "-MT", "-MQ", "-MJ"}
DROP_FLAGS = {"-c", "-S", "-E", "-emit-llvm", "-MD", "-MMD", "-MP", "-MG", "-MM", "-M"}
SHELL_OPERATORS = {";", "&&", "||", "|", ">", ">>", "<", "<<"}
CAPABILITIES = sorted({
    "llvm.ir-readable", "debug.locations", "debug.variables", "source.correlation",
    "fp.operations", "fp.fast-math-flags", "memory.atomic-ordering", "memory.syncscope",
    "memory.fence", "target.triple", "target.data-layout", "symbols.linkage",
})
IMPLICIT_INCLUDE_CACHE: dict[tuple, list[str]] = {}
COMPILER_INFO_CACHE: dict[str, dict] = {}
RESOURCE_CACHE: dict[tuple, tuple[Path, str]] = {}
HEADER_PLAN_CACHE: dict[tuple, tuple[list[str], str, list[str]]] = {}
HEADER_POLICY = "clang-resource-v1"
RESOURCE_HEADERS = ("stddef.h", "stdint.h", "immintrin.h", "xmmintrin.h", "emmintrin.h", "avxintrin.h", "avx2intrin.h")
SEARCH_ENV = ("PATH", "CPATH", "C_INCLUDE_PATH", "CPLUS_INCLUDE_PATH", "OBJC_INCLUDE_PATH", "GCC_EXEC_PREFIX", "COMPILER_PATH", "SDKROOT")
SENSITIVE_VALUES: set[str] = set()


def bounded_probe(command: list[str], directory: Path, code: str, timeout=30, limit=1024 * 1024, timeout_is_tu=False):
    """独立排空两个管道，超限也继续排空；内存有界且失败不泄露命令。"""
    try:
        with subprocess.Popen(command, cwd=directory, stdin=subprocess.DEVNULL, start_new_session=True,
                              stdout=subprocess.PIPE, stderr=subprocess.PIPE) as process:
            buffers = [bytearray(), bytearray()]
            sizes = [0, 0]
            def drain(stream, index):
                while block := stream.read(8192):
                    sizes[index] += len(block)
                    buffers[index].extend(block[:max(0, limit - len(buffers[index]))])
            threads = [threading.Thread(target=drain, args=(stream, index), daemon=True)
                       for index, stream in enumerate((process.stdout, process.stderr))]
            for thread in threads:
                thread.start()
            try:
                process.wait(timeout=timeout)
            except subprocess.TimeoutExpired:
                os.killpg(process.pid, signal.SIGKILL)
                process.wait()
                if timeout_is_tu:
                    raise subprocess.TimeoutExpired(Path(command[0]).name, timeout) from None
                raise ValueError(code + ": probe timed out") from None
            finally:
                for thread in threads:
                    thread.join(timeout=1)
                if any(thread.is_alive() for thread in threads):
                    os.killpg(process.pid, signal.SIGKILL)
                    for thread in threads:
                        thread.join()
            out, err = (bytes(value).decode("utf-8", errors="replace") for value in buffers)
            if max(sizes) > limit:
                raise ValueError(code + ": probe output limit exceeded [truncated]; " + sanitize(err, directory))
            return process.returncode, out, err
    except OSError:
        raise ValueError(code + ": probe unavailable") from None


def executable_identity(compiler: str, directory: Path) -> tuple:
    candidate = shutil.which(compiler) if "/" not in compiler else str(directory / compiler)
    path = Path(candidate or compiler).resolve()
    try:
        stat = path.stat()
        return str(path), stat.st_size, stat.st_mtime_ns
    except OSError:
        return str(path), None, None


def environment_identity() -> str:
    return digest({key: os.environ.get(key, "") for key in SEARCH_ENV})


def clang_resource(compiler: str, directory: Path) -> tuple[Path, str]:
    key = executable_identity(compiler, directory)
    if key not in RESOURCE_CACHE:
        rc, out, _ = bounded_probe([compiler, "-print-resource-dir"], directory, "CLANG_RESOURCE_PROBE_FAILED")
        lines = out.strip().splitlines()
        if rc or len(lines) != 1 or not Path(lines[0]).is_absolute():
            raise ValueError("CLANG_RESOURCE_PROBE_FAILED")
        root = Path(key[0]).parent.parent
        resource = Path(lines[0]).resolve()
        if not resource.is_relative_to(root) or not resource.is_dir():
            raise ValueError("CLANG_RESOURCE_INVALID")
        include = resource / "include"
        try:
            for name in RESOURCE_HEADERS:
                path = include / name
                if not path.resolve().is_relative_to(resource) or not path.is_file() or not os.access(path, os.R_OK):
                    raise ValueError("CLANG_RESOURCE_INVALID")
            # 全部资源文件纳入身份，避免只修改被间接包含的头却命中旧身份。
            identity = {}
            for path in sorted(include.rglob("*")):
                if path.is_file():
                    if not path.resolve().is_relative_to(resource):
                        raise ValueError("CLANG_RESOURCE_INVALID")
                    identity[path.relative_to(resource).as_posix()] = file_digest(path)
        except OSError:
            raise ValueError("CLANG_RESOURCE_INVALID") from None
        RESOURCE_CACHE[key] = (resource, digest(identity))
    return RESOURCE_CACHE[key]


def search_options(arguments: list[str]) -> list[str]:
    """仅提取影响搜索的 driver 参数，仍保留原顺序；重放保留全部原参数。"""
    pairs = {"-I", "-iquote", "-isystem", "-idirafter", "-isysroot", "--sysroot", "-target", "--target",
             "-resource-dir", "--gcc-toolchain", "-gcc-toolchain", "--gcc-install-dir", "-stdlib", "-B", "-x"}
    prefixes = ("-I", "-iquote", "-isystem", "-idirafter", "-isysroot", "--sysroot=", "--target=", "-target=",
                "-resource-dir=", "--gcc-toolchain=", "-gcc-toolchain=", "--gcc-install-dir=", "-stdlib=", "-B", "-std=", "-m")
    result = []
    index = 0
    while index < len(arguments):
        value = arguments[index]
        if value in pairs:
            if index + 1 == len(arguments):
                raise ValueError("HEADER_SEARCH_PROBE_FAILED: missing option value")
            result.extend(arguments[index:index + 2])
            index += 2
            continue
        if value.startswith(prefixes) or value in {"-nostdinc", "-nostdinc++", "-nobuiltininc", "-ffreestanding"}:
            result.append(value)
        index += 1
    return result


def option_value(arguments: list[str], names: tuple[str, ...]) -> str | None:
    found = None
    for index, value in enumerate(arguments):
        for name in names:
            if value == name and index + 1 < len(arguments):
                found = arguments[index + 1]
            elif value.startswith(name + "="):
                found = value[len(name) + 1:]
    return found


def include_search(compiler: str, language: str, directory: Path, options: list[str]) -> list[str]:
    key = (executable_identity(compiler, directory), language, str(directory), tuple(options), environment_identity())
    if key not in IMPLICIT_INCLUDE_CACHE:
        rc, _, err = bounded_probe([compiler, "-E", "-x", language, *options, "-", "-v"], directory, "HEADER_SEARCH_PROBE_FAILED")
        if rc or "End of search list." not in err:
            raise ValueError("HEADER_SEARCH_PROBE_FAILED: " + sanitize(err, directory))
        IMPLICIT_INCLUDE_CACHE[key] = parse_include_search(err)
    return IMPLICIT_INCLUDE_CACHE[key]


def gcc_private_directories(compiler: str, directory: Path, options: list[str]) -> list[str]:
    result = []
    for name in ("include", "include-fixed"):
        rc, out, _ = bounded_probe([compiler, *options, "-print-file-name=" + name], directory, "HEADER_SEARCH_PROBE_FAILED")
        value = out.strip()
        if rc or len(value.splitlines()) != 1:
            raise ValueError("HEADER_SEARCH_PROBE_FAILED")
        if Path(value).is_absolute() and Path(value).is_dir():
            result.append(str(Path(value).resolve()))
    return result


def header_plan(compiler: str, clang: str, language: str, directory: Path, arguments: list[str], root: Path):
    resource, resource_digest = clang_resource(clang, directory)
    options = search_options(arguments)
    selected = option_value(options, ("-resource-dir",))
    if selected is not None and (directory / selected).resolve() != resource:
        raise ValueError("HEADER_SEARCH_CONFLICT: explicit resource directory differs")
    key = (executable_identity(compiler, directory), executable_identity(clang, directory), resource_digest,
           language, str(directory), str(root), tuple(options), environment_identity())
    if key not in HEADER_PLAN_CACHE:
        clang_paths = include_search(clang, language, directory, options)
        additions = []
        private = []
        # 原编译器不能解释 Clang 专有选择；此时由所选 Clang driver 独立处理，不注入另一套默认库。
        driver_selection = option_value(options, ("-stdlib", "-target", "--target", "--gcc-toolchain", "-gcc-toolchain", "--gcc-install-dir"))
        if driver_selection is None and "clang" not in Path(compiler).name:
            original_options = [item for item in options if item != "-nobuiltininc"]
            # resource-dir 属于 Clang，不能传给 GCC。
            if selected is not None:
                original_options = search_options([item for item in arguments if not item.startswith("-resource-dir=")])
                while "-resource-dir" in original_options:
                    position = original_options.index("-resource-dir")
                    del original_options[position:position + 2]
                original_options = [item for item in original_options if item != "-nobuiltininc"]
            private = gcc_private_directories(compiler, directory, original_options)
            paths = [] if "-nostdinc" in options else include_search(compiler, language, directory, original_options)
            c_paths = paths
            if paths and language == "c++":
                c_options = [item for item in original_options if not item.startswith("-std=")]
                # 最后一个 -x 生效，使显式语言选项也不能污染 C/C++ 搜索差分。
                c_paths = include_search(compiler, "c", directory, [*c_options, "-x", "c"])
            for path in paths:
                if path not in private:
                    if path not in c_paths:
                        # 原 GCC 选定的 C++ 库必须优先于 Clang 自动选到的另一 GCC 版本。
                        additions.extend(("-isystem", path))
                    elif path not in clang_paths:
                        additions.extend(("-idirafter", path))
        effective = include_search(clang, language, directory, [*options, *additions])
        logical = lambda value: value.replace(str(resource.parent.parent.parent), "<CLANG_ROOT>").replace(str(root), "<SOURCE_ROOT>")
        ordered = {"policy": HEADER_POLICY, "resource": resource_digest,
                   "options": [logical(item) for item in options],
                   "paths": [logical(item) for item in effective], "additions": [logical(item) for item in additions]}
        identity = hashlib.sha256(json.dumps(ordered, sort_keys=True, separators=(",", ":")).encode()).hexdigest()
        HEADER_PLAN_CACHE[key] = additions, identity, private
    return HEADER_PLAN_CACHE[key]


def validate_header_trace(command: list[str], directory: Path, source: Path, private: list[str], root: Path):
    # 仅遇到实际 GCC 私有头才拒绝；项目同名包装头、include_next 均保持可用。
    if not private:
        return
    rc, _, err = bounded_probe([*command, "-E", "-H", str(source), "-o", os.devnull], directory, "HEADER_SEARCH_PROBE_FAILED")
    for line in err.splitlines():
        match = re.match(r"^\.+ (.+)$", line)
        if match:
            path = Path(match.group(1)).resolve()
            if any(path.is_relative_to(Path(parent)) for parent in private):
                raise ValueError("HEADER_SEARCH_CONFLICT: GCC private header selected: " + path.name)
    if rc:
        raise ValueError("TRANSLATION_UNIT_FAILED: " + sanitize(err, root))


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser()
    for name in ("compile-db", "source-root", "output-dir", "clang", "clangxx", "llvm-dis",
                 "manifest", "bundle", "toolchain-id", "toolchain-version"):
        parser.add_argument(f"--{name}", required=True)
    parser.add_argument("--max-tu", type=int, required=True)
    parser.add_argument("--max-tu-bytes", type=int, required=True)
    parser.add_argument("--max-total-bytes", type=int, required=True)
    parser.add_argument("--tu-timeout", type=int, required=True)
    parser.add_argument("--total-timeout", type=int, required=True)
    return parser.parse_args()


def canonical(value, excluded=frozenset()):
    if isinstance(value, dict):
        return {key: canonical(value[key], excluded) for key in sorted(value) if key not in excluded}
    if isinstance(value, list):
        values = [canonical(item, excluded) for item in value]
        return sorted(values, key=lambda item: json.dumps(item, ensure_ascii=False, sort_keys=True, separators=(",", ":")))
    return value


def digest(value, *excluded: str) -> str:
    payload = json.dumps(canonical(value, frozenset(excluded)), ensure_ascii=False,
                         sort_keys=True, separators=(",", ":")).encode("utf-8")
    return hashlib.sha256(payload).hexdigest()


def file_digest(path: Path) -> str:
    result = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            result.update(block)
    return result.hexdigest()


def under_root(path: Path, root: Path) -> Path:
    resolved = path.resolve(strict=False)
    try:
        resolved.relative_to(root)
    except ValueError as exc:
        raise ValueError("PATH_OUTSIDE_SOURCE_ROOT") from exc
    return resolved


def relative(path: Path, root: Path) -> str:
    return under_root(path, root).relative_to(root).as_posix()


def command_tokens(entry: dict) -> list[str]:
    if isinstance(entry.get("arguments"), list) and entry["arguments"]:
        tokens = [str(value) for value in entry["arguments"]]
    elif isinstance(entry.get("command"), str) and entry["command"].strip():
        command = entry["command"]
        if any(marker in command for marker in ("\n", "\r", "`", "$(")):
            raise ValueError("UNSAFE_COMMAND")
        tokens = shlex.split(command, posix=True)
    else:
        raise ValueError("COMMAND_MISSING")
    if any(token in SHELL_OPERATORS for token in tokens):
        raise ValueError("UNSAFE_COMMAND")
    return tokens


def expand_response_files(tokens: list[str], directory: Path, root: Path, inputs: dict[str, str], depth=0) -> list[str]:
    if depth > 4:
        raise ValueError("RESPONSE_FILE_DEPTH_EXCEEDED")
    expanded: list[str] = []
    for token in tokens:
        if not token.startswith("@") or len(token) == 1:
            expanded.append(token)
            continue
        path = Path(token[1:])
        path = path if path.is_absolute() else directory / path
        path = under_root(path, root)
        if path.stat().st_size > 1024 * 1024:
            raise ValueError("RESPONSE_FILE_SIZE_EXCEEDED")
        inputs[relative(path, root)] = file_digest(path)
        nested = shlex.split(path.read_text(encoding="utf-8", errors="strict"), posix=True)
        expanded.extend(expand_response_files(nested, directory, root, inputs, depth + 1))
    return expanded


def compiler_index(tokens: list[str]) -> int:
    index = 0
    while index < len(tokens) and Path(tokens[index]).name in WRAPPERS:
        index += 1
    if index >= len(tokens) or Path(tokens[index]).name not in COMPILERS:
        raise ValueError("UNSUPPORTED_COMPILER")
    return index


def probe(compiler: str, *arguments: str) -> str:
    try:
        result = subprocess.run([compiler, *arguments], stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                text=True, encoding="utf-8", errors="replace", timeout=30, check=False)
        return result.stdout.strip()
    except (OSError, subprocess.TimeoutExpired):
        return "unknown"


def compiler_info(compiler: str) -> dict:
    if compiler not in COMPILER_INFO_CACHE:
        first = probe(compiler, "--version").splitlines()
        family = "clang" if "clang" in Path(compiler).name else "gcc"
        COMPILER_INFO_CACHE[compiler] = {
            "family": family,
            "executable": Path(compiler).name,
            "version": first[0][:240] if first else "unknown",
        }
    return COMPILER_INFO_CACHE[compiler]


def parse_include_search(stderr: str) -> list[str]:
    result: list[str] = []
    collecting = False
    for raw in stderr.splitlines():
        line = raw.strip()
        if line == "#include <...> search starts here:":
            collecting = True
        elif collecting and line == "End of search list.":
            break
        elif collecting and line:
            path = Path(line.removesuffix(" (framework directory)"))
            if path.is_absolute() and path.is_dir():
                result.append(str(path.resolve()))
    return list(dict.fromkeys(result))


def implicit_includes(compiler: str, language: str, directory: Path) -> list[str]:
    return [item for path in include_search(compiler, language, directory, []) for item in ("-idirafter", path)]


def language_standard(arguments: list[str], language: str) -> dict[str, str | None]:
    options = [item for item in arguments if item.startswith("-std=")]
    raw = options[-1].split("=", 1)[1].lower() if options else None
    if raw is None:
        return {"standard": "compiler-default", "dialect": "compiler-default",
                "standard_source": "compiler-default", "standard_option": None}
    aliases = {
        "c89": "c89", "c90": "c89", "iso9899:1990": "c89", "iso9899:199409": "c89",
        "gnu89": "c89", "gnu90": "c89", "c99": "c99", "c9x": "c99", "gnu99": "c99",
        "gnu9x": "c99", "c11": "c11", "c1x": "c11", "gnu11": "c11", "gnu1x": "c11",
        "c17": "c17", "c18": "c17", "gnu17": "c17", "gnu18": "c17",
        "c23": "c23", "c2x": "c23", "gnu23": "c23", "gnu2x": "c23",
        "c++98": "c++98", "gnu++98": "c++98", "c++03": "c++03", "gnu++03": "c++03",
        "c++11": "c++11", "c++0x": "c++11", "gnu++11": "c++11", "gnu++0x": "c++11",
        "c++14": "c++14", "c++1y": "c++14", "gnu++14": "c++14", "gnu++1y": "c++14",
        "c++17": "c++17", "c++1z": "c++17", "gnu++17": "c++17", "gnu++1z": "c++17",
        "c++20": "c++20", "c++2a": "c++20", "gnu++20": "c++20", "gnu++2a": "c++20",
        "c++23": "c++23", "c++2b": "c++23", "gnu++23": "c++23", "gnu++2b": "c++23",
    }
    base = aliases.get(raw)
    if base is None or (language == "c" and base.startswith("c++")) or (language == "c++" and not base.startswith("c++")):
        return {"standard": "unsupported", "dialect": "gnu" if raw.startswith("gnu") else "iso",
                "standard_source": "explicit", "standard_option": f"-std={raw}"}
    return {"standard": base, "dialect": "gnu" if raw.startswith("gnu") else "iso",
            "standard_source": "explicit", "standard_option": f"-std={raw}"}


def optimization(arguments: list[str]) -> str:
    valid = {"-O0", "-O1", "-O2", "-O3", "-Os", "-Oz", "-Ofast"}
    values = [item[1:] for item in arguments if item in valid]
    return values[-1] if values else "unknown"


def normalized_entry(entry: dict, root: Path, output: Path, clang: str, clangxx: str):
    directory = Path(str(entry.get("directory") or root))
    directory = under_root(directory if directory.is_absolute() else root / directory, root)
    source = Path(str(entry.get("file") or ""))
    if not str(source):
        raise ValueError("SOURCE_FILE_MISSING")
    source = under_root(source if source.is_absolute() else directory / source, root)
    language = SOURCE_SUFFIXES.get(source.suffix.lower())
    if language is None:
        raise ValueError("UNSUPPORTED_LANGUAGE")
    inputs: dict[str, str] = {relative(source, root): file_digest(source)}
    tokens = expand_response_files(command_tokens(entry), directory, root, inputs)
    index = compiler_index(tokens)
    original_compiler = tokens[index]
    arguments = tokens[index + 1:]
    explicit_language = option_value(arguments, ("-x",))
    if explicit_language is not None and explicit_language != "none":
        languages = {"c": "c", "c++": "c++", "cpp-output": "c", "c++-cpp-output": "c++"}
        if explicit_language not in languages:
            raise ValueError("UNSUPPORTED_LANGUAGE")
        language = languages[explicit_language]
    normalized: list[str] = []
    skip = False
    for token in arguments:
        if skip:
            skip = False
            continue
        if token in PAIR_FLAGS:
            skip = True
            continue
        if token in DROP_FLAGS or token.startswith("-Wp,-M"):
            continue
        candidate = Path(token)
        if not token.startswith("-"):
            candidate = candidate if candidate.is_absolute() else directory / candidate
            if candidate.resolve(strict=False) == source:
                continue
        normalized.append(token.replace(str(root), "<SOURCE_ROOT>"))
    stable = {"source": relative(source, root), "language": language, "arguments": normalized,
              "directory": relative(directory, root) or ".", "response_inputs": inputs}
    command = [clangxx if language == "c++" else clang]
    command.extend(item.replace("<SOURCE_ROOT>", str(root)) for item in normalized)
    for item in command[1:]:
        if item.startswith("-D") and "=" in item:
            SENSITIVE_VALUES.add(item.split("=", 1)[1].strip('"\''))
    try:
        additions, identity, private = header_plan(original_compiler, command[0], language, directory, command[1:], root)
        stable["header_resolution_digest"] = identity
        stable["header_resolution_policy"] = HEADER_POLICY
        command.extend(additions)
        validate_header_trace(command, directory, source, private, root)
    except ValueError as exc:
        # 解析失败仍保存真实 TU 和原始上下文摘要，不退化为仅文件名的伪身份。
        exc.compile_context = (source, language, stable, inputs, compiler_info(original_compiler))
        raise
    command.extend(["-emit-llvm", "-c", "-g", "-O0", "-Xclang", "-disable-O0-optnone",
                    str(source), "-o", str(output)])
    return command, directory, source, language, stable, inputs, compiler_info(original_compiler)


def diagnostic(code: str, detail: str, detail_en: str | None = None) -> dict:
    explanations = {
        "CLANG_RESOURCE_PROBE_FAILED": ("无法确定 Clang 配套头目录", "Cannot resolve the Clang resource directory", "检查受管 Clang 是否可执行", "Check the managed Clang executable"),
        "CLANG_RESOURCE_INVALID": ("Clang 配套头缺失或超出受管边界", "Clang resource headers are missing or outside the managed boundary", "修复或重新部署配套工具链", "Repair or redeploy the matching toolchain"),
        "HEADER_SEARCH_PROBE_FAILED": ("无法探测当前上下文的头搜索路径", "Cannot probe header search paths for this compile context", "核对 sysroot、标准库及搜索参数", "Check the sysroot, standard library and search options"),
        "HEADER_SEARCH_CONFLICT": ("显式头配置与受管 Clang 冲突", "Explicit header settings conflict with managed Clang", "检查显式私有头目录或 resource-dir", "Check explicit private include directories or resource-dir"),
    }
    if code in explanations:
        zh, en, suggestion, suggestion_en = explanations[code]
        return {"code": code, "detail": zh + ": " + detail, "detail_en": en + ": " + (detail_en or detail),
                "suggestion": suggestion, "suggestion_en": suggestion_en}
    return {"code": code, "detail": detail, "detail_en": detail_en or detail,
            "suggestion": "检查编译上下文后重试", "suggestion_en": "Check the compile context and retry"}


def sanitize(value: str, root: Path, limit=1600) -> str:
    text = (value or "").replace(str(root), "<SOURCE_ROOT>").replace("\r", " ")
    secrets = SENSITIVE_VALUES | {value for key, value in os.environ.items()
                                 if re.search(r"token|secret|password|credential|api.?key", key, re.I)}
    for secret in sorted(secrets, key=len, reverse=True):
        if len(secret) >= 4:
            text = text.replace(secret, "<REDACTED>")
    text = re.sub(r"(?i)((?:-D)?[\w]*(?:token|secret|password|credential|key)[\w]*\s*[=:]\s*)(?:\"[^\"]*\"|'[^']*'|[^\s,;]+)", r"\1<REDACTED>", text)
    text = re.sub(r"(?<![\w>])(?:[A-Za-z]:[\\/]|/)[^\s:'\"<>]+", "<PRIVATE_PATH>", text)
    lines = [line for line in text.splitlines() if line.strip() and not re.match(r"\s*(?:\d+\s*\||\| |\^|\.+ /)", line)]
    first_error = next((index for index, line in enumerate(lines) if "error:" in line), 0)
    if first_error:
        lines = lines[first_error:]
    text = "\n".join(lines[:12])
    suffix = " [truncated]"
    return text[:limit - len(suffix)] + suffix if len(text) > limit or len(lines) > 12 else text


def parse_ir_metadata(llvm_dis: str, output: Path, timeout: int) -> tuple[str, str]:
    result = subprocess.run([llvm_dis, "-o", "-", str(output)], stdout=subprocess.PIPE,
                            stderr=subprocess.PIPE, text=True, encoding="utf-8", errors="replace",
                            timeout=timeout, check=False)
    if result.returncode != 0:
        raise ValueError("LLVM_VERIFY_FAILED: " + result.stderr[-800:])
    triple = re.search(r'^target triple = "([^"]+)"', result.stdout, re.MULTILINE)
    layout = re.search(r'^target datalayout = "([^"]+)"', result.stdout, re.MULTILINE)
    if not triple or not layout:
        raise ValueError("LLVM_TARGET_METADATA_MISSING")
    return triple.group(1), layout.group(1)


def abi_for(triple: str, data_layout: str) -> dict:
    pointer = re.search(r"(?:^|-)p(?::\d+)?:([0-9]+)", data_layout)
    return {"architecture": triple.split("-", 1)[0], "pointer_width": int(pointer.group(1)) if pointer else None,
            "endianness": "little" if data_layout.startswith("e") else "big"}


def stable_record(base: dict, status: str, bitcode: dict | None, error: dict | None) -> dict:
    record = {**base, "status": status, "diagnostic": error, "bitcode": bitcode, "sidecars": []}
    record["semantic_digest"] = digest(record, "semantic_digest", "artifact_key", "diagnostic")
    record["artifact_key"] = digest({"context_id": record["context_id"], "profile": record["profile"],
                                     "producer": record["producer"],
                                     "bitcode_sha256": bitcode["sha256"] if bitcode else None})
    return record


def append_unique_record(records: list[dict], record_ids: set[str], record: dict) -> bool:
    """Append one protocol record; aliases converging on the same final identity are not new work."""
    if record["record_id"] in record_ids:
        return False
    record_ids.add(record["record_id"])
    records.append(record)
    return True


def record_base(source_path: str, source_sha: str, language: str, stable: dict, inputs: dict,
                compiler: dict, producer: dict, target: dict) -> dict:
    physical_tu_id = digest({"source": source_path, "language": language, "sha256": source_sha})
    context_id = digest({"physical_tu_id": physical_tu_id, "compile": stable, "target": target,
                         "profile": PROFILE})
    record_id = digest({"context_id": context_id, "profile": PROFILE})
    gaps = ["header dependency digests are unavailable"]
    standard = language_standard(stable["arguments"], language)
    return {"record_id": record_id, "physical_tu_id": physical_tu_id, "context_id": context_id,
            "artifact_key": "0" * 64, "profile": PROFILE, "production_compiler": compiler,
            "producer": producer, "target": target, "language": language,
            **standard,
            "optimization": optimization(stable["arguments"]), "debug": "full",
            "module_kind": "translation-unit", "source": {"path": source_path, "sha256": source_sha},
            "compile_record_digest": digest(stable), "input_digests": dict(sorted(inputs.items())),
            "provenance": {"completeness": "partial", "gaps": gaps},
            "capabilities": CAPABILITIES}


def add_tar_bytes(tar: tarfile.TarFile, name: str, content: bytes) -> None:
    info = tarfile.TarInfo(name)
    info.size = len(content)
    info.mtime = 0
    info.uid = info.gid = 0
    info.uname = info.gname = ""
    info.mode = 0o600
    tar.addfile(info, io.BytesIO(content))


def write_bundle(bundle: Path, manifest_bytes: bytes, records: list[dict], scopes: list[dict], output_dir: Path) -> None:
    with bundle.open("wb") as raw:
        with gzip.GzipFile(filename="", mode="wb", fileobj=raw, mtime=0) as compressed:
            with tarfile.open(fileobj=compressed, mode="w") as tar:
                add_tar_bytes(tar, "manifest.json", manifest_bytes)
                for record in sorted(records, key=lambda item: item["record_id"]):
                    content = json.dumps(record, ensure_ascii=False, sort_keys=True, separators=(",", ":"))
                    add_tar_bytes(tar, f"records/{record['record_id']}.json", (content + "\n").encode())
                    if record["status"] == "produced":
                        add_tar_bytes(tar, record["bitcode"]["path"],
                                      (output_dir / record["bitcode"]["path"]).read_bytes())
                for scope in sorted(scopes, key=lambda item: item["scope_id"]):
                    content = json.dumps(scope, ensure_ascii=False, sort_keys=True, separators=(",", ":"))
                    add_tar_bytes(tar, f"scopes/{scope['scope_id']}.json", (content + "\n").encode())


def cmake_probe_kind(entry: dict, root: Path) -> str | None:
    """仅排除经本项目 CMakeCache 与标准工作目录共同确认的 C/C++ 探测。"""
    try:
        directory = Path(str(entry.get("directory") or root))
        directory = directory if directory.is_absolute() else root / directory
        # CMake 配置结束通常会删除 TryCompile 临时目录；仍需依据保留的 cache 分类。
        directory = directory.resolve(strict=False)
        if not directory.is_relative_to(root):
            return None
        source = Path(str(entry.get("file") or ""))
        source = source if source.is_absolute() else directory / source
        # 不让同名符号链接掩盖项目文件或绕过原有路径校验。
        source = Path(os.path.abspath(source))
        if source.resolve(strict=True) != source:
            return None
        identity = re.fullmatch(r"CMake(C|CXX)CompilerId\.(c|cpp)", source.name)
        abi = re.fullmatch(r"CMake(C|CXX)CompilerABI\.(c|cpp)", source.name)
        match = identity or abi
        if not match or (match[1], match[2]) not in {("C", "c"), ("CXX", "cpp")}:
            return None
        for build in (directory, *directory.parents):
            if not build.is_relative_to(root):
                break
            cache = build / "CMakeCache.txt"
            if not cache.is_file() or cache.resolve() != cache or cache.stat().st_size > 512 * 1024:
                continue
            with cache.open(encoding="utf-8", errors="replace") as stream:
                text = stream.read(512 * 1024 + 1)
            if len(text) > 512 * 1024:
                continue
            values = dict(re.findall(r"^(CMAKE_HOME_DIRECTORY|CMAKE_ROOT):INTERNAL=(.+)$", text, re.MULTILINE))
            home = Path(values.get("CMAKE_HOME_DIRECTORY", ""))
            if not home.is_absolute() or not home.resolve(strict=True).is_relative_to(root):
                continue
            if identity:
                expected = rf"CMakeFiles/\d+\.\d+(?:\.\d+)?(?:-[A-Za-z0-9.]+)?/CompilerId{match[1]}/{re.escape(source.name)}"
                if source.is_relative_to(build) and directory == source.parent and re.fullmatch(expected, source.relative_to(build).as_posix()):
                    return "CMAKE_COMPILER_ID"
            else:
                work = directory.relative_to(build).as_posix()
                cmake_root = Path(values.get("CMAKE_ROOT", ""))
                if not cmake_root.is_absolute() or cmake_root.resolve().is_relative_to(root):
                    continue
                if re.fullmatch(r"CMakeFiles/(?:CMakeScratch/TryCompile-[A-Za-z0-9_-]+|CMakeTmp)", work) and source == (cmake_root / "Modules" / source.name).resolve(strict=True):
                    return "CMAKE_COMPILER_ABI"
    except (OSError, RuntimeError, ValueError):
        # 缺失、不可读或不确定的证据交回原有归一化/失败处理，不能静默漏项。
        return None
    return None


def main() -> int:
    args = parse_args()
    started = time.monotonic()
    root = Path(args.source_root).resolve(strict=True)
    compile_db = Path(args.compile_db)
    raw_compile_sha = file_digest(compile_db)
    database = json.loads(compile_db.read_text(encoding="utf-8"))
    if not isinstance(database, list):
        raise ValueError("COMPILE_DATABASE_NOT_ARRAY")
    output_dir = Path(args.output_dir).resolve(strict=False)
    (output_dir / "bitcode").mkdir(parents=True, exist_ok=True)
    host_triple = probe(args.clang, "-print-target-triple").splitlines()[0]
    producer = {"family": "clang", "version": args.toolchain_version,
                "llvm_version": args.toolchain_version, "host_triple": host_triple}
    records: list[dict] = []
    normalized_contexts: list[dict] = []
    source_identities: list[dict] = []
    seen: set[str] = set()
    record_ids: set[str] = set()
    total_bytes = 0

    candidates = []
    excluded = 0
    for index, item in enumerate(database):
        if not isinstance(item, dict) or not SOURCE_SUFFIXES.get(Path(str(item.get("file") or "")).suffix.lower()):
            continue
        kind = cmake_probe_kind(item, root)
        if kind:
            excluded += 1
            print(json.dumps({"event": "BITCODE_INPUT_EXCLUDED", "inputIndex": index,
                              "reasonCode": kind, "fileName": Path(str(item["file"])).name,
                              "message": "排除 CMake 编译器探测文件，不计入项目 bitcode 计划",
                              "message_en": "CMake compiler probe excluded from the project bitcode plan"},
                             ensure_ascii=False), flush=True)
        else:
            candidates.append((index, item))
    for ordinal, (index, item) in enumerate(candidates, start=1):
        raw_file = str(item.get("file") or "")
        language = SOURCE_SUFFIXES.get(Path(raw_file).suffix.lower(), "c")
        fallback_path = Path(raw_file).name or f"tu-{index}.c"
        fallback_sha = hashlib.sha256(fallback_path.encode()).hexdigest()
        fallback_stable = {"source": fallback_path, "language": language, "arguments": [],
                           "directory": ".", "response_inputs": {fallback_path: fallback_sha}}
        fallback_target = {"triple": host_triple, "data_layout": "unknown", "abi": {}}
        base = record_base(fallback_path, fallback_sha, language, fallback_stable,
                           {fallback_path: fallback_sha}, {"family": "unknown", "executable": "unknown",
                           "version": "unknown"}, producer, fallback_target)
        output = output_dir / "bitcode" / f"pending-{index}.bc"
        try:
            if ordinal > args.max_tu:
                raise ValueError("TRANSLATION_UNIT_LIMIT_EXCEEDED")
            if time.monotonic() - started > args.total_timeout:
                raise TimeoutError("TOTAL_TIMEOUT")
            command, directory, source, language, stable, inputs, compiler = normalized_entry(
                item, root, output, args.clang, args.clangxx)
            source_path = relative(source, root)
            source_sha = file_digest(source)
            normalized_contexts.append(stable)
            source_identities.append({"path": source_path, "sha256": source_sha})
            provisional_target = {"triple": host_triple, "data_layout": "unknown", "abi": {}}
            base = record_base(source_path, source_sha, language, stable, inputs, compiler, producer, provisional_target)
            if base["standard"] == "unsupported":
                raise ValueError(f"UNSUPPORTED_LANGUAGE_STANDARD:{base['standard_option']}")
            if base["context_id"] in seen:
                # compile databases may repeat the same effective command for aliases or regenerated targets.
                # A context is the protocol denominator; duplicate rows are not missing analysis records.
                continue
            seen.add(base["context_id"])
            output = output_dir / "bitcode" / f"{base['record_id']}.bc"
            command[-1] = str(output)
            returncode, _, stderr = bounded_probe(command, directory, "TRANSLATION_UNIT_FAILED",
                                                timeout=args.tu_timeout, timeout_is_tu=True)
            if returncode != 0 or not output.is_file() or output.stat().st_size < 4:
                raise ValueError("TRANSLATION_UNIT_FAILED: " + sanitize(stderr, root))
            triple, layout = parse_ir_metadata(args.llvm_dis, output, args.tu_timeout)
            target = {"triple": triple, "data_layout": layout, "abi": abi_for(triple, layout)}
            base = record_base(source_path, source_sha, language, stable, inputs, compiler, producer, target)
            final_output = output_dir / "bitcode" / f"{base['record_id']}.bc"
            if output != final_output:
                output.replace(final_output)
                output = final_output
            content_sha = file_digest(output)
            size = output.stat().st_size
            record = stable_record(base, "produced",
                                   {"path": f"bitcode/{base['record_id']}.bc", "bytes": size,
                                    "sha256": content_sha}, None)
            is_new_record = record["record_id"] not in record_ids
            if size > args.max_tu_bytes or is_new_record and total_bytes + size > args.max_total_bytes:
                raise ValueError("OUTPUT_SIZE_LIMIT_EXCEEDED")
            if append_unique_record(records, record_ids, record):
                total_bytes += size
        except subprocess.TimeoutExpired:
            output.unlink(missing_ok=True)
            append_unique_record(records, record_ids, stable_record(
                base, "failed", None, diagnostic("TRANSLATION_UNIT_TIMEOUT", "翻译单元生成超时",
                                                  "Translation unit generation timed out")))
        except TimeoutError:
            output.unlink(missing_ok=True)
            append_unique_record(records, record_ids, stable_record(
                base, "failed", None,
                diagnostic("TOTAL_TIMEOUT", "BC 总生成时间超限", "BC generation timed out")))
        except Exception as exc:
            output.unlink(missing_ok=True)
            if hasattr(exc, "compile_context"):
                source, language, stable, inputs, compiler = exc.compile_context
                normalized_contexts.append(stable)
                source_path = relative(source, root)
                source_sha = file_digest(source)
                source_identities.append({"path": source_path, "sha256": source_sha})
                base = record_base(source_path, source_sha, language, stable, inputs, compiler, producer, fallback_target)
            detail = sanitize(str(exc), root)
            code = detail.split(":", 1)[0] if detail else "TRANSLATION_UNIT_FAILED"
            append_unique_record(records, record_ids,
                                 stable_record(base, "failed", None, diagnostic(code, detail, detail)))

    records.sort(key=lambda item: item["record_id"])
    source_identity = digest(source_identities)
    normalized_digest = digest(normalized_contexts)
    scopes = []
    grouped: dict[str, list[str]] = {}
    for record in records:
        grouped.setdefault(record["target"]["triple"], []).append(record["record_id"])
    for triple, record_ids in sorted(grouped.items()):
        scope = {"scope_id": "0" * 64, "target_id": digest({"target_triple": triple}),
                 "record_ids": sorted(record_ids), "evidence": "compile-database-planned-set",
                 "closed": False, "external_boundaries": ["unknown-external-boundary"],
                 "target_triple": triple}
        scope["semantic_digest"] = digest(scope, "semantic_digest", "scope_id")
        scope["scope_id"] = digest({"target_id": scope["target_id"], "record_ids": scope["record_ids"],
                                    "closed": scope["closed"], "semantic_digest": scope["semantic_digest"]})
        scopes.append(scope)
    produced = sum(item["status"] == "produced" for item in records)
    missing = sum(item["status"] == "missing" for item in records)
    failed = sum(item["status"] == "failed" for item in records)
    status = "READY" if records and produced == len(records) else "PARTIAL" if produced else "FAILED"
    manifest = {"kind": KIND, "schema_version": SCHEMA_VERSION, "artifact_set_id": "0" * 64,
                "source_identity_digest": source_identity,
                "compile_context": {"raw_compile_commands_sha256": raw_compile_sha,
                                    "normalized_digest": normalized_digest},
                "producer": producer, "status": status,
                "counts": {"planned_contexts": len({item["context_id"] for item in records}),
                           "planned_records": len(records),
                           "produced": produced, "missing": missing, "failed": failed,
                           "total_bytes": total_bytes},
                "records": records, "scopes": scopes,
                "generated_at": dt.datetime.now(dt.timezone.utc).isoformat().replace("+00:00", "Z")}
    manifest["semantic_digest"] = digest(
        manifest, "semantic_digest", "generated_at", "artifact_set_id", "raw_compile_commands_sha256")
    manifest["artifact_set_id"] = digest(
        manifest, "artifact_set_id", "semantic_digest", "generated_at", "diagnostic",
        "raw_compile_commands_sha256")
    manifest_bytes = (json.dumps(manifest, ensure_ascii=False, sort_keys=True, separators=(",", ":")) + "\n").encode()
    Path(args.manifest).write_bytes(manifest_bytes)
    write_bundle(Path(args.bundle), manifest_bytes, records, scopes, output_dir)
    print(json.dumps({"planned": len(records), "produced": produced, "missing": missing,
                      "failed": failed, "bytes": total_bytes, "excluded": excluded}, separators=(",", ":")))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
