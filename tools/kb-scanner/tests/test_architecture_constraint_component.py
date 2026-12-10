"""真实 parser/CLI 的架构约束合同；不代替隔离单元覆盖率。"""
import unittest
from pathlib import Path
from tests import test_branch_selection_component as component


def vector_source(prefix):
    lines = [''] * 68
    for number, text in {1:prefix, 12:'#if defined(__riscv) && defined(__riscv_v_intrinsic)',
        13:'#define VECTORCALC_TARGET_RVV 1', 14:'#elif defined(__x86_64__) && defined(__AVX2__)',
        15:'#define VECTORCALC_TARGET_AVX2 1',16:'#else',17:'#error "requires AVX2 or RVV"',18:'#endif',
        57:'#if defined(VECTORCALC_TARGET_AVX2)',58:'unsigned maximum_cpuid_leaf() {',
        59:'unsigned eax=0,ebx=0,ecx=0,edx=0;',63:'__asm__ volatile(',64:'"cpuid"',
        65:': "+a"(eax), "=b"(ebx), "=c"(ecx), "=d"(edx));',66:'return eax;',67:'}',68:'#endif'}.items():
        lines[number-1] = text
    return '\n'.join(lines) + '\n'


class ArchitectureConstraintComponentTests(unittest.TestCase):
    scan = component.BranchSelectionComponentTests.scan

    def test_vectorcalc_retains_exactly_sixteen_fallback_candidates(self):
        root=Path(__file__).parent/'fixtures/branch-selection-precision'
        files={p.relative_to(root).as_posix():p.read_text() for p in root.rglob('*') if p.is_file()}
        report=self.scan(files)
        candidates=[f for f in report['findings'] if f['conclusion']['status'] in ('partial','unknown')]
        expected={(92,'__m256'),(92,'_mm256_loadu_ps'),(93,'__m256'),(93,'_mm256_loadu_ps'),
                  (94,'__m256'),(94,'_mm256_add_ps'),(95,'_mm256_storeu_ps'),
                  (133,'__m256'),(133,'_mm256_setzero_ps'),(136,'__m256'),(136,'_mm256_loadu_ps'),
                  (137,'__m256'),(137,'_mm256_loadu_ps'),(138,'_mm256_add_ps'),(140,'_mm256_mul_ps'),(144,'_mm256_store_ps')}
        self.assertEqual(expected,{(f['fact']['primaryLocation']['span']['start']['line'],f['fact']['symbol']) for f in candidates})
        counts=report['summary']['extensions']['org.rvport.kb-scanner.candidate-selection']
        self.assertEqual(16,counts['candidates'])
        self.assertEqual(0,counts['blocking'])
        self.assertTrue(all(f['conclusion']['status']=='partial' for f in candidates))
        self.assertEqual(counts['raw'],sum(counts[k] for k in ('candidates','excluded','hints')))

    def test_condition_flag_and_test_registration_noise_preserves_rvv_else_candidates(self):
        source=vector_source('#include <cstdint>') + '''
void fallback() {
#if defined(VECTORCALC_TARGET_RVV)
    rvv();
#else
    __m256 a = _mm256_loadu_ps(p);
    _mm256_storeu_ps(p, a);
#endif
}
'''
        files={'src/vectorcalc.cpp':source,
               'tests/vectorcalc_tests.cpp':'int main(){return 0;}\n',
               'CMakeLists.txt':'add_library(v src/vectorcalc.cpp)\ntarget_compile_options(v PRIVATE -march=rv64gcv)\n'
                   'enable_testing()\nadd_executable(vectorcalc_tests tests/vectorcalc_tests.cpp)\n'
                   'add_test(NAME vectorcalc_unit_tests COMMAND vectorcalc_tests)\n'}
        report=self.scan(files)
        guard=next(f for f in report['findings'] if f['fact']['symbol']=='defined(VECTORCALC_TARGET_AVX2)')
        self.assertEqual('inactive',guard['conclusion']['status'])
        self.assertFalse(any(e['fromStepId']==e['toStepId'] for e in guard['evidenceChain']['edges']))
        flag=next(f for f in report['findings'] if f['fact']['symbol']=='-march=rv64gcv')
        self.assertEqual(('complete','info',False),(flag['conclusion']['status'],flag['conclusion']['severity'],flag['conclusion']['actionable']))
        self.assertFalse(any(f['conclusion']['findingType']=='test_selection_unknown' for f in report['findings']))
        for symbol in ('__m256','_mm256_loadu_ps','_mm256_storeu_ps'):
            finding=next(f for f in report['findings'] if f['fact']['symbol']==symbol)
            self.assertEqual('partial',finding['conclusion']['status'])
        del files['CMakeLists.txt']
        files['CMakeLists.txt']='add_executable(vectorcalc_tests tests/vectorcalc_tests.cpp)\n'
        unknown=self.scan(files)
        self.assertTrue(any(f['conclusion']['findingType']=='test_selection_unknown' for f in unknown['findings']))
        v1=self.scan({'x.cpp':vector_source('#include <cstdint>')},version='1.0')
        # V1 的架构条件没有 symbol；使用真实行号识别同一守卫。
        guards=[f for f in v1['findings'] if f['line']==57]
        self.assertTrue(guards)
        self.assertTrue(all(f['arch_reachability']=='inactive' for f in guards))

    def test_known_headers_and_project_scope_differ_from_actual_unknown_inputs(self):
        for prefix, expected in (('#undef VECTORCALC_TARGET_AVX2','inactive'),
                                 ('#include <cstdint>','inactive'), ('','inactive'),
                                 ('#include <vendor_config.h>','partial'),
                                 ('#define VECTORCALC_TARGET_AVX2 1','partial')):
            report = self.scan({'src/vectorcalc.cpp':vector_source(prefix)})
            finding = next(f for f in report['findings'] if 'cpuid' in f['fact']['symbol'])
            self.assertEqual(expected,finding['conclusion']['status'],finding['conclusion'])
            guard = next(f for f in report['findings'] if f['fact']['symbol']=='defined(VECTORCALC_TARGET_AVX2)')
            self.assertEqual(expected=='inactive',guard['conclusion']['status']=='inactive')
            span = finding['fact']['primaryLocation']['span']
            self.assertEqual((63,65),(span['start']['line'],span['end']['line']))
            if expected == 'inactive':
                self.assertFalse(finding['conclusion']['actionable'])
                self.assertFalse(finding['conclusion']['blocking'])
                uses=finding['fact']['extensions']['org.rvport.kb-scanner.branch-selection']['uses']
                self.assertTrue(uses[0]['architectureConstraints'])
            else:
                self.assertTrue(finding['conclusion']['actionable'])
        # 同一输入始终保留真实特性未知，不能把 #error 宣称为实际编译失败。
        self.assertTrue(all(f['conclusion']['reason'] != 'compiler-execution-failed' for f in report['findings']))

    def test_external_override_and_unknown_target_inputs_do_not_disappear(self):
        source = vector_source('')
        report = self.scan({'src/vectorcalc.cpp':source,'CMakeLists.txt':
            'add_library(v src/vectorcalc.cpp)\ntarget_compile_definitions(v PRIVATE VECTORCALC_TARGET_AVX2=1)\n'})
        finding=next(f for f in report['findings'] if 'cpuid' in f['fact']['symbol'])
        self.assertNotEqual('inactive',finding['conclusion']['status'])

    def test_original_header_structure_has_scoped_architecture_exclusion(self):
        lines = vector_source('#include "vectorcalc/vectorcalc.h"').splitlines()
        lines[2:7] = ['#if defined(__riscv) && defined(__riscv_v_intrinsic)',
                      '#include <riscv_vector.h>', '#elif defined(__x86_64__) && defined(__AVX2__)',
                      '#include <immintrin.h>', '#endif']
        lines[8:10] = ['#include <cstdint>', '#include <stdexcept>']
        report = self.scan({'src/vectorcalc.cpp':'\n'.join(lines)+'\n',
            'include/vectorcalc/vectorcalc.h':'#pragma once\n#include <cstddef>\nvoid add_vectors();\n',
            'CMakeLists.txt':'add_library(v src/vectorcalc.cpp)\ntarget_include_directories(v PRIVATE include)\n'})
        finding = next(f for f in report['findings'] if 'cpuid' in f['fact']['symbol'])
        self.assertEqual('inactive',finding['conclusion']['status'])
        self.assertFalse(finding['conclusion']['actionable'])
        self.assertFalse(finding['conclusion']['blocking'])
        self.assertFalse(any(d['code']=='branch-selection.macro-include-unresolved' for d in report['diagnostics']))
        scope=finding['fact']['extensions']['org.rvport.kb-scanner.branch-selection']['uses'][0]['inputScopes'][0]
        self.assertEqual('known-header-scope-v1',scope['policyVersion'])
        self.assertIn('cstddef',{h['header'] for h in scope['headers']})
        self.assertEqual(63,finding['fact']['primaryLocation']['span']['start']['line'])

    def test_project_header_shadow_and_unknown_include_are_not_whitelisted(self):
        for shadow in ('#define VECTORCALC_TARGET_AVX2 1\n', '#include <vendor_config.h>\n'):
            report=self.scan({'src/vectorcalc.cpp':vector_source('#include <cstdint>'),
                'include/cstdint':shadow,
                'CMakeLists.txt':'add_library(v src/vectorcalc.cpp)\ntarget_include_directories(v PRIVATE include)\n'})
            finding=next(f for f in report['findings'] if 'cpuid' in f['fact']['symbol'])
            self.assertNotEqual('inactive',finding['conclusion']['status'])
            scopes=finding['fact']['extensions']['org.rvport.kb-scanner.branch-selection']['uses'][0]['inputScopes']
            self.assertTrue(any(h['headerKind']=='project' and h['header']=='cstdint' for s in scopes for h in s['headers']))
        report=self.scan({'x.cpp':'#include <immintrin.h>\n'})
        self.assertTrue(any(f['fact']['symbol']=='immintrin.h' and f['conclusion']['status']!='inactive' for f in report['findings']))

    def test_mixed_targets_and_typed_references_preserve_candidate_partition(self):
        source = ('#if OVERRIDE\n#define A 1\n#else\n#undef A\n#endif\n'
                  '#if defined(__x86_64__) && defined(__AVX2__)\n#define A 1\n#endif\n'
                  '#define ALIAS A\n#if ALIAS\n__m256 f(){return _mm256_add_ps(a,b);}\n#endif\n')
        files={'x.cpp':source, 'CMakeLists.txt':'add_library(closed x.cpp)\n'
            'target_compile_definitions(closed PRIVATE OVERRIDE=0)\nadd_library(external x.cpp)\n'
            'target_compile_definitions(external PRIVATE OVERRIDE=1)\n'}
        report=self.scan(files)
        mixed={f['fact']['symbol']:f for f in report['findings'] if f['fact']['symbol'] in ('__m256','_mm256_add_ps')}
        self.assertEqual({'__m256','_mm256_add_ps'},set(mixed))
        for finding in mixed.values():
            self.assertNotEqual('inactive',finding['conclusion']['status'])
            self.assertEqual({'inactive','selected'},{o['selectionStatus'] for o in finding['occurrences']})
        closed_files={'x.cpp':source.replace('#if OVERRIDE','#if 0')}
        closed=self.scan(closed_files)
        for symbol in mixed:
            finding=next(f for f in closed['findings'] if f['fact']['symbol']==symbol)
            self.assertEqual('inactive',finding['conclusion']['status'])
        v1=self.scan(closed_files,version='1.0')
        for symbol in mixed:
            finding=next(f for f in v1['findings'] if f['symbol']==symbol)
            self.assertEqual('inactive',finding['arch_reachability'])
            self.assertFalse(finding['is_actionable'])
        for output in (closed,report):
            counts=output['summary']['extensions']['org.rvport.kb-scanner.candidate-selection']
            self.assertEqual(len(output['findings']),counts['raw'])
            self.assertEqual(counts['raw'],sum(counts[k] for k in ('candidates','excluded','hints')))
