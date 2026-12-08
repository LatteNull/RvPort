"""按显式合同复算双端样本误差；所有有限数值运算使用精确有理数。"""

from __future__ import annotations

import re
from collections.abc import Mapping, Sequence
from dataclasses import dataclass
from fractions import Fraction
from typing import Any

from .canonical import semantic_digest

FORMATS = {"binary16": (5, 10), "binary32": (8, 23), "binary64": (11, 52)}


class AccuracyInputError(ValueError):
    """结构合法但数值、身份或完整性不满足合同。"""


@dataclass(frozen=True)
class BinaryValue:
    kind: str
    negative: bool
    value: Fraction | None


@dataclass(frozen=True)
class AccuracyResult:
    status: str
    reason: str
    samples: tuple[Mapping[str, Any], ...] = ()


def rational(value: str) -> Fraction:
    """有界十进制/有理数输入，避免隐式 float 舍入与无界整数解析。"""
    if not isinstance(value, str) or not re.fullmatch(
        r"[+-]?[0-9]{1,512}(?:\.[0-9]{1,512}|/[1-9][0-9]{0,511})?", value
    ):
        raise AccuracyInputError("invalid_rational")
    return Fraction(value)


def decode(value: Mapping[str, Any]) -> BinaryValue:
    format_name = value.get("format")
    if format_name not in FORMATS:
        raise AccuracyInputError("unsupported_binary_format")
    exponent_bits, fraction_bits = FORMATS[str(format_name)]
    width = 1 + exponent_bits + fraction_bits
    bits = value.get("bits")
    if not isinstance(bits, str) or not re.fullmatch(rf"[0-9a-f]{{{width // 4}}}", bits):
        raise AccuracyInputError("invalid_binary_bits")
    integer = int(bits, 16)
    negative = bool(integer >> (width - 1))
    exponent = (integer >> fraction_bits) & ((1 << exponent_bits) - 1)
    fraction = integer & ((1 << fraction_bits) - 1)
    if exponent == (1 << exponent_bits) - 1:
        return BinaryValue("nan" if fraction else "infinity", negative, None)
    bias = (1 << (exponent_bits - 1)) - 1
    significand = fraction + ((1 << fraction_bits) if exponent else 0)
    power = (exponent or 1) - bias - fraction_bits
    exact = Fraction(significand) * Fraction(2) ** power
    return BinaryValue("finite", negative, -exact if negative else exact)


def ulp_scale(reference: Fraction, format_name: str) -> Fraction:
    """ULP 为参考值所在二进制 binade 的间距，次正规区采用固定最小间距。"""
    if format_name not in FORMATS:
        raise AccuracyInputError("unsupported_ulp_format")
    exponent_bits, fraction_bits = FORMATS[format_name]
    bias = (1 << (exponent_bits - 1)) - 1
    minimum = 1 - bias
    magnitude = abs(reference)
    exponent = minimum
    if magnitude:
        exponent = magnitude.numerator.bit_length() - magnitude.denominator.bit_length()
        if magnitude < Fraction(2) ** exponent:
            exponent -= 1
    maximum = (Fraction(2) - Fraction(2) ** -fraction_bits) * Fraction(2) ** bias
    if magnitude > maximum:
        raise AccuracyInputError("reference_outside_ulp_format")
    return Fraction(2) ** (max(exponent, minimum) - fraction_bits)


def _error(
    value: BinaryValue, reference: BinaryValue, contract: Mapping[str, Any]
) -> Fraction | None:
    # None 是与参考特殊值语义不兼容的误差，严格大于所有有限误差。
    if reference.kind == "nan":
        return Fraction(0) if value.kind == "nan" and contract["nan_policy"] == "equal" else None
    if reference.kind == "infinity":
        return (
            Fraction(0)
            if value.kind == "infinity" and value.negative == reference.negative
            else None
        )
    if value.value is None or reference.value is None:
        return None
    if (
        value.value == reference.value == 0
        and value.negative != reference.negative
        and contract["signed_zero"] == "distinct"
    ):
        return None
    difference = abs(value.value - reference.value)
    if contract["metric"] == "absolute":
        return difference
    if contract["metric"] == "relative":
        floor = rational(contract["relative_floor"])
        return difference / max(abs(reference.value), floor)
    if contract["metric"] == "ulp":
        return difference / ulp_scale(reference.value, contract["ulp_format"])
    raise AccuracyInputError("unsupported_error_metric")


def validate_contract(contract: Mapping[str, Any]) -> None:
    if contract.get("metric") not in {"absolute", "relative", "ulp"}:
        raise AccuracyInputError("unsupported_error_metric")
    if contract.get("nan_policy") not in {"equal", "reject"}:
        raise AccuracyInputError("invalid_nan_policy")
    if contract.get("signed_zero") not in {"equal", "distinct"}:
        raise AccuracyInputError("invalid_zero_policy")
    for key in ("tolerance", "allowed_regression"):
        if rational(contract[key]) < 0:
            raise AccuracyInputError("negative_error_threshold")
    if contract["metric"] == "relative" and rational(contract["relative_floor"]) <= 0:
        raise AccuracyInputError("invalid_relative_floor")
    if contract["metric"] == "ulp" and contract["ulp_format"] not in FORMATS:
        raise AccuracyInputError("unsupported_ulp_format")
    domain = contract.get("input_domain")
    if not isinstance(domain, Mapping) or not domain:
        raise AccuracyInputError("input_domain_missing")
    for limits in domain.values():
        if rational(limits["minimum"]) > rational(limits["maximum"]):
            raise AccuracyInputError("input_domain_reversed")


