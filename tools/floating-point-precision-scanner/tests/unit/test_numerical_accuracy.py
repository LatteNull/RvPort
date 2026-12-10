"""使用独立位型和精确参考检验误差方向与证据边界。"""

from __future__ import annotations

from fractions import Fraction

import pytest

from floating_point_precision_scanner.canonical import semantic_digest
from floating_point_precision_scanner.numerical_accuracy import (
    AccuracyInputError,
    decode,
    evaluate_accuracy,
    rational,
    ulp_scale,
    validate_contract,
    validate_sample_domain,
)


def contract(**values):
    return {
        "id": "sum",
        "domain": "固定单个输入",
        "input_domain": {"x": {"minimum": "1", "maximum": "1"}},
        "reference_method": "exact-rational-v1",
        "metric": "absolute",
        "tolerance": "0",
        "allowed_regression": "0",
        "nan_policy": "equal",
        "signed_zero": "equal",
        **values,
    }


def evidence(policy, source="3f800000", target="3f800001", reference=None):
    inputs = {"x": "1"}
    return {
        "identity": {"source": "x86-build", "target": "rv-build"},
        "contract_digest": semantic_digest(policy),
        "samples": [
            {
                "inputs": inputs,
                "input_digest": semantic_digest(inputs),
                "source": {"format": "binary32", "bits": source},
                "target": {"format": "binary32", "bits": target},
                "reference": reference or {"kind": "finite", "value": "1", "negative_zero": False},
            }
        ],
    }


def run(policy, document):
    return evaluate_accuracy(
        policy,
        document,
        expected_identity=document["identity"],
        trusted_digests=[semantic_digest(document)],
    )


@pytest.mark.parametrize(
    ("fmt", "bits", "value"),
    [
        ("binary16", "3c00", Fraction(1)),
        ("binary16", "8001", -Fraction(1, 2**24)),
        ("binary32", "3f800001", 1 + Fraction(1, 2**23)),
        ("binary32", "00000001", Fraction(1, 2**149)),
        ("binary64", "3ff0000000000000", Fraction(1)),
        ("binary64", "0000000000000001", Fraction(1, 2**1074)),
    ],
)
def test_exact_binary_decode(fmt, bits, value):
    assert decode({"format": fmt, "bits": bits}).value == value


def test_binary64_extreme_reference_domain():
    smallest = Fraction(1, 2**1074)
    assert rational(str(smallest)) == smallest
    assert rational(str(Fraction((2**53 - 1) * 2**971))) > 0
    policy = contract(metric="ulp", ulp_format="binary64")
    document = evidence(
        policy, reference={"kind": "finite", "value": str(smallest), "negative_zero": False}
    )
    document["samples"][0]["source"] = {"format": "binary64", "bits": "0000000000000001"}
    document["samples"][0]["target"] = {"format": "binary64", "bits": "0000000000000000"}
    result = run(policy, document)
    assert result.status == "matched" and result.samples[0]["targetError"] == "1"
    with pytest.raises(AccuracyInputError, match="reference_outside_ulp_format"):
        ulp_scale(Fraction(65505), "binary16")


@pytest.mark.parametrize(
    "domain,reason",
    [
        (None, "input_domain_missing"),
        ({}, "input_domain_missing"),
        ({"x": {"minimum": "2", "maximum": "1"}}, "input_domain_reversed"),
    ],
)
def test_invalid_numeric_domains(domain, reason):
    with pytest.raises(AccuracyInputError, match=reason):
        validate_contract(contract(input_domain=domain))


@pytest.mark.parametrize(
    "inputs,accepted",
    [
        ({"other": "1"}, False),
        ({"x": "2"}, False),
        ({"x": {"format": "binary32", "bits": "3f800000"}}, True),
        ({"x": {"format": "binary32", "bits": "7fc00000"}}, True),
        ({"x": {"format": "binary32", "bits": "7f800000"}}, True),
        ({"x": {"format": "binary32", "bits": "ff800000"}}, True),
    ],
)
def test_numeric_domain_boundaries_and_explicit_special_values(inputs, accepted):
    policy = contract(
        input_domain={
            "x": {
                "minimum": "1",
                "maximum": "1",
                "special_values": ["nan", "positive_infinity", "negative_infinity"],
            }
        }
    )
    if accepted:
        validate_sample_domain(inputs, policy)
    else:
        with pytest.raises(AccuracyInputError):
            validate_sample_domain(inputs, policy)
    if isinstance(inputs.get("x"), dict) and inputs["x"]["bits"] != "3f800000":
        policy["input_domain"]["x"].pop("special_values")
        with pytest.raises(AccuracyInputError, match="sample_outside_input_domain"):
            validate_sample_domain(inputs, policy)


def test_finite_preconditions_and_reference_integrity():
    policy = contract(
        preconditions=["finite-inputs"],
        input_domain={"x": {"minimum": "0", "maximum": "1", "special_values": ["nan"]}},
    )
    document = evidence(policy)
    sample = document["samples"][0]
    sample["inputs"]["x"] = {"format": "binary32", "bits": "7fc00000"}
    sample["input_digest"] = semantic_digest(sample["inputs"])
    with pytest.raises(AccuracyInputError, match="accuracy_precondition_violated"):
        run(policy, document)
    policy["preconditions"] = ["arbitrary-formula"]
    assert run(policy, document).reason == "unsupported_accuracy_precondition"
    policy = contract()
    document = evidence(policy)
    document["samples"][0]["reference"]["negative_zero"] = True
    with pytest.raises(AccuracyInputError, match="nonzero_negative_zero_reference"):
        run(policy, document)
    document["samples"][0]["reference"]["kind"] = "unsupported"
    with pytest.raises(AccuracyInputError, match="unsupported_reference_kind"):
        run(policy, document)


