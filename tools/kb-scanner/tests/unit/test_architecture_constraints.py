"""架构必要条件隔离单元；不依赖或探测编译器。"""
import unittest
from dataclasses import replace
from kb_scanner.analyzers.architecture_constraints import ARCHES, UNKNOWN, ConstraintEnvironment, possible, merge
from kb_scanner.analyzers.macro_state import MacroState, join, evaluate
from kb_scanner.analyzers.branch_selection import bind_branch_selection
from kb_scanner.core import AnalysisSnapshot
from tests.unit.test_branch_selection import local, terminal
from tests.unit.test_macro_session import event, definition, branch


class ArchitectureConstraintTests(unittest.TestCase):
    def test_identity_constraints_never_supply_compiler_values(self):
        env = ConstraintEnvironment()
        for token, family in (('__x86_64__','x86_64'), ('__i386__','x86'), ('__aarch64__','arm64'), ('__riscv','riscv64')):
            yes, no = possible(f'defined({token})',env)[0]
            self.assertIn(family,yes)
            self.assertEqual(ARCHES,no)
            self.assertIsNone(evaluate(f'defined({token})',env).value)
        self.assertEqual(UNKNOWN,possible('defined(__AVX2__)',env)[0])
        self.assertEqual(UNKNOWN,possible('defined(__riscv_v_intrinsic)',env)[0])
        self.assertEqual({},env)

    def test_boolean_bounds_do_not_turn_necessary_into_sufficient(self):
        env = ConstraintEnvironment()
        for expression, excluded in (('defined(__x86_64__) && FEATURE',True),
                                    ('defined(__x86_64__) || FEATURE',False),
                                    ('!defined(__x86_64__)',False),
                                    ('(defined(__x86_64__) && defined(__riscv))',True),
                                    ('0',True),('1',False),('0x10',False),('010',False)):
            self.assertEqual(excluded,'riscv64' not in possible(expression,env)[0][0],expression)
        self.assertEqual(ARCHES,possible('!defined(__x86_64__)',env)[0][0])

    def test_explicit_values_aliases_undef_and_redefinitions(self):
        env = ConstraintEnvironment({'A':MacroState(True,'B','a'), 'B':MacroState(True,'defined(__x86_64__)','b')})
        result, origins = possible('A',env)
        self.assertNotIn('riscv64',result[0])
        self.assertEqual(('a','b'),origins)
        env['B'] = MacroState(True,'1','new')
        self.assertEqual(ARCHES,possible('A',env)[0][0])
        env['B'] = MacroState(False,None,'undef')
        self.assertFalse(possible('defined(B)',env)[0][0])
        self.assertEqual(ARCHES,possible('defined(A)',env)[0][0])
        env['__x86_64__'] = MacroState(True,'1','external')
        self.assertEqual(ARCHES,possible('defined(__x86_64__)',env)[0][0])

    def test_missing_sources_opaque_headers_and_cycles_stay_unknown(self):
        env = ConstraintEnvironment({'X':MacroState(None,None,'unknown'),
                                     'A':MacroState(True,'A','cycle'),
                                     'FN':MacroState(True,'1','fn',function_like=True),
                                     'EMPTY':MacroState(True,None,'empty')})
        for expression in ('defined(X)','X','A','FN','EMPTY'):
            self.assertEqual(UNKNOWN,possible(expression,env)[0])
        opaque = env.invalidate({})
        self.assertEqual(UNKNOWN,possible('defined(__x86_64__)',opaque)[0])
        self.assertFalse(env.opaque)

    def test_malformed_expression_and_formula_limits(self):
        for text in ('', 'defined()', 'defined(1)', 'defined(A', '(A', '(A B)', 'A == 2', 'A B', 'sizeof(int)', 'defined A)', '-', '@'):
            env = ConstraintEnvironment()
            self.assertEqual(UNKNOWN,possible(text,env)[0],text)
            self.assertIn('architecture-expression-unsupported',env.diagnostics)
        env = ConstraintEnvironment()
        self.assertEqual(UNKNOWN,possible('A && B',env,node_limit=2)[0])
        self.assertTrue(env.diagnostics)
        self.assertEqual((ARCHES,frozenset()),possible('1',env,node_limit=1)[0])
        env = ConstraintEnvironment({f'A{i}':MacroState(True,f'A{i+1}',str(i)) for i in range(35)})
        self.assertEqual(UNKNOWN,possible('A0',env)[0])
        self.assertEqual((33,32),env.diagnostics['architecture-depth-budget'])

    def test_join_preserves_guarded_sources_and_missing_is_not_undef(self):
        base = ConstraintEnvironment({'A':MacroState(False,None,'undef')})
        x86 = base.fork(frozenset(('x86_64',)),'guard')
        x86['A'] = MacroState(True,'1','def')
        other = base.copy()
        result = merge([x86,other],join([x86,other]))
        (yes,no), origins = possible('defined(A)',result)
        self.assertEqual(frozenset(('x86_64',)),yes)
        self.assertEqual(ARCHES,no)
        self.assertEqual(('def','guard','undef'),origins)
        self.assertIsNone(evaluate('defined(A)',result).value)
        missing = ConstraintEnvironment()
        self.assertEqual(ARCHES,possible('defined(A)',merge([x86,missing],join([x86,missing])))[0][0])

    def test_nested_join_empty_regions_and_alternative_limit(self):
        first = ConstraintEnvironment({'A':MacroState(True,'1','a')})
        second = first.fork(frozenset(),'dead')
        joined = merge([first,second],join([first,second]))
        again = merge([joined],join([joined]))
        self.assertEqual(1,len(again['A'].alternatives))
        self.assertEqual(ARCHES,possible('A',again)[0][0])
        alternatives = [ConstraintEnvironment({'A':MacroState(True,str(i),str(i))}) for i in range(65)]
        accepted = merge(alternatives[:64],join(alternatives[:64]))
        self.assertEqual(64,len(accepted['A'].alternatives))
        rejected = merge(alternatives,join(alternatives))
        self.assertEqual(UNKNOWN,possible('A',rejected)[0])
        self.assertEqual((65,64),rejected.diagnostics['architecture-alternative-budget'])
        self.assertEqual(1,len(merge([first]*65,join([first]*65))['A'].alternatives))

    def test_branch_session_propagates_conditional_definition_with_known_initial_state(self):
        items = (event('undef','macro_expansion','#undef A',1,macroUndefName='A'),
                 branch('arch','preproc_if','defined(__x86_64__) && defined(__AVX2__)',2,start=20,end=50),
                 *definition('A','1',3),
                 branch('use-if','preproc_if','defined(A)',6,start=60,end=90),
                 event('use','inline_asm','cpuid',7))
        graph,_ = bind_branch_selection(local(items),AnalysisSnapshot(),target_arch='riscv64')
        edge = terminal(graph)[0]
        self.assertEqual('inactive',edge.status)
        self.assertEqual('architecture-constraints-v1',edge.metadata['branchSelection']['architectureConstraint']['policyVersion'])
        # 已提供项目来源范围不增加假想外部定义；实际覆盖仍保留。
        for prefix, expected in (((), 'inactive'), (definition('A','1',1), 'selected')):
            graph,_ = bind_branch_selection(local((*prefix,*items[1:])),AnalysisSnapshot(),target_arch='riscv64')
            self.assertEqual(expected,terminal(graph)[0].status)

    def test_direct_constraints_include_taint_and_target_isolation(self):
        guarded = (branch('if','preproc_if','defined(__x86_64__)',2,start=20),event('use','call_expression','AVX',3))
        for target, prefix, expected in (('riscv64',(), 'inactive'), ('x86_64',(),'unknown'),
                                        ('unknown',(),'unknown'),
                                        ('riscv64',(event('head','include','<missing.h>',1),),'unknown')):
            graph,_ = bind_branch_selection(local((*prefix,*guarded)),AnalysisSnapshot(),target_arch=target)
            self.assertEqual(expected,terminal(graph)[0].status)
        bad = replace(guarded[0],metadata={**guarded[0].metadata,'structureComplete':False})
        graph,_ = bind_branch_selection(local((bad,guarded[1])),AnalysisSnapshot(),target_arch='riscv64')
        self.assertEqual('unknown',terminal(graph)[0].status)

    def test_constraint_diagnostics_and_explicit_inactive_branch(self):
        graph,diagnostics = bind_branch_selection(local((branch('if','preproc_if','sizeof(int)',1),
            event('use','inline_asm','asm',2))),AnalysisSnapshot(),target_arch='riscv64')
        self.assertTrue(any('architecture-expression-unsupported' in d.code for d in diagnostics))
        self.assertEqual('unknown',terminal(graph)[0].status)
        graph,_ = bind_branch_selection(local((branch('if','preproc_if','0',1),
            event('use','inline_asm','asm',2))),AnalysisSnapshot(),target_arch='riscv64')
        self.assertEqual('inactive',terminal(graph)[0].status)

    def test_formula_threshold_and_incomplete_graph_cannot_certify_exclusion(self):
        env=ConstraintEnvironment()
        self.assertEqual((ARCHES,frozenset()),possible(' || '.join(['1']*2048),env)[0])
        self.assertFalse(env.diagnostics)
        self.assertEqual(UNKNOWN,possible(' || '.join(['1']*2049),env)[0])
        self.assertEqual((4097,4096),env.diagnostics['architecture-formula-budget'])
        original=AnalysisSnapshot()
        graph,diagnostics=bind_branch_selection(local((
            branch('if','preproc_if',' || '.join(['1']*2049),1),
            event('use','inline_asm','cpuid',2))),original,target_arch='riscv64')
        self.assertEqual(original,graph)
        self.assertTrue(any(d.code=='branch-selection.budget' for d in diagnostics))

    def test_unknown_recipe_and_ordered_architecture_override_are_not_guessed(self):
        from tests.unit.test_build_macro_binding import facts
        items=(branch('if','preproc_if','defined(__x86_64__)',4,start=40),
               event('use','inline_asm','cpuid',5))
        for flags, expected in (('-D__x86_64__=1 -U__x86_64__','inactive'),
                                ('-U__x86_64__ -D__x86_64__=1','selected')):
            graph,_=bind_branch_selection(facts(items,flags=flags),AnalysisSnapshot(),target_arch='riscv64')
            self.assertEqual(expected,terminal(graph)[0].status)
        graph,_=bind_branch_selection(facts(items,recipe='cc $(UNKNOWN) -c x.cpp'),
                                      AnalysisSnapshot(),target_arch='riscv64')
        self.assertEqual('unknown',terminal(graph)[0].status)
