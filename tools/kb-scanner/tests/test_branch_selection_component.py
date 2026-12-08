"""真实 CLI 的引用分支合同；单元覆盖率不计此层。"""
import json
from pathlib import Path
import tempfile
import unittest

from kb_scanner.cli import main

ROOT = Path(__file__).resolve().parents[1]


class BranchSelectionComponentTests(unittest.TestCase):
    def scan(self, files, *, version=None, inactive=True):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)/'source'
            root.mkdir()
            for path, content in files.items():
                file = root/path
                file.parent.mkdir(parents=True,exist_ok=True)
                file.write_text(content,encoding='utf-8')
            output = Path(directory)/'output'
            args = ['scan','--input',str(root),'--rules',str(ROOT/'rulesets/riscv-porting'),
                    '--output',str(output)]
            if inactive:
                args.append('--include-inactive-branches')
            if version:
                args += ['--schema-version',version]
            self.assertEqual(0,main(args))
            self.assertEqual({'scan-result.json','scan-report.html','scan.log'},{p.name for p in output.iterdir()})
            report = json.loads((output/'scan-result.json').read_text())
            self.assertTrue((output/'scan.log').read_text())
            return report

    def intrinsic(self, report):
        return next(f for f in report['findings'] if f['fact']['symbol']=='_mm256_add_ps')

    def test_direct_local_and_cmake_exclusion_through_default_cli(self):
        for files in (
            {'x.cpp':'#if defined(__x86_64__)\nvoid f(){_mm256_add_ps(a,b);}\n#endif\n'},
            {'x.cpp':'#define USE_RVV 1\n#if USE_RVV\nvoid f(){}\n#else\nvoid f(){_mm256_add_ps(a,b);}\n#endif\n'},
            {'CMakeLists.txt':'add_library(demo x.cpp)\ntarget_compile_definitions(demo PRIVATE USE_RVV=1)\n',
             'x.cpp':'#if USE_RVV\nvoid f(){}\n#else\nvoid f(){_mm256_add_ps(a,b);}\n#endif\n'}):
            with self.subTest(files=files):
                report = self.scan(files)
                finding = self.intrinsic(report)
                self.assertEqual('inactive',finding['conclusion']['status'],finding)
                self.assertFalse(finding['conclusion']['actionable'])
                self.assertFalse(finding['conclusion']['blocking'])
                self.assertTrue(finding['conclusion']['suggestion_en'])
                self.assertTrue(finding['evidenceChain']['steps'])
                # V2 保留原事实，inactive 由消费者筛选；开关不应把它改回待修复。
                self.assertEqual('inactive', self.intrinsic(self.scan(files,inactive=False))['conclusion']['status'])

    def test_active_unknown_and_missing_include_remain_visible(self):
        for prefix in ('#define USE_RVV 0\n', '', '#define USE_RVV 1\n#include <unknown.h>\n'):
            report = self.scan({'x.cpp':prefix+'#if USE_RVV\n#else\nvoid f(){_mm256_add_ps(a,b);}\n#endif\n'})
            finding = self.intrinsic(report)
            self.assertNotEqual('inactive',finding['conclusion']['status'])

    def test_possible_cmake_rejection_preserves_cpu_selection(self):
        cmake = ('option(COVERAGE "coverage" OFF)\nif(COVERAGE)\nmessage(FATAL_ERROR coverage)\nendif()\n'
                 'if(CMAKE_SYSTEM_PROCESSOR STREQUAL riscv64)\nadd_library(v rvv.cpp)\nelse()\n'
                 'add_library(v avx.cpp)\ntarget_compile_options(v PRIVATE -mavx2)\nendif()\n')
        report = self.scan({'CMakeLists.txt':cmake,'rvv.cpp':'int portable;\n',
                            'avx.cpp':'void f(){_mm256_add_ps(a,b);}\n'})
        self.assertEqual('inactive',self.intrinsic(report)['conclusion']['status'])
        self.assertTrue(report['diagnostics'])

    def test_explicit_active_architecture_macro_and_multi_target_are_retained(self):
        source='#define __x86_64__ 1\n#if __x86_64__\nvoid f(){_mm256_add_ps(a,b);}\n#endif\n'
        self.assertNotEqual('inactive',self.intrinsic(self.scan({'x.cpp':source}))['conclusion']['status'])
        source='#if USE_RVV\n#else\nvoid f(){_mm256_add_ps(a,b);}\n#endif\n'
        cmake=('add_library(a x.cpp)\ntarget_compile_definitions(a PRIVATE USE_RVV=1)\n'
               'add_library(b x.cpp)\ntarget_compile_definitions(b PRIVATE USE_RVV=0)\n')
        finding=self.intrinsic(self.scan({'x.cpp':source,'CMakeLists.txt':cmake}))
        self.assertNotEqual('inactive',finding['conclusion']['status'])
        self.assertEqual({'selected','inactive'},{o['selectionStatus'] for o in finding['occurrences']})
        self.assertEqual(2,len(finding['occurrences']))

    def test_local_header_recovery_vector_asm_and_v1_contract(self):
        files={'settings.h':'#define USE_RVV 1\n',
               'x.cpp':'#include <unknown.h>\n#include "settings.h"\n#if USE_RVV\n#else\n'
                       '__m256 f(){asm volatile("cpuid");return _mm256_add_ps(a,b);}\n#endif\n'}
        report=self.scan(files)
        finding=self.intrinsic(report)
        self.assertEqual('inactive',finding['conclusion']['status'])
        self.assertTrue(all(o['selectionStatus']=='inactive' for o in finding['occurrences']))
        vector=next(f for f in report['findings'] if f['fact']['symbol']=='__m256')
        self.assertEqual('inactive',vector['conclusion']['status'])
        symbols={s.get('symbol') for s in finding['evidenceChain']['steps']}
        self.assertIn('USE_RVV',symbols)
        v1=self.scan(files,version='1.0')
        item=next(f for f in v1['findings'] if f['symbol']=='_mm256_add_ps')
        self.assertEqual('inactive',item['arch_reachability'])
        self.assertFalse(item['is_blocking'])

    def test_target_and_march_do_not_supply_missing_feature_macro(self):
        source='#if defined(__riscv_v_intrinsic)\n#else\nvoid f(){_mm256_add_ps(a,b);}\n#endif\n'
        for files in ({'x.cpp':source},{'x.cpp':source,'CMakeLists.txt':
                'add_library(a x.cpp)\ntarget_compile_options(a PRIVATE -march=rv64gcv)\n'}):
            self.assertNotEqual('inactive',self.intrinsic(self.scan(files))['conclusion']['status'])

    def test_single_recipe_does_not_fabricate_configuration_conflict(self):
        fixture=ROOT/'tests/fixtures/source-evidence-chain'
        report=self.scan({p.relative_to(fixture).as_posix():p.read_text()
                          for p in fixture.rglob('*') if p.is_file()})
        self.assertEqual(2,len(report['findings']))
        for finding in report['findings']:
            self.assertNotIn('configuration_conflict',finding['evidenceChain']['reasonCodes'])
        macro=next(f for f in report['findings'] if f['fact']['symbol']=='defined(USE_AVX2)')
        self.assertTrue(any(e['kind']=='defines' for e in macro['evidenceChain']['edges']))

    def test_project_include_path_and_indirect_rvv_guard(self):
        cmake = ('add_library(v src/x.cpp)\n'
                 'target_include_directories(v PUBLIC ${CMAKE_CURRENT_SOURCE_DIR}/include)\n'
                 'target_compile_options(v PRIVATE -march=rv64gcv)\n')
        source = ('#include "vectorcalc/config.h"\n'
                  '#if defined(__riscv_v_intrinsic)\n#define TARGET_RVV 1\n'
                  '#elif defined(__AVX2__)\n#define TARGET_AVX 1\n#endif\n'
                  '#if defined(TARGET_RVV)\nvoid f(){}\n#else\n'
                  '__m256 f(){return _mm256_add_ps(a,b);}\n#endif\n')
        for definitions, excluded in (('', False),
                ('#define __riscv_v_intrinsic 1\n', True),
                ('#undef __riscv_v_intrinsic\n#define __AVX2__ 1\n', False)):
            report = self.scan({'CMakeLists.txt':cmake, 'src/x.cpp':source,
                               'include/vectorcalc/config.h':definitions})
            for symbol in ('__m256','_mm256_add_ps'):
                finding=next(f for f in report['findings'] if f['fact']['symbol']==symbol)
                self.assertEqual(excluded, finding['conclusion']['status']=='inactive',finding)
                if not definitions:
                    self.assertFalse(finding['conclusion']['blocking'],finding)
                    self.assertIn(finding['conclusion']['status'], ('partial','unknown'))


if __name__ == '__main__':
    unittest.main()
