from __future__ import annotations

import json
import hashlib
import unittest

from kb_scanner.projection.v2.renderers import render_json, render_html, render_html_chunks
from .support import report


class SerializerTests(unittest.TestCase):
    def test_chunked_html_preserves_reviewed_candidate_layout_hashes(self):
        value = report()
        # 审校差异：原始数/候选数双语标题，以及默认展开候选、折叠审计分组。
        # 文章内容保持原义；test_renderers 另断言分组归属、escaping 和原始 JSON 次序。
        hashes = {0: 'e824e4446d06866d9b1f473a7a83febd83d29d89978946f5c94642801e61addb',
                  1: 'd7e743e44d31d311ee0e4789202f9434a9ff652870163938c5d3987ec0caa7f3',
                  3: '183e52892f18b4b27fb5514ac6340e869faeda8b7f53d8d8705af6114ed76d3b'}
        for count, expected in hashes.items():
            updated = value.model_copy(update={'findings': value.findings * count})
            chunks = list(render_html_chunks(updated))
            self.assertEqual(count + (4 if count else 2), len(chunks))
            self.assertEqual(expected, hashlib.sha256(b''.join(chunks)).hexdigest())
            self.assertEqual(b''.join(chunks), render_html(updated))

    def test_incremental_findings_match_original_wire_bytes_including_extensions(self):
        from unittest.mock import patch
        value = report()
        for count in (0, 1, 3):
            updated = value.model_copy(update={'findings': value.findings * count,
                'extensions': {'org.rvport.kb-scanner.test': {'null': None, '中文': '测试', 'items': [2, 1]}}})
            expected = (json.dumps(updated.model_dump(mode='json', exclude_none=True),
                ensure_ascii=False, sort_keys=True, separators=(',', ':')) + '\n').encode()
            original = type(updated).model_dump
            def guarded(model, *args, **kwargs):
                self.assertEqual({'findings'}, kwargs.get('exclude'))
                return original(model, *args, **kwargs)
            with patch.object(type(updated), 'model_dump', guarded):
                self.assertEqual(expected, render_json(updated))

    def test_json_is_compact_unicode_deterministic_and_newline_terminated(self):
        value = report()
        first = render_json(value)
        second = render_json(value)
        self.assertEqual(first, second)
        self.assertTrue(first.endswith(b"\n"))
        self.assertNotIn(b"\\u", first)
        self.assertEqual("2.0", json.loads(first)["schemaVersion"])
        self.assertNotIn(b'"trace"', first)
