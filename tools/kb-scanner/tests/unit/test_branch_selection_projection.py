"""配置视图及 V2 对接使用内存证据、替身源码读取器。"""
from dataclasses import replace
from pathlib import Path
from types import SimpleNamespace as NS
from unittest.mock import Mock
import unittest

from kb_scanner.projection.v2.branch_selection import BranchSelectionProjection
from kb_scanner.projection.v2.mapper import V2FindingMapper
from kb_scanner.projection.v2.chain import EvidenceChainBuilder
from kb_scanner.projection.v2.index import SnapshotIndex
from tests.unit.schema_v2_projection.support import graph, report


def effect(eid, name, active):
    return {'configuration':name,'branchSelection':{'terminal':True,'evidenceId':eid,
        'occurrence':name,'translationUnit':'x.cpp','active':active,'reasonCodes':()}}


class BranchProjectionTests(unittest.TestCase):
    def test_architecture_constraint_provenance_is_preserved_once(self):
        data = effect('e','target',False)
        data['branchSelection']['architectureConstraint'] = {'policyVersion':'architecture-constraints-v1',
            'targetArchitecture':'riscv64','allowedArchitectures':['x86_64'],'conditionEvidenceIds':['define','guard'],
            'description':'必要条件冲突','description_en':'Conflicting necessary conditions'}
        data['branchSelection']['inputScope'] = {'policyVersion':'known-header-scope-v1','headers':[]}
        view = BranchSelectionProjection([NS(metadata=data),NS(metadata=data)])
        constraints = view.uses['e']['target']['architectureConstraints']
        self.assertEqual(1,len(constraints))
        self.assertEqual(['define','guard'],constraints[0]['conditionEvidenceIds'])
        self.assertEqual([{'policyVersion':'known-header-scope-v1','headers':[]}],list(view.uses['e']['target']['inputScopes']))

    def test_configs_include_states_and_bounded_bilingual_explanation(self):
        relations=[NS(metadata=effect('e',name,state)) for name,state in (('one',False),('two',True),('three',None))]
        relations += [NS(metadata={}),NS(metadata={'branchSelection':{'terminal':False}})]
        view=BranchSelectionProjection(relations)
        self.assertEqual(('one','three','two'),view.configurations('e'))
        self.assertEqual(['inactive','unknown','selected'],[v['selectionStatus'] for v in view.uses['e'].values()])
        extension=view.extension('e',limit=2)['org.rvport.kb-scanner.branch-selection']
        self.assertEqual(3,extension['totalUses'])
        self.assertTrue(extension['truncated'])
        self.assertTrue(extension['uses'][0]['description_en'])
        self.assertEqual({},view.extension('missing'))
        view=BranchSelectionProjection([NS(metadata=effect('e','same',True)),NS(metadata=effect('e','same',False))])
        self.assertEqual('unknown',view.uses['e']['same']['selectionStatus'])

    def test_mapper_and_chain_preserve_distinct_configuration_occurrences(self):
        values=list(graph(Path('/synthetic')))
        eid=values[3].evidence[0].id
        edges=values[5].relations
        values[5]=replace(values[5],relations=tuple(replace(r,metadata={**r.metadata,**effect(eid,'target-'+str(i),bool(i))})
                                                   for i,r in enumerate(edges)))
        index=SnapshotIndex.build(values[2],values[3],values[4],values[5],values[6],values[7],values[8])
        source=Mock(project=Mock(return_value=report().findings[0].fact.primaryLocation))
        chain=Mock(build=Mock(return_value=report().findings[0].evidenceChain))
        finding=V2FindingMapper(index,chain,source).map(values[7])[0]
        self.assertEqual(len(edges),len(finding.occurrences))
        self.assertEqual('inactive',finding.occurrences[0].selectionStatus)
        self.assertIn('org.rvport.kb-scanner.branch-selection',finding.fact.extensions)
        builder=EvidenceChainBuilder(index,values[2],source)
        actual=builder.build(values[7].classifications[0],anchor_id=eid)
        self.assertTrue(actual.steps)

    def test_v1_mapper_and_renderers_keep_scoped_evidence(self):
        from kb_scanner.projection.mapper import CompatibilityMapper
        from kb_scanner.projection.renderers import render_html, render_log
        values=list(graph(Path('/synthetic')))
        eid=values[3].evidence[0].id
        data=effect(eid,'project',False)
        data['branchSelection']['inputScope']={'policyVersion':'known-header-scope-v1','headers':[{'header':'cstdint'}]}
        values[5]=replace(values[5],relations=tuple(replace(r,metadata={**r.metadata,**data}) for r in values[5].relations))
        payload=CompatibilityMapper().map(*values)
        uses=payload['findings'][0]['trace']['branchSelection']['org.rvport.kb-scanner.branch-selection']['uses']
        self.assertEqual('known-header-scope-v1',uses[0]['inputScopes'][0]['policyVersion'])
        self.assertIn('known-header-scope-v1',render_html(payload).decode())
        self.assertIn('known-header-scope-v1',render_log(payload).decode())
