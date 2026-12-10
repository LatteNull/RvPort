#include "vectorcalc/vectorcalc.h"

#if defined(__riscv) && defined(__riscv_v_intrinsic)
#include <riscv_vector.h>
#elif defined(__x86_64__) && defined(__AVX2__)
#include <immintrin.h>
#endif

#include <cstdint>
#include <stdexcept>

#if defined(__riscv) && defined(__riscv_v_intrinsic)
#define VECTORCALC_TARGET_RVV 1
#elif defined(__x86_64__) && defined(__AVX2__)
#define VECTORCALC_TARGET_AVX2 1
#else
#error "vectorcalc requires AVX2 (x86_64) or RVV 1.0 (riscv64) compiler support"
#endif

namespace vectorcalc {
namespace {

void validate_inputs(
    const float* left,
    const float* right,
    const float* output,
    const std::size_t count) {
    if (count == 0) {
        return;
    }
    if (left == nullptr) {
        throw std::invalid_argument("left input must not be null");
    }
    if (right == nullptr) {
        throw std::invalid_argument("right input must not be null");
    }
    if (output == nullptr) {
        throw std::invalid_argument("output must not be null");
    }
}

void validate_dot_inputs(
    const float* left,
    const float* right,
    const std::size_t count) {
    if (count == 0) {
        return;
    }
    if (left == nullptr) {
        throw std::invalid_argument("left input must not be null");
    }
    if (right == nullptr) {
        throw std::invalid_argument("right input must not be null");
    }
}

#if defined(VECTORCALC_TARGET_AVX2)
std::uint32_t maximum_cpuid_leaf() {
    std::uint32_t eax = 0;
    std::uint32_t ebx = 0;
    std::uint32_t ecx = 0;
    std::uint32_t edx = 0;
    __asm__ volatile(
        "cpuid"
        : "+a"(eax), "=b"(ebx), "=c"(ecx), "=d"(edx));
    return eax;
}
#endif

}  // namespace

void add_vectors(
    const float* left,
    const float* right,
    float* output,
    const std::size_t count) {
    validate_inputs(left, right, output, count);

#if defined(VECTORCALC_TARGET_RVV)
    std::size_t index = 0;
    while (index < count) {
        const std::size_t vl = __riscv_vsetvl_e32m4(count - index);
        const vfloat32m4_t left_values = __riscv_vle32_v_f32m4(left + index, vl);
        const vfloat32m4_t right_values = __riscv_vle32_v_f32m4(right + index, vl);
        const vfloat32m4_t result = __riscv_vfadd_vv_f32m4(left_values, right_values, vl);
        __riscv_vse32_v_f32m4(output + index, result, vl);
        index += vl;
    }
#else
    std::size_t index = 0;
    for (; index + 8 <= count; index += 8) {
        const __m256 left_values = _mm256_loadu_ps(left + index);
        const __m256 right_values = _mm256_loadu_ps(right + index);
        const __m256 result = _mm256_add_ps(left_values, right_values);
        _mm256_storeu_ps(output + index, result);
    }
    for (; index < count; ++index) {
        output[index] = left[index] + right[index];
    }
#endif
}

float dot_product(
    const float* left,
    const float* right,
    const std::size_t count) {
    validate_dot_inputs(left, right, count);

#if defined(VECTORCALC_TARGET_RVV)
    // Mirror the x86 structure exactly: a lane-strided vector accumulator
    // (VL == vlen/32 lanes, 8 lanes at VLEN 256, same as __m256), one ordered
    // horizontal reduction, then a scalar loop over the tail.
    const std::size_t vl = __riscv_vsetvlmax_e32m1();
    vfloat32m1_t accumulator = __riscv_vfmv_v_f_f32m1(0.0F, vl);
    std::size_t index = 0;
    for (; index + vl <= count; index += vl) {
        const vfloat32m1_t left_values = __riscv_vle32_v_f32m1(left + index, vl);
        const vfloat32m1_t right_values = __riscv_vle32_v_f32m1(right + index, vl);
        accumulator = __riscv_vfadd_vv_f32m1(
            accumulator,
            __riscv_vfmul_vv_f32m1(left_values, right_values, vl),
            vl);
    }

    const vfloat32m1_t seed = __riscv_vfmv_v_f_f32m1(0.0F, vl);
    const vfloat32m1_t reduced = __riscv_vfredusum_vs_f32m1_f32m1(accumulator, seed, vl);
    float result = __riscv_vfmv_f_s_f32m1_f32(reduced);
    for (; index < count; ++index) {
        result += left[index] * right[index];
    }
    return result;
#else
    __m256 accumulator = _mm256_setzero_ps();
    std::size_t index = 0;
    for (; index + 8 <= count; index += 8) {
        const __m256 left_values = _mm256_loadu_ps(left + index);
        const __m256 right_values = _mm256_loadu_ps(right + index);
        accumulator = _mm256_add_ps(
            accumulator,
            _mm256_mul_ps(left_values, right_values));
    }

    alignas(32) float lanes[8] = {};
    _mm256_store_ps(lanes, accumulator);
    float result = 0.0F;
    for (const float lane : lanes) {
        result += lane;
    }
    for (; index < count; ++index) {
        result += left[index] * right[index];
    }
    return result;
#endif
}

#if defined(VECTORCALC_TARGET_RVV)
const char* implementation_name() {
    return "riscv-rvv";
}
#else
const char* implementation_name() {
    return maximum_cpuid_leaf() > 0 ? "x86-avx2" : "x86-unknown";
}
#endif

}  // namespace vectorcalc
