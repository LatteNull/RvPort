"""规模驱动的隔离门禁；不用真实扫描代替单元断言。"""
import json
from pathlib import Path
from types import SimpleNamespace as NS
import tempfile
import unittest
from unittest.mock import patch
from tools import test_branch_selection_scale as scale


def row(mixed=False, **kwargs):
    return {'seconds': 1, 'peakKiB': 100, 'references': 800, 'inactive': 0 if mixed else 800,
            'configurations': [2] if mixed else [1], 'truncated': False, **kwargs}


class ScaleTests(unittest.TestCase):
    def test_fixture_contains_all_references_and_distinct_targets(self):
        with tempfile.TemporaryDirectory() as directory:
            root=Path(directory)
            for mixed in (True,False):
                source=root/str(mixed)
                scale.fixture(source,mixed)
                self.assertEqual(800,sum(p.read_text().count('_mm256_add_ps') for p in source.glob('*.cpp')))
                self.assertEqual(2,(source/'a.cpp').read_text().count('#include <cstdint>'))
                if mixed:
                    self.assertIn('SHADOW_HEADER',(source/'shadow/cstdint').read_text())
                    self.assertIn('target_include_directories(off PRIVATE shadow)',(source/'CMakeLists.txt').read_text())
                    self.assertIn('USE_RVV=0',(source/'CMakeLists.txt').read_text())
                    self.assertIn('USE_RVV=1',(source/'CMakeLists.txt').read_text())
            source=root/'conditional'
            scale.fixture(source,True,conditional=True)
            self.assertEqual(800,sum(p.read_text().count('_mm256_add_ps') for p in source.glob('*.cpp')))
            self.assertIn('OVERRIDE=1',(source/'CMakeLists.txt').read_text())
            self.assertIn('#define ALIAS A',(source/'a.cpp').read_text())
            self.assertNotIn('#if OVERRIDE',(source/'a.cpp').read_text())
            self.assertIn('#if OVERRIDE',(source/'c.cpp').read_text())

    def test_gate_rejects_missing_runs_truncation_loss_wrong_state_and_slow_result(self):
        for mixed in (True,False):
            self.assertTrue(scale.verify([row()]*3,[row(mixed)]*3,mixed)['passed'])
        self.assertTrue(scale.verify([row()]*3,[row(True,inactive=400)]*3,True,True)['passed'])
        with self.assertRaises(ValueError):scale.verify([row()]*3,[row(True)]*3,True,True)
        for rows in ([row()]*2,[row(seconds=61)]*3,[row(seconds=2.1)]*3,
                     [row(references=799)]*3,[row(peakKiB=2*1024*1024)]*3,[row(truncated=True)]*3,
                     [row(inactive=0)]*3,[row(configurations=[2])]*3):
            with self.assertRaises(ValueError):scale.verify([row()]*3,rows,False)

    def test_measure_preserves_subprocess_evidence_and_failure(self):
        with tempfile.TemporaryDirectory() as directory:
            root=Path(directory); out=root/'out'
            def run(command,**kwargs):
                self.assertEqual(90,kwargs['timeout'])
                self.assertEqual(str(root),kwargs['env']['PYTHONPATH'])
                report=Path(command[-1]);report.mkdir()
                report.joinpath('scan-result.json').write_text(json.dumps({'findings':[
                    {'fact':{'symbol':'_mm256_add_ps'},'conclusion':{'status':'inactive'},
                     'occurrences':[{}], 'evidenceChain':{'budget':{'truncated':False}}},
                    {'fact':{'symbol':'other'}}]}))
                return NS(returncode=0,stdout='{"event":"resource","maxRssKiB":123}\n',stderr='diagnostic')
            with patch.object(scale.subprocess,'run',side_effect=run):
                actual=scale.measure(root,root,out)
            self.assertEqual(1,actual['references']);self.assertEqual(123,actual['peakKiB'])
            self.assertEqual('diagnostic',(out/'stderr.log').read_text())
            with patch.object(scale.subprocess,'run',return_value=NS(returncode=2,stdout='',stderr='error')):
                with self.assertRaises(ValueError):scale.measure(root,root,root/'fail')

    def test_main_records_both_profiles_and_does_not_reuse_output(self):
        with tempfile.TemporaryDirectory() as directory:
            out=Path(directory)/'result'
            args=['scale','--baseline-root','/old','--output',str(out)]
            def measure(root,source,output):
                return row(True,inactive=400) if 'conditional' in str(source) else row('multi-tu' in str(source))
            with patch.object(scale.sys,'argv',args),patch.object(scale,'measure',side_effect=measure):
                self.assertEqual(0,scale.main())
                self.assertTrue(json.loads((out/'performance.json').read_text())['passed'])
                with self.assertRaises(FileExistsError):scale.main()
