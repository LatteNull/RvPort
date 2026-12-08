"""V1/V2 共用的宏输入范围展示，不改变候选资格。"""
import html
import json
from ..core.metadata import to_json_compatible


def scope_lines(extension):
    scopes = {}
    for use in (extension or {}).get('org.rvport.kb-scanner.branch-selection', {}).get('uses', ()):
        for scope in use.get('inputScopes', ()):
            text = json.dumps(to_json_compatible(scope), ensure_ascii=False, sort_keys=True)
            scopes[text] = text
    return tuple('宏输入范围 / Macro input scope: ' + text for text in sorted(scopes))


def render_scope(extension):
    lines = scope_lines(extension)
    return '<details><summary>分析输入范围 / Analysis input scope</summary><pre>' + html.escape('\n'.join(lines)) + '</pre></details>' if lines else ''
