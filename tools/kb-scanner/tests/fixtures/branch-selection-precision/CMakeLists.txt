cmake_minimum_required(VERSION 3.20)

project(VectorCalcBefore LANGUAGES CXX)

option(VECTORCALC_ENABLE_COVERAGE "Enable source-based coverage instrumentation" OFF)

if(NOT CMAKE_SYSTEM_PROCESSOR MATCHES "^(x86_64|AMD64|amd64|riscv64|RISCV64|rv64)$")
    message(FATAL_ERROR "vectorcalc supports x86_64 or riscv64 only")
endif()

if(CMAKE_SYSTEM_PROCESSOR MATCHES "riscv64|RISCV64|rv64")
    set(VECTORCALC_TARGET_RISCV64 ON)
else()
    set(VECTORCALC_TARGET_RISCV64 OFF)
endif()

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

if(VECTORCALC_ENABLE_COVERAGE)
    if(CMAKE_CXX_COMPILER_ID MATCHES "Clang")
        add_compile_options(-O0 -g -fprofile-instr-generate -fcoverage-mapping)
        add_link_options(-fprofile-instr-generate -fcoverage-mapping)
    elseif(CMAKE_CXX_COMPILER_ID STREQUAL "GNU")
        add_compile_options(-O0 -g --coverage)
        add_link_options(--coverage)
    else()
        message(FATAL_ERROR "Coverage is supported with Clang or GCC")
    endif()
endif()

add_library(vectorcalc
    src/vectorcalc.cpp
)

target_include_directories(vectorcalc
    PUBLIC
        ${CMAKE_CURRENT_SOURCE_DIR}/include
)

if(VECTORCALC_TARGET_RISCV64)
    target_compile_options(vectorcalc
        PRIVATE
            -march=rv64gcv
            -mabi=lp64d
            -ffp-contract=off
    )
else()
    target_compile_options(vectorcalc
        PRIVATE
            -mavx2
            -msse4.2
    )
endif()

add_executable(vectorcalc_demo app/main.cpp)
target_link_libraries(vectorcalc_demo PRIVATE vectorcalc)

enable_testing()

add_executable(vectorcalc_tests tests/vectorcalc_tests.cpp)
target_link_libraries(vectorcalc_tests PRIVATE vectorcalc)

add_test(NAME vectorcalc_unit_tests COMMAND vectorcalc_tests)
add_test(NAME vectorcalc_demo_smoke COMMAND vectorcalc_demo)
if(VECTORCALC_TARGET_RISCV64)
    set_tests_properties(vectorcalc_demo_smoke PROPERTIES
        PASS_REGULAR_EXPRESSION "implementation=riscv-rvv sum=72 dot=120"
    )
else()
    set_tests_properties(vectorcalc_demo_smoke PROPERTIES
        PASS_REGULAR_EXPRESSION "implementation=x86-avx2 sum=72 dot=120"
    )
endif()
