"""本地模型夹具的输入、故障窗口与 HTTP 分支，不连接真实模型。"""
import importlib.util
import io
import json
from pathlib import Path
import sys
from types import SimpleNamespace
from unittest.mock import Mock, patch
import pytest

sys.path.insert(0, str(Path(__file__).parents[1] / 'fixtures'))
import report_ai_diagnostics_model as model


def test_avx_inputs_are_distinct_source_locations_and_bounded():
    files = model.avx_sources()
    assert len(files) == 100
    assert len(set(files.values())) == 100
    assert all('_mm256_add_ps' in value for value in files.values())
    for value in (0, 1001):
        with pytest.raises(ValueError):
            model.avx_sources(value)


def test_real_dsh_tool_contract_and_failure_recovery_window():
    state = model.State()
    request = {'tools': [{'function': {'name': 'bash'}}], 'messages': [{'role': 'user', 'content': 'output/results.jsonl'}]}
    code, events = state.respond(request)
    assert code == 200
    args = json.loads(events[0]['choices'][0]['delta']['tool_calls'][0]['function']['arguments'])
    assert args['description'] and args['timeoutMs'] == 120000
    assert 'input/reader.jar' in args['command']
    state.control({'mode': 'recover', 'failAfter': 1})
    assert state.respond({'messages': [{'role': 'tool', 'content': 'FIXTURE_TOOL_COMPLETE'}]})[0] == 200
    assert state.snapshot()['completed'] == 1
    assert state.respond(request) == (503, None)
    state.control({'release': True})
    assert state.respond(request)[0] == 200
    state.control({'mode': 'auth'})
    assert state.respond(request) == (401, None)
    state.control({'mode': 'service', 'failAfter': 0})
    assert state.respond(request) == (503, None)
    state.control({})
    assert state.snapshot()['requests'] == 0
    for invalid in ({'mode': 'unknown'}, {'failAfter': -1}, {'failAfter': 101}, {'failAfter': '1'}):
        with pytest.raises(ValueError):
            state.control(invalid)


def test_codex_reasoning_two_tool_turns_and_guard_limit_fixture():
    state = model.State()
    state.control({'reasoning': True})
    request = {'tools': [{'function': {'name': 'exec_command'}}],
               'messages': [{'role': 'user', 'content': 'output/results.jsonl'}]}
    _, events = state.respond(request)
    delta = events[0]['choices'][0]['delta']
    assert delta['reasoning_content']
    assert 'ROUNDTRIP_FIRST' in delta['tool_calls'][0]['function']['arguments']
    request['messages'] += [{'role': 'assistant', 'reasoning_content': 'fixture'}, {'role': 'tool', 'content': 'ROUNDTRIP_FIRST'}]
    _, events = state.respond(request)
    assert 'input/reader.jar' in events[0]['choices'][0]['delta']['tool_calls'][0]['function']['arguments']
    request['messages'].append({'role': 'tool', 'content': 'FIXTURE_TOOL_COMPLETE'})
    _, events = state.respond(request)
    assert events[0]['choices'][0]['delta']['content'] == 'DONE'
    assert state.snapshot()['completed'] == 1 and state.snapshot()['replayed'] == 2
    state.control({'mode': 'guard', 'reasoning': True, 'failAfter': 0})
    _, events = state.respond(request)
    assert len(events[0]['choices'][0]['delta']['reasoning_content']) > 1536*1024
    with pytest.raises(ValueError):
        state.control({'reasoning': 'yes'})
    state.control({'reasoning': True})
    _, events = state.respond({'messages': []})
    assert events[0]['choices'][0]['delta']['reasoning_content']


def handler(body=b'{}', path='/v1/chat/completions'):
    instance = object.__new__(model.Handler)
    instance.path = path
    instance.rfile, instance.wfile = io.BytesIO(body), io.BytesIO()
    instance.headers = {'Content-Length': str(len(body))}
    instance.server = SimpleNamespace(state=model.State())
    instance.send_response, instance.send_header, instance.end_headers = Mock(), Mock(), Mock()
    return instance


def test_http_success_control_errors_and_metrics_are_safe():
    value = handler()
    value.do_POST()
    assert value.wfile.getvalue().endswith(b'data: [DONE]\n\n')
    value.log_message('secret')
    metrics = handler()
    metrics.do_GET()
    assert json.loads(metrics.wfile.getvalue())['requests'] == 0
    control = handler(b'{"release":true}', '/control')
    control.do_POST()
    assert json.loads(control.wfile.getvalue())['released'] is True
    for body, expected in ((b'', 413), (b'broken', 400)):
        value = handler(body); value.do_POST(); value.send_response.assert_called_with(expected)
    value = handler(); value.headers['Content-Length'] = str(5 * 1024 * 1024)
    value.do_POST(); value.send_response.assert_called_with(413)
    value = handler(); value.server.state.control({'mode': 'auth'})
    value.do_POST(); value.send_response.assert_called_with(401)
    assert b'PRIVATE_FAKE_SENTINEL' in value.wfile.getvalue()  # 专用于验证上游正文不得进入公开诊断。


def test_serve_requires_explicit_local_resource_identity(monkeypatch):
    monkeypatch.delenv('RVPORT_ACCEPTANCE_PROJECT', raising=False)
    with pytest.raises(SystemExit):
        model.serve()
    monkeypatch.setenv('RVPORT_ACCEPTANCE_PROJECT', 'rvport-report-ai-diagnostics')
    with patch.object(model, 'ThreadingHTTPServer') as server:
        model.serve()
        server.return_value.serve_forever.assert_called_once()