def test_evidence_sample_presence_limits_and_input_digest():
    policy = contract()
    document = evidence(policy)
    document["samples"][0]["inputs"]["x"] = "0"
    with pytest.raises(AccuracyInputError, match="accuracy_input_digest_mismatch"):
        run(policy, document)
    document["samples"] *= 10001
    with pytest.raises(AccuracyInputError, match="accuracy_samples_limit"):
        run(policy, document)
    document["samples"] = []
    with pytest.raises(AccuracyInputError, match="accuracy_samples_missing"):
        run(policy, document)


@pytest.mark.parametrize("value", ["nan", "inf", "1/0", "1e1000000", "0" * 513, 1, "1/-2", "١"])
def test_rational_rejects_unbounded_or_nonfinite(value):
    with pytest.raises(AccuracyInputError):
        rational(value)


def test_regression_improvement_and_common_error():
    policy = contract()
    result = run(policy, evidence(policy))
    assert result.status == "matched"
    assert result.samples[0]["targetError"] == "1/8388608"
    assert result.samples[0]["sourceOutsideTolerance"] is False
    assert result.samples[0]["targetOutsideTolerance"] is True
    assert run(policy, evidence(policy, "3f800001", "3f800000")).status == "not_matched"
    common = run(policy, evidence(policy, "3f800001", "3f800001"))
    assert common.status == "not_matched"
    assert common.samples[0]["sourceOutsideTolerance"] is True
    assert common.samples[0]["targetOutsideTolerance"] is True


@pytest.mark.parametrize("metric", ["relative", "ulp"])
def test_explicit_metric_and_allowed_regression(metric):
    policy = contract(metric=metric, relative_floor="1/1000", ulp_format="binary32")
    result = run(policy, evidence(policy))
    assert result.status == "matched"
    expected = "1" if metric == "ulp" else "1/8388608"
    assert result.samples[0]["targetError"] == expected
    policy["allowed_regression"] = expected
    assert run(policy, evidence(policy)).status == "not_matched"


def test_zero_sign_and_near_zero_relative_error():
    reference = {"kind": "finite", "value": "0", "negative_zero": False}
    policy = contract(signed_zero="distinct")
    assert run(policy, evidence(policy, "00000000", "80000000", reference)).status == "matched"
    policy = contract(metric="relative", relative_floor="1/1000")
    result = run(policy, evidence(policy, "00000000", "00000001", reference))
    assert Fraction(result.samples[0]["targetError"]) == Fraction(1000, 2**149)


@pytest.mark.parametrize(
    ("source", "target", "ref", "expected"),
    [
        ("7f800000", "ff800000", {"kind": "infinity", "negative": False}, "matched"),
        ("7fc00000", "7fc00001", {"kind": "nan", "negative": False}, "not_matched"),
        ("7fc00000", "3f800000", {"kind": "nan", "negative": False}, "matched"),
        (
            "7f800000",
            "3f800000",
            {"kind": "finite", "value": "1", "negative_zero": False},
            "not_matched",
        ),
    ],
)
def test_special_values(source, target, ref, expected):
    policy = contract()
    assert run(policy, evidence(policy, source, target, ref)).status == expected


def test_missing_and_untrusted_evidence():
    assert (
        evaluate_accuracy(None, None, expected_identity={}, trusted_digests=[]).reason
        == "accuracy_contract_missing"
    )
    policy = contract()
    assert (
        evaluate_accuracy(policy, None, expected_identity={}, trusted_digests=[]).reason
        == "accuracy_evidence_missing"
    )
    assert (
        evaluate_accuracy(policy, evidence(policy), expected_identity={}, trusted_digests=[]).reason
        == "accuracy_evidence_untrusted"
    )


def test_tampering_and_duplicate_samples():
    policy = contract()
    document = evidence(policy)
    with pytest.raises(AccuracyInputError, match="identity_mismatch"):
        evaluate_accuracy(
            policy, document, expected_identity={}, trusted_digests=[semantic_digest(document)]
        )
    document["contract_digest"] = "0" * 64
    with pytest.raises(AccuracyInputError, match="contract_mismatch"):
        run(policy, document)
    document = evidence(policy)
    document["samples"] *= 2
    with pytest.raises(AccuracyInputError, match="sample_identity"):
        run(policy, document)
    document = evidence(policy)
    document["samples"][0]["inputs"]["x"] = "2"
    with pytest.raises(AccuracyInputError, match="input_digest"):
        run(policy, document)


@pytest.mark.parametrize(
    "overrides",
    [
        {"metric": "mse"},
        {"nan_policy": "assume"},
        {"signed_zero": "ignore"},
        {"tolerance": "-1"},
        {"allowed_regression": "-1"},
        {"metric": "relative", "relative_floor": "0"},
        {"metric": "ulp", "ulp_format": "decimal"},
    ],
)
def test_bad_contract(overrides):
    with pytest.raises(AccuracyInputError):
        validate_contract(contract(**overrides))


def test_ulp_boundaries_and_invalid_bits():
    assert ulp_scale(Fraction(0), "binary32") == Fraction(1, 2**149)
    assert ulp_scale(Fraction(3, 4), "binary32") == Fraction(1, 2**24)
    assert ulp_scale(Fraction(-1), "binary64") == Fraction(1, 2**52)
    for fmt, bits in [("other", "00"), ("binary32", "3f8000"), ("binary32", "3F800000")]:
        with pytest.raises(AccuracyInputError):
            decode({"format": fmt, "bits": bits})
    with pytest.raises(AccuracyInputError):
        ulp_scale(Fraction(2**200), "binary32")
    with pytest.raises(AccuracyInputError):
        ulp_scale(Fraction(1), "other")
