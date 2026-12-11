#include <immintrin.h>
#include <vector>
#include <string>
#include <stdexcept>

__m256 add_vectors(__m256 left, __m256 right) {
    return _mm256_add_ps(left, right);
}

int standard_library(const std::vector<int>& values) {
    if (values.empty()) throw std::runtime_error(std::string("empty input"));
    return values.front();
}
