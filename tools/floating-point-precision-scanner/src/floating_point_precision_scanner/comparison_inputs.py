"""双端编译输入校验和活动预处理身份。"""

from __future__ import annotations

import hashlib
from collections.abc import Mapping
from pathlib import Path
from typing import TYPE_CHECKING, Any

from .artifacts import ArtifactInputError, ArtifactNotReady, load_artifact_plan
from .budget import BudgetCoordinator
from .canonical import semantic_digest
from .comparison_protocol import ComparisonRequest, request_error
from .compilation import CompilationInputError, CompilationPlan, load_compilation_plan
from .diagnostics import Diagnostic, diagnostic
from .frontend import ClangFrontend, FrontendFailure
from .profiles import ProfileLookupError, ProfileRegistry, profile_context_diagnostic
from .protocol import SchemaRegistry, parse_request
from .result_v2 import EXTENSION_ARTIFACTS

if TYPE_CHECKING:
    from .application import Scanner


def endpoint_plan(
    request: ComparisonRequest,
    role: str,
    configuration_id: str,
    schemas: SchemaRegistry,
    profiles: ProfileRegistry,
) -> tuple[CompilationPlan | None, list[Diagnostic]]:
    configuration = request.configurations(role)[configuration_id]
    adapted, errors = parse_request(request.endpoint_request(role, configuration_id), schemas)
    if errors or adapted is None:
        return None, errors
    try:
        profile = profiles.get(configuration["profile"])
        compiler = configuration["compiler"]
        conflict = profile_context_diagnostic(
            profile, target=compiler["target"], abi=None, clang_version=compiler["version"]
        )
        if conflict:
            return None, [conflict]
        plan = load_compilation_plan(adapted)
    except ProfileLookupError:
        return None, [request_error("unknown_endpoint_profile")]
    except CompilationInputError as exc:
        return None, exc.diagnostics
    for context in plan.contexts:
        if context.target != compiler["target"]:
            errors.append(request_error("compile_target_must_match_endpoint"))
        conflict = profile_context_diagnostic(profile, target=context.target, abi=context.abi)
        if conflict:
            errors.append(conflict)
        if compiler.get("sysroot"):
            arguments = list(context.semantic_arguments)
            declared = compiler["sysroot"]
            if not (
                f"--sysroot={declared}" in arguments
                or any(
                    arguments[index : index + 2] == ["--sysroot", declared]
                    for index in range(len(arguments))
                )
            ):
                errors.append(request_error("compile_sysroot_must_match_endpoint"))
    if not plan.contexts:
        errors.append(request_error("endpoint_compilation_plan_empty"))
    return plan, errors


def preprocessing_identity(
    frontend: ClangFrontend,
    plan: CompilationPlan,
    root: Path,
    budget: BudgetCoordinator,
) -> dict[str, Any]:
    """每次复核活动预处理内容，头文件和预定义宏变化可使 AST 缓存失效。"""
    identities = {}
    for context in plan.contexts:
        budget.check_resources("preprocessing", context.context_id)
        result = frontend._invoke(
            [
                str(frontend.executable),
                *context.semantic_arguments,
                "-E",
                "-dD",
                str(context.absolute_file),
            ],
            context.directory,
            timeout=budget.remaining_wall(frontend.timeout),
            cpu_seconds=budget.remaining_cpu(float(budget.limits["cpu_seconds"]))
            if "cpu_seconds" in budget.limits
            else None,
            memory_bytes=int(budget.limits["max_memory_bytes"])
            if "max_memory_bytes" in budget.limits
            else None,
            output_limit=int(budget.limits.get("max_frontend_output_bytes", frontend.output_limit)),
        )
        if result.returncode or result.stdout_truncated:
            raise FrontendFailure(
                diagnostic(
                    "preprocessing_identity_unavailable",
                    "selection",
                    "无法固定活动实现及头文件依赖。",
                    "The active implementation and header dependencies could not be fixed.",
                    translation_unit_id=context.context_id,
                )
            )
        normalized = result.stdout.replace(str(root.resolve()), "<project>")
        macros: dict[str, str] = {}
        for line in normalized.splitlines():
            if line.startswith("#define "):
                name, _, value = line[8:].partition(" ")
                macros[name] = value
            elif line.startswith("#undef "):
                macros.pop(line[7:].strip(), None)
        identities[context.context_id] = {
            "digest": hashlib.sha256(normalized.encode("utf-8")).hexdigest(),
            "macros": macros,
            "selection": "selected",
        }
    return identities


