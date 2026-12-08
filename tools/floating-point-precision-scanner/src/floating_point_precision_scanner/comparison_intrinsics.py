"""LLVM 21 已解析 intrinsic 的有限数值摘要；不按 API 名称猜测可移植性。"""

from __future__ import annotations

import re
from collections.abc import Mapping
from typing import Any

VERSION = "llvm21-numeric-1.0"
OPERATIONS = {
    "fma": (3, "single-rounding-fused-multiply-add"),
    "fmuladd": (3, "contract-permitted-multiply-add"),
    "sqrt": (1, "square-root"),
    "fabs": (1, "absolute-value"),
    "copysign": (2, "copy-sign"),
    "minnum": (2, "minimum-number"),
    "maxnum": (2, "maximum-number"),
    "minimum": (2, "minimum-propagating-nan"),
    "maximum": (2, "maximum-propagating-nan"),
}


def numerical_intrinsic(fact: Mapping[str, Any]) -> dict[str, Any] | None:
    name = fact.get("callee")
    if not isinstance(name, str) or not name.startswith("llvm."):
        return None
    summary: dict[str, Any] = {"version": VERSION, "status": "unknown", "identity": name}
    match = re.fullmatch(
        r"llvm\.(fma|fmuladd|sqrt|fabs|copysign|minnum|maxnum|minimum|maximum)\.(v([248]|16))?f(32|64)",
        name,
    )
    if not match:
        # 受约束 intrinsic 已有独立 rounding/exception 元数据，不能套普通摘要。
        constrained = re.fullmatch(
            r"llvm\.experimental\.constrained\.(fadd|fsub|fmul|fdiv|fma|sqrt)\.f(32|64)", name
        )
        if (
            constrained
            and fact.get("constrained")
            and fact.get("rounding_mode")
            and fact.get("exception_behavior")
        ):
            operation, bits = constrained.groups()
            scalar = "float" if bits == "32" else "double"
            arity = 1 if operation == "sqrt" else 3 if operation == "fma" else 2
            if fact.get("result_type") != scalar or fact.get("operand_types") != [
                scalar
            ] * arity + ["metadata", "metadata", "ptr"]:
                return summary
            summary.update(
                status="known",
                operation=name,
                rounding=fact["rounding_mode"],
                exceptions=fact["exception_behavior"],
            )
        return summary
    operation, _, lanes, bits = match.groups()
    scalar = "float" if bits == "32" else "double"
    expected = f"<{lanes} x {scalar}>" if lanes else scalar
    arity, meaning = OPERATIONS[operation]
    operands = list(fact.get("operand_types", []))
    if operands and operands[-1] == "ptr":
        operands.pop()
    if fact.get("result_type") != expected or operands != [expected] * arity:
        return summary
    summary.update(
        status="known", operation=meaning, lanes=int(lanes or "1"), format=f"binary{bits}"
    )
    return summary
