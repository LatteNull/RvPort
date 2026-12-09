"""可能拒绝与确定终止的继续路径不混淆。"""
import unittest
from kb_scanner.frontends.build.cmake.flow import Continuation
from .support import command as c, project, selected


class ContinuationTests(unittest.TestCase):
    def test_join_same_conflicting_missing_and_terminated_values(self):
        flow = Continuation({'X':'old'},{'X':('old',)},False)
        flow.save(False,False,{'X':'ignored'},{})
        flow.save(None,True,{'X':'fatal'},{})
        flow.save(None,False,{'X':'new','Y':'same'},{'X':('a',)})
        flow.save(None,False,{'X':'new','Y':'same'},{'X':('b',)})
        values, origins, dead = flow.merge(False)
        self.assertEqual({'X':'new','Y':'same'},values)
        self.assertEqual(('a','b'),origins['X'])
        self.assertFalse(dead)
        self.assertTrue(flow.rejected)
        values, _, _ = flow.merge(None)
        self.assertEqual({'X':None,'Y':None},values)
        dead_flow = Continuation({'X':'old'},{},True)
        self.assertEqual(({'X':'old'},{},True),dead_flow.merge(None))

    def test_conditional_rejection_does_not_poison_independent_cpu_selection(self):
        result = project(c('option','COVERAGE','desc','OFF'),c('if','COVERAGE',line=2),
            c('message','FATAL_ERROR',line=3),c('endif',line=4),
            c('if','CMAKE_SYSTEM_PROCESSOR','STREQUAL','riscv64',line=5),
            c('add_library','rv','rv.cpp',line=6),c('else',line=7),
            c('add_library','avx','avx.cpp',line=8),c('endif',line=9))
        self.assertEqual([('rv.cpp','selected'),('avx.cpp','inactive')],selected(result,'build_source'))
        self.assertEqual([('FATAL_ERROR','unknown')],selected(result,'build_arch_constraint'))
        for record in result['CMakeLists.txt'].records:
            if record.kind == 'build_source':
                self.assertTrue(record.metadata['cmake']['possibleRejections'])
        self.assertTrue(result['CMakeLists.txt'].partial)

    def test_all_paths_terminate_and_unknown_values_stay_unknown(self):
        result = project(c('if','UNKNOWN'),c('message','FATAL_ERROR',line=2),c('else',line=3),
            c('message','FATAL_ERROR',line=4),c('endif',line=5),c('add_library','v','v.cpp',line=6))
        self.assertEqual([('v.cpp','unknown')],selected(result,'build_source'))
        for second, expected in (('a.cpp','a.cpp'),('b.cpp','${FILE}')):
            result = project(c('if','UNKNOWN'),c('set','FILE','a.cpp',line=2),c('else',line=3),
                c('set','FILE',second,line=4),c('endif',line=5),c('add_library','v','${FILE}',line=6))
            self.assertEqual(expected,selected(result,'build_source')[0][0])

    def test_path_budget_boundary_and_unknown_effects_are_conservative(self):
        commands=[]
        for i in range(3):
            commands += [c('if',f'UNKNOWN{i}',line=3*i+1),c('set','X','1',line=3*i+2),c('endif',line=3*i+3)]
        commands.append(c('add_library','v','a.cpp',line=10))
        complete = project(*commands,max_states=8)
        self.assertFalse(any('path-budget' in d for d in complete['CMakeLists.txt'].diagnostics))
        limited = project(*commands,max_states=7)
        self.assertEqual([('a.cpp','unknown')],selected(limited,'build_source'))
        self.assertIn('cmake-path-budget:8/7',limited['CMakeLists.txt'].diagnostics)
        with self.assertRaises(ValueError):
            project(max_states=0)

    def test_child_continuation_is_explicit_in_parent_and_budget_is_project_wide(self):
        extra={'child.cmake':(c('if','UNKNOWN'),c('message','FATAL_ERROR',line=2),c('endif',line=3))}
        result=project(c('include','child.cmake'),c('add_library','v','a.cpp',line=2),extra=extra)
        source=next(r for r in result['CMakeLists.txt'].records if r.kind=='build_source')
        self.assertEqual('selected',source.metadata['cmake']['continuationStatus'])
        self.assertTrue(source.metadata['cmake']['possibleRejections'][0].startswith('child.cmake:'))
        result=project(c('include','child.cmake'),c('if','SECOND',line=2),c('endif',line=3),
                       c('add_library','v','a.cpp',line=4),extra=extra,max_states=2)
        self.assertEqual([('a.cpp','unknown')],selected(result,'build_source'))
        self.assertIn('cmake-path-budget:4/2',result['CMakeLists.txt'].diagnostics)


if __name__ == '__main__':
    unittest.main()