def validate_sample_domain(inputs: Mapping[str, Any], contract: Mapping[str, Any]) -> None:
    domain = contract["input_domain"]
    if inputs.keys() != domain.keys():
        raise AccuracyInputError("sample_input_parameters_mismatch")
    for name, raw in inputs.items():
        limits = domain[name]
        value = (
            decode(raw)
            if isinstance(raw, Mapping)
            else BinaryValue("finite", str(raw).startswith("-"), rational(raw))
        )
        special = (
            "nan"
            if value.kind == "nan"
            else ("negative_infinity" if value.negative else "positive_infinity")
            if value.kind == "infinity"
            else None
        )
        if special:
            if special not in limits.get("special_values", []):
                raise AccuracyInputError("sample_outside_input_domain")
        elif value.value is None or not rational(limits["minimum"]) <= value.value <= rational(
            limits["maximum"]
        ):
            raise AccuracyInputError("sample_outside_input_domain")


def evaluate_accuracy(
    contract: Mapping[str, Any] | None,
    evidence: Mapping[str, Any] | None,
    *,
    expected_identity: Mapping[str, Any],
    trusted_digests: Sequence[str],
) -> AccuracyResult:
    """可信摘要由调用方的不可变请求固定，不能由附件自行声明可信。"""
    if contract is None:
        return AccuracyResult("unknown", "accuracy_contract_missing")
    validate_contract(contract)
    if any(item != "finite-inputs" for item in contract.get("preconditions", [])):
        return AccuracyResult("unknown", "unsupported_accuracy_precondition")
    if evidence is None:
        return AccuracyResult("unknown", "accuracy_evidence_missing")
    if semantic_digest(evidence) not in trusted_digests:
        return AccuracyResult("unknown", "accuracy_evidence_untrusted")
    if evidence.get("identity") != expected_identity:
        raise AccuracyInputError("accuracy_identity_mismatch")
    if evidence.get("contract_digest") != semantic_digest(contract):
        raise AccuracyInputError("accuracy_contract_mismatch")
    samples = evidence.get("samples")
    if not isinstance(samples, list) or not samples:
        raise AccuracyInputError("accuracy_samples_missing")
    if len(samples) > 10000:
        raise AccuracyInputError("accuracy_samples_limit")
    seen: set[str] = set()
    observations: list[Mapping[str, Any]] = []
    any_regression = False
    tolerance = rational(contract["tolerance"])
    allowed = rational(contract["allowed_regression"])
    for sample in sorted(samples, key=lambda item: str(item.get("input_digest"))):
        digest = sample.get("input_digest")
        if (
            not isinstance(digest, str)
            or not re.fullmatch("[a-f0-9]{64}", digest)
            or digest in seen
        ):
            raise AccuracyInputError("accuracy_sample_identity_invalid")
        seen.add(digest)
        if semantic_digest(sample["inputs"]) != digest:
            raise AccuracyInputError("accuracy_input_digest_mismatch")
        validate_sample_domain(sample["inputs"], contract)
        if "finite-inputs" in contract.get("preconditions", []) and any(
            isinstance(value, Mapping) and decode(value).kind != "finite"
            for value in sample["inputs"].values()
        ):
            raise AccuracyInputError("accuracy_precondition_violated")
        reference_data = sample["reference"]
        if reference_data["kind"] == "finite":
            number = rational(reference_data["value"])
            reference = BinaryValue("finite", reference_data["negative_zero"] or number < 0, number)
            if reference_data["negative_zero"] and number:
                raise AccuracyInputError("nonzero_negative_zero_reference")
        elif reference_data["kind"] in {"nan", "infinity"}:
            reference = BinaryValue(reference_data["kind"], reference_data["negative"], None)
        else:
            raise AccuracyInputError("unsupported_reference_kind")
        source = _error(decode(sample["source"]), reference, contract)
        target = _error(decode(sample["target"]), reference, contract)
        regression = source is not None and (target is None or target - source > allowed)
        any_regression |= regression
        observations.append(
            {
                "inputDigest": digest,
                "sourceError": str(source) if source is not None else "incompatible",
                "targetError": str(target) if target is not None else "incompatible",
                "sourceOutsideTolerance": source is None or source > tolerance,
                "targetOutsideTolerance": target is None or target > tolerance,
                "regression": regression,
            }
        )
    return AccuracyResult(
        "matched" if any_regression else "not_matched",
        "observed_accuracy_regression" if any_regression else "no_observed_accuracy_regression",
        tuple(observations),
    )
