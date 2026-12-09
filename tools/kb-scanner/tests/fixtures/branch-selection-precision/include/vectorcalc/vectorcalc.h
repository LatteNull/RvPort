#pragma once
#include <cstddef>
namespace vectorcalc {
void add_vectors(const float*, const float*, float*, std::size_t);
float dot_product(const float*, const float*, std::size_t);
const char* implementation_name();
}
