"""已知头与项目宏范围的隔离单元，不调用编译器或真实 SDK。"""
from dataclasses import replace
import tempfile
from pathlib import Path
import unittest
from unittest.mock import patch

from kb_scanner.normalization.known_headers import architecture_headers, header_kind, project_owned, VERSION
from kb_scanner.analyzers.macro_session import MacroSession
from kb_scanner.analyzers.macro_state import MacroState, evaluate
from kb_scanner.analyzers.branch_selection import bind_branch_selection
from kb_scanner.core import Entity, AnalysisSnapshot, stable_id
from tests.unit.test_macro_session import event, definition, branch
from tests.unit.test_branch_selection import local, terminal


def guarded(prefix=(), name='PROJECT_AVX'):
    return (*prefix, branch('arch','preproc_if','defined(__x86_64__) && defined(__AVX2__)',4,start=40,end=70),
            *definition(name,'1',5), branch('use-if','preproc_if',f'defined({name})',8,start=80,end=110),
            event('use','inline_asm','cpuid',9))


class KnownHeaderTests(unittest.TestCase):
    def tearDown(self):
        architecture_headers.cache_clear()

    def test_precise_names_and_existing_architecture_assets(self):
        from kb_scanner.frontends.cpp.workspace import language_candidates_for_path
        self.assertEqual(('c','cpp'), language_candidates_for_path('inc/cstdint'))
        self.assertEqual((), language_candidates_for_path('inc/cstdint', ('python',)))
        for name in ('cstddef','cstdint','stdexcept','stdint.h','assert.h','vector'):
            self.assertEqual('standard',header_kind(name))
        for name in ('immintrin.h','xmmintrin.h','riscv_vector.h'):
            self.assertEqual('architecture',header_kind(name))
        for name in ('vendor/stdint.h','CSTDINT','vendor.h','../stdint.h','<cstdint>'):
            self.assertEqual('unknown',header_kind(name))

    def test_asset_failure_and_invalid_entries_never_expand_trust(self):
        for payload in ('[]','{"headers":{}}','invalid','{"headers":[5,"../fake.h","ok.h"]}'):
            architecture_headers.cache_clear()
            with patch('pathlib.Path.read_text',return_value=payload):
                result=architecture_headers()
                self.assertNotIn('../fake.h',result)
                self.assertNotIn(5,result)
                self.assertEqual('ok.h' in result,'ok.h' in payload)
        architecture_headers.cache_clear()
        with patch('pathlib.Path.read_text',side_effect=OSError('unavailable')):
            self.assertEqual(frozenset(('riscv_vector.h',)),architecture_headers())

    def test_library_reserved_and_unowned_names_are_not_project_initial_states(self):
        for name in (None,'','0BAD','_APP','APP__X','__AVX2__','INT64_MAX','assert','NDEBUG','EOF','atomic_load','WEOF','RSIZE_MAX','malloc','customMacro'):
            self.assertFalse(project_owned(name),name)
        self.assertTrue(project_owned('VECTORCALC_TARGET_AVX2'))
        self.assertTrue(project_owned('PROJECT_SWITCH'))
        for name in ('__AVX2__','INT64_MAX','assert','UNKNOWN'):
            items=(branch('if','preproc_if',f'defined({name})',1),event('use','inline_asm','cpuid',2))
            graph,_=bind_branch_selection(local(items),AnalysisSnapshot(),target_arch='riscv64')
            self.assertEqual('unknown',terminal(graph)[0].status)

    def test_standard_headers_preserve_conditional_project_origins_without_undef(self):
        for head in ('cstddef','cstdint','stdexcept','immintrin.h','riscv_vector.h'):
            graph,diagnostics=bind_branch_selection(local(guarded((event('h','include',f'<{head}>',1),))),AnalysisSnapshot(),target_arch='riscv64')
            edge=terminal(graph)[0]
            self.assertEqual('inactive',edge.status,head)
            scope=edge.metadata['branchSelection']['inputScope']
            self.assertEqual(VERSION,scope['policyVersion'])
            self.assertEqual(('PROJECT_AVX',),scope['projectMacros'])
            self.assertEqual(head,scope['headers'][0]['header'])
            graph,_=bind_branch_selection(local((*guarded(),event('after','include',f'<{head}>',7))),AnalysisSnapshot(),target_arch='riscv64')
            self.assertEqual('inactive',terminal(graph)[0].status)
            self.assertFalse(diagnostics)
            self.assertTrue(all('undef' not in e.name for e in graph.entities))

    def test_unknown_header_invalidates_before_and_after_definition(self):
        for items in (guarded((event('h','include','<vendor.h>',1),)),
                      (*guarded()[:-2],event('h','include','<vendor.h>',7),*guarded()[-2:])):
            graph,diagnostics=bind_branch_selection(local(items),AnalysisSnapshot(),target_arch='riscv64')
            edge=terminal(graph)[0]
            self.assertEqual('unknown',edge.status)
            head=edge.metadata['branchSelection']['inputScope']['headers'][0]
            self.assertEqual(('vendor.h','unknown'),(head['header'],head['headerKind']))
            self.assertTrue(any('macro-include-unresolved' in d.code for d in diagnostics))

    def test_project_shadow_and_target_search_order(self):
        source=Entity(stable_id('cpp'),'source_file','x.cpp')
        header=Entity(stable_id('header'),'source_file','inc/cstdint')
        items=(event('h','include','<cstdint>',1),*definition('PROJECT_AVX','1',1,subject='header'))
        session=MacroSession(items,{'x.cpp':source,'inc/cstdint':header})
        session.include_directories=('inc',)
        env=session.run(source,{},lambda *a:None)
        self.assertTrue(evaluate('defined(PROJECT_AVX)',env).truth)
        self.assertEqual('project',next(iter(session.header_records.values()))['headerKind'])
        self.assertEqual(('PROJECT_AVX',),session.supplied_project_macros(source))
        session.include_directories=()
        self.assertEqual((),session.supplied_project_macros(source))
        for roots in ((None,'inc'),('..','inc'),('missing',)*65):
            session.include_directories=roots
            self.assertIsNone(session.resolve_include(source,'<cstdint>'))
            self.assertTrue(session.include_blocked)

    def test_real_project_shadow_missing_parser_unreadable_and_symlink(self):
        source=Entity(stable_id('cpp'),'source_file','x.cpp')
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp); (root/'cstdint').write_text('#define PROJECT_AVX 1')
            session=MacroSession((),{'x.cpp':source},source_root=root)
            session.include_directories=('.',)
            self.assertIsNone(session.resolve_include(source,'<cstdint>'))
            self.assertTrue(session.include_blocked)
            header=Entity(stable_id('head'),'source_file','cstdint'); session.files['cstdint']=header
            self.assertEqual(header,session.resolve_include(source,'<cstdint>'))
            with patch('pathlib.Path.open',side_effect=OSError('unreadable')):
                self.assertIsNone(session.resolve_include(source,'<cstdint>'))
                self.assertTrue(session.include_blocked)
            (root/'cstdint').unlink(); (root/'cstdint').symlink_to(root.parent/'elsewhere')
            self.assertIsNone(session.resolve_include(source,'<cstdint>'))
            self.assertTrue(session.include_blocked)
            (root/'cstdint').unlink()
            self.assertIsNone(session.resolve_include(source,'<cstdint>'))
            self.assertTrue(session.include_blocked)
            del session.files['cstdint']
            self.assertIsNone(session.resolve_include(source,'<cstdint>'))
            self.assertFalse(session.include_blocked)

    def test_scope_discovery_cycle_and_limits_are_bounded(self):
        source=Entity(stable_id('cpp'),'source_file','x.cpp')
        items=(*definition('PROJECT_X','1',1),event('self','include','"x.cpp"',2))
        session=MacroSession(items,{'x.cpp':source})
        self.assertEqual(('PROJECT_X',),session.supplied_project_macros(source))
        session.include_limit=0
        self.assertEqual((),session.supplied_project_macros(source))

    def test_scope_header_budget_and_invalid_path_do_not_skip_unknown(self):
        source=Entity(stable_id('cpp'),'source_file','x.cpp')
        items=tuple(event('h'+str(i),'include','<cstdint>',i+1) for i in range(129))
        session=MacroSession(items,{'x.cpp':source})
        session.run(source,{'A':MacroState(True,'1','a')},lambda *a:None)
        self.assertIn('macro-header-scope-budget',session.reasons)
        session=MacroSession((event('h','include','BAD',1,includeSpelling='BAD'),),{'x.cpp':source})
        session.run(source,{},lambda *a:None)
        self.assertEqual('incomplete',next(iter(session.header_records.values()))['projectSearch'])
        self.assertEqual('BAD',next(iter(session.header_records.values()))['header'])

    def test_explicit_override_and_unknown_recipe_preserve_alternatives(self):
        from tests.unit.test_build_macro_binding import facts
        for flags,recipe in (('-DPROJECT_AVX=1',None),('', 'cc @missing.rsp -c x.cpp')):
            kwargs={'flags':flags} if recipe is None else {'recipe':recipe}
            graph,_=bind_branch_selection(facts(guarded(),**kwargs),AnalysisSnapshot(),target_arch='riscv64')
            self.assertNotEqual('inactive',terminal(graph)[0].status)
        graph,_=bind_branch_selection(local(guarded(name='INT64_MAX')),AnalysisSnapshot(),target_arch='riscv64')
        self.assertEqual('unknown',terminal(graph)[0].status)

    def test_missing_explicit_argument_evidence_cannot_be_treated_as_absent(self):
        from tests.unit.test_build_macro_binding import facts
        value=facts(guarded(),flags='-DPROJECT_AVX=1')
        value=replace(value,evidence=tuple(e for e in value.evidence if e.metadata.get('sourceChain',{}).get('role')!='argument'))
        graph,_=bind_branch_selection(value,AnalysisSnapshot(),target_arch='riscv64')
        self.assertNotEqual('inactive',terminal(graph)[0].status)