def collect_endpoint(
    scanner: Scanner,
    request: ComparisonRequest,
    role: str,
    configuration_id: str,
    budget: BudgetCoordinator,
) -> dict[str, Any]:
    configuration = request.configurations(role)[configuration_id]
    endpoint = request.document["endpoints"][role]
    plan, errors = endpoint_plan(request, role, configuration_id, scanner.schemas, scanner.profiles)
    snapshot: dict[str, Any] = {
        "facts": [],
        "ir_facts": [],
        "evidence": [],
        "diagnostics": errors,
        "role": role,
        "configuration": configuration_id,
        "status": "failed",
    }
    if errors or plan is None:
        return snapshot
    frontend = scanner.frontend
    identities: Mapping[str, Any] = {}
    if isinstance(frontend, ClangFrontend):
        try:
            actual = hashlib.sha256(frontend.executable.resolve().read_bytes()).hexdigest()
        except OSError:
            snapshot["diagnostics"] = [request_error("compiler_identity_unavailable")]
            return snapshot
        if actual != configuration["compiler"]["toolchain_digest"]:
            snapshot["diagnostics"] = [request_error("compiler_identity_mismatch")]
            return snapshot
        budget.check_resources("compiler-identity", configuration_id)
        frontend.verify(
            timeout=budget.remaining_wall(frontend.timeout),
            cpu_seconds=budget.remaining_cpu(float(budget.limits["cpu_seconds"]))
            if "cpu_seconds" in budget.limits
            else None,
            memory_bytes=int(budget.limits["max_memory_bytes"])
            if "max_memory_bytes" in budget.limits
            else None,
        )
        identities = preprocessing_identity(frontend, plan, Path(endpoint["project_root"]), budget)
        profile = scanner.profiles.get(configuration["profile"])
        for selected in identities.values():
            macros = selected["macros"]
            required = {
                "__FLT_MANT_DIG__": "float",
                "__DBL_MANT_DIG__": "double",
                "__LDBL_MANT_DIG__": "long_double",
            }
            if any(
                macros.get(macro) != str(profile.document["floating_types"][name]["precision_bits"])
                for macro, name in required.items()
            ):
                snapshot["diagnostics"] = [request_error("active_type_profile_mismatch")]
                return snapshot
            architecture = "__x86_64__" if role == "source" else "__riscv"
            if macros.get(architecture) != "1":
                snapshot["diagnostics"] = [request_error("active_architecture_mismatch")]
                return snapshot
    identity = {
        "role": role,
        "configuration": configuration_id,
        "revision": endpoint["source_revision"],
        "compiler": {
            key: value for key, value in configuration["compiler"].items() if key != "sysroot"
        },
        "preprocessing": identities,
        "entity_version": "1.0",
    }
    adapted_document = request.endpoint_request(role, configuration_id)
    artifact_errors: list[Diagnostic] = []
    if "bitcode_artifact_set" in adapted_document:
        adapted_request, _ = parse_request(adapted_document, scanner.schemas)
        assert adapted_request is not None and adapted_request.bitcode_artifact_set is not None
        try:
            load_artifact_plan(
                adapted_request.bitcode_artifact_set,
                plan,
                scanner.schemas,
                source_revision=adapted_request.source_revision,
                max_bytes=int(budget.limits.get("max_bitcode_bytes", 536870912)),
            )
        except (ArtifactInputError, ArtifactNotReady) as exc:
            artifact_errors = exc.diagnostics
            adapted_document.pop("bitcode_artifact_set")
    result = scanner._scan_single(
        adapted_document,
        shared_budget=budget,
        capture=snapshot,
        cache_identity=identity,
    )
    snapshot["result"] = result
    snapshot["identity"] = semantic_digest(identity)
    snapshot["preprocessing"] = identities
    snapshot["status"] = result["scan"]["status"]
    if artifact_errors:
        snapshot["diagnostics"].extend(artifact_errors)
        snapshot["status"] = "partial" if snapshot["facts"] else "failed"
        result["extensions"][EXTENSION_ARTIFACTS]["irAnalysis"]["status"] = "failed"
    return snapshot
