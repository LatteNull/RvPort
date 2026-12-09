"""请求 2.0 的独立数值比较规则合同。旧请求默认集合不受影响。"""

from .canonical import semantic_digest

COMPARISON_RULE_VERSION = "2.0"
COMPARISON_RULES = (
    "fma-contraction",
    "long-double-abi",
    "unsafe-fp-optimization",
    "x87-excess-precision",
    "floating-environment",
    "mixed-precision-conversion",
    "fragile-fp-comparison",
    "reduction-reassociation",
    "math-library-variance",
    "numerical-accuracy-regression",
)
DEPENDENCIES = {
    "fma-contraction": ("paired-expression", "dual-build-faithful-ir", "rounding-points"),
    "long-double-abi": ("paired-interface", "dual-active-type-profile"),
    "unsafe-fp-optimization": (
        "paired-computation",
        "dual-effective-options",
        "dual-build-faithful-ir",
    ),
    "x87-excess-precision": (
        "paired-evaluation-chain",
        "dual-build-faithful-ir",
        "storage-boundaries",
    ),
    "floating-environment": ("paired-state-region", "dual-environment", "dual-build-faithful-ir"),
    "mixed-precision-conversion": ("paired-conversion", "dual-active-type-profile"),
    "fragile-fp-comparison": ("paired-predicate", "dual-build-faithful-ir", "special-values"),
    "reduction-reassociation": (
        "paired-recurrence",
        "dual-build-faithful-ir",
        "accumulation-types",
    ),
    "math-library-variance": ("paired-call", "dual-library-numerical-contract"),
    "numerical-accuracy-regression": (
        "paired-input-output",
        "accuracy-contract",
        "trusted-reference",
        "dual-validation-evidence",
    ),
}
COMPARISON_REGISTRY = tuple(
    {
        "code": code,
        "version": COMPARISON_RULE_VERSION,
        "analysisMode": "cross_architecture",
        "dependencies": list(DEPENDENCIES[code]),
        "assessmentScope": "comparison-candidate",
        "defaultEnabled": True,
    }
    for code in COMPARISON_RULES
)
COMPARISON_REGISTRY_DIGEST = semantic_digest(COMPARISON_REGISTRY)
