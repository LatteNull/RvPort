"""摘要严格绑定 LLVM 名称、重载位宽、参数及约束元数据。"""

import pytest

from floating_point_precision_scanner.comparison_intrinsics import numerical_intrinsic


@pytest.mark.parametrize(
    "name,result,operands,operation",
    [
        ("llvm.fma.f64", "double", ["double"] * 3, "single-rounding-fused-multiply-add"),
        (
            "llvm.fmuladd.v8f32",
            "<8 x float>",
            ["<8 x float>"] * 3 + ["ptr"],
            "contract-permitted-multiply-add",
        ),
        ("llvm.sqrt.f32", "float", ["float", "ptr"], "square-root"),
        ("llvm.minimum.f64", "double", ["double", "double", "ptr"], "minimum-propagating-nan"),
    ],
)
def test_exact_scalar_and_vector_summaries(name, result, operands, operation):
    value = numerical_intrinsic({"callee": name, "result_type": result, "operand_types": operands})
    assert value["status"] == "known" and value["operation"] == operation


@pytest.mark.parametrize(
    "fact",
    [
        {"callee": "llvm.riscv.vfadd.unknown"},
        {"callee": "llvm.fma.f80", "result_type": "x86_fp80"},
        {"callee": "llvm.fma.f64", "result_type": "double", "operand_types": ["double"]},
        {"callee": "llvm.fma.f64", "result_type": "float", "operand_types": ["double"] * 3},
        {"callee": "llvm.experimental.constrained.unknown.f64", "constrained": True},
    ],
)
def test_unknown_operations_and_overload_mismatch_remain_unknown(fact):
    assert numerical_intrinsic(fact)["status"] == "unknown"


def test_api_names_without_resolved_llvm_identity_are_not_semantics():
    for name in (None, "_mm256_add_ps", "user_fma", "sqrt"):
        assert numerical_intrinsic({"callee": name}) is None


@pytest.mark.parametrize("opcode,arity", [("fadd", 2), ("sqrt", 1), ("fma", 3)])
def test_constrained_operations_require_metadata_and_matching_signature(opcode, arity):
    fact = {
        "callee": f"llvm.experimental.constrained.{opcode}.f64",
        "constrained": True,
        "result_type": "double",
        "operand_types": ["double"] * arity + ["metadata", "metadata", "ptr"],
        "rounding_mode": "round.dynamic",
        "exception_behavior": "fpexcept.strict",
    }
    assert numerical_intrinsic(fact)["status"] == "known"
    fact["operand_types"] = []
    assert numerical_intrinsic(fact)["status"] == "unknown"
    fact.pop("rounding_mode")
    assert numerical_intrinsic(fact)["status"] == "unknown"
