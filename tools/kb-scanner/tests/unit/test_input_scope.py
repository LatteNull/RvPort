"""范围说明的格式共享与转义隔离单元。"""
import unittest
from dataclasses import replace
from types import SimpleNamespace as NS
from kb_scanner.projection.input_scope import scope_lines, render_scope
from kb_scanner.projection.v2.branch_selection import BranchSelectionProjection
from kb_scanner.projection.v2.renderers import render_html, render_log
from tests.unit.schema_v2_projection.support import report


class InputScopeTests(unittest.TestCase):
    def test_empty_deduplicated_and_escaped(self):
        self.assertEqual((),scope_lines({}))
        self.assertEqual((),scope_lines(None))
        self.assertEqual('',render_scope({}))
        scope={'policyVersion':'known-header-scope-v1','headers':[{'header':'<vendor&.h>','description':'未知','description_en':'Unknown'}]}
        ext={'org.rvport.kb-scanner.branch-selection':{'uses':[{'inputScopes':[scope,scope]},{}]}}
        self.assertEqual(1,len(scope_lines(ext)))
        self.assertIn('宏输入范围 / Macro input scope',scope_lines(ext)[0])
        self.assertIn('&lt;vendor&amp;.h&gt;',render_scope(ext))
        self.assertNotIn('<vendor&.h>',render_scope(ext))

    def test_real_renderer_consumes_scope(self):
        value=report()
        scope={'policyVersion':'known-header-scope-v1','headers':[],'description':'输入范围','description_en':'Input scope'}
        ext={'org.rvport.kb-scanner.branch-selection':{'uses':[{'inputScopes':[scope]}]}}
        finding=value.findings[0].model_copy(update={'fact':value.findings[0].fact.model_copy(update={'extensions':ext})})
        value=value.model_copy(update={'findings':(finding,)})
        self.assertIn('输入范围',render_html(value).decode())
        self.assertIn('known-header-scope-v1',render_log(value).decode())
