"""候选合同隔离单元：不调用 parser、数据库或模型。"""
import unittest
import json
from pathlib import Path
from kb_scanner.projection.candidates import category, counts, legacy_conclusion, valid


def conclusion(status='complete', severity='high', actionable=True, blocking=False, **extra):
    return dict(status=status, severity=severity, actionable=actionable, blocking=blocking, **extra)


class CandidateSelectionTests(unittest.TestCase):
    def test_shared_backend_consumer_fixture(self):
        fixture = json.loads((Path(__file__).parents[1] / 'fixtures/kb-candidate-contract.json').read_text())
        items = []
        for group in fixture['groups']:
            item = {**group['evidence'], 'status':group['evidence']['conclusionStatus'], 'severity':group['severity']}
            self.assertEqual(group['view'], category(item))
            items.extend([item] * group['repeat'])
        self.assertEqual({**fixture['expected'], 'policyVersion':fixture['policyVersion']}, counts(items))

    def test_known_and_unknown_contract(self):
        excluded = conclusion('inactive', 'info', False, archReachability='inactive')
        hint = conclusion('complete', 'info', False, archReachability='unknown')
        for item, expected in ((excluded, 'EXCLUDED'), (hint, 'HINTS'),
                               (conclusion(severity='low'), 'CANDIDATES'),
                               (conclusion('partial', actionable=False), 'CANDIDATES'),
                               (conclusion('unknown'), 'CANDIDATES'),
                               (conclusion('ambiguous'), 'CANDIDATES')):
            self.assertEqual(expected, category(item))
        items = [excluded] * 4 + [conclusion('partial')] * 17 + [conclusion('unknown')] * 4 + [hint]
        self.assertEqual(dict(policyVersion='kb-candidate-v1', raw=26, candidates=21, excluded=4,
                              hints=1, uncertain=21, blocking=0), counts(items))
        self.assertEqual(0, counts([])['raw'])

    def test_missing_invalid_and_conflicting_fields(self):
        base = conclusion('inactive', actionable=False)
        for key, values in {'actionable': [None, 'false', 0, [], {}],
                            'blocking': [None, 'false', 0, True],
                            'severity': [None, 'HIGH', 'bogus', [], {}],
                            'archReachability': ['selected','reachable','unknown','ambiguous','partial']}.items():
            for value in values:
                with self.subTest(key=key, value=value):
                    item = {**base, key:value}
                    self.assertFalse(valid(item))
                    self.assertEqual('CANDIDATES', category(item))
                    self.assertEqual(1, counts([item])['uncertain'])
        self.assertEqual('CANDIDATES', category({}))
        self.assertEqual(1, counts([conclusion(blocking=True)])['blocking'])
        self.assertEqual(0, counts([conclusion()])['uncertain'])

    def test_legacy_projection_keeps_field_shape(self):
        for kind, expected in (('inactive','EXCLUDED'), ('guarded','EXCLUDED'), ('hint','HINTS'), ('issue','CANDIDATES')):
            raw = dict(finding_type=kind, severity='info', is_actionable=False, is_blocking=False, arch_reachability='inactive')
            original = dict(raw)
            self.assertEqual(expected, category(legacy_conclusion(raw)))
            self.assertEqual(original, raw)
        self.assertEqual('CANDIDATES', category(legacy_conclusion({})))
