"""无真实正文的 reasoning 准入、工具关联及私有控制通道回归。"""
import base64
import json
import os
from pathlib import Path
import sys
from concurrent.futures import ThreadPoolExecutor
import pytest

sys.path.insert(0, str(Path(__file__).parents[2] / 'main/resources/agentruntime'))
import opencodex_guard as guard
import opencodex_runtime as runtime


def item(raw=b'{"txt":"fixture"}', **fields):
    return {'type': 'reasoning', 'id': 'rs_fixture', 'summary': [], 'content': [],
            'encrypted_content': 'ocxr1:' + base64.b64encode(raw).decode(), **fields}


def test_supported_text_preserves_empty_unicode_escaped_and_optional_fields():
    for text in ('', '中文🙂', '"\\[{}]' * 10):
        value = item(json.dumps({'txt': text}, ensure_ascii=False).encode(), status='completed',
                     summary=[{'type': 'summary_text', 'text': ''}],
                     content=[{'type': 'reasoning_text', 'text': 'fixture'}])
        before = json.dumps(value)
        guard.validate_reasoning(value)
        assert json.dumps(value) == before
    for status in ('in_progress', 'incomplete'):
        guard.validate_reasoning(item(status=status))
    guard.validate_reasoning(item(content=None))


@pytest.mark.parametrize('fields', [
    {'extra': 'secret'}, {'id': ''}, {'id': 1}, {'status': 'failed'}, {'summary': None},
    {'summary': [None]}, {'summary': [{'type': 'summary_text', 'text': 1}]},
    {'summary': [{'type': 'summary_text', 'text': '', 'extra': 1}]},
    {'content': [{'type': 'output_text', 'text': ''}]}, {'content': 'text'},
])
def test_reject_item_shape(fields):
    with pytest.raises(ValueError, match='REASONING_ITEM_INVALID'):
        guard.validate_reasoning(item(**fields))


@pytest.mark.parametrize('raw', [b'{}', b'[]', b'null', b'{"txt":null}', b'{"txt":1}',
    b'{"txt":true}', b'{"sig":"s"}', b'{"txt":"","nat":{}}', b'{"red":[]}',
    b'{"krc":"k"}', b'{"upd":"msg_fixture"}', b'{"txt":"","unknown":1}'])
def test_reject_unsupported_envelope(raw):
    with pytest.raises(ValueError, match='REASONING_ENVELOPE_UNSUPPORTED'):
        guard.validate_reasoning(item(raw))


@pytest.mark.parametrize('raw', [b'{"txt":"a","txt":"b"}', b'{broken', b'{"txt":"\xff"}'])
def test_strict_json_utf8_and_duplicates(raw):
    with pytest.raises(ValueError, match='REASONING_ENVELOPE_INVALID'):
        guard.validate_reasoning(item(raw))


@pytest.mark.parametrize('encoded', [None, '', 'native-ciphertext', 'ocxr2:e30='])
def test_native_and_unknown_versions(encoded):
    with pytest.raises(ValueError, match='REASONING_ENVELOPE_UNSUPPORTED'):
        guard.validate_reasoning(item(encrypted_content=encoded))


@pytest.mark.parametrize('encoded', ['ocxr1:', 'ocxr1:!!!!', 'ocxr1:e30=\n', 'ocxr1:e30===', 'ocxr1:Zh=='])
def test_strict_base64(encoded):
    with pytest.raises(ValueError, match='REASONING_ENVELOPE_INVALID'):
        guard.validate_reasoning(item(encrypted_content=encoded))


def test_limits_before_decode_after_decode_depth_and_count(monkeypatch):
    raw = b'{"txt":""}'
    value = item(raw)
    monkeypatch.setattr(guard, 'LIMIT', len(value['encrypted_content']))
    monkeypatch.setattr(guard, 'DECODED_LIMIT', len(raw))
    guard.validate_reasoning(value)
    monkeypatch.setattr(guard, 'LIMIT', len(value['encrypted_content']) - 1)
    with pytest.raises(ValueError, match='REASONING_LIMIT'):
        guard.validate_reasoning(value)
    monkeypatch.setattr(guard, 'LIMIT', 2*1024*1024)
    monkeypatch.setattr(guard, 'DECODED_LIMIT', len(raw) - 1)
    with pytest.raises(ValueError, match='REASONING_LIMIT'):
        guard.validate_reasoning(value)
    monkeypatch.setattr(guard, 'DECODED_LIMIT', 1536*1024)
    for depth, reason in ((8, 'REASONING_ENVELOPE_UNSUPPORTED'), (9, 'REASONING_LIMIT')):
        with pytest.raises(ValueError, match=reason):
            guard.validate_reasoning(item(('['*depth+'0'+']'*depth).encode()))
    guard.validate_request({'model': 'm', 'input': [value]*256}, 'm')
    with pytest.raises(ValueError, match='REASONING_LIMIT'):
        guard.validate_request({'model': 'm', 'input': [value]*257}, 'm')


def test_parallel_multiturn_tool_associations_are_not_reset_by_reasoning():
    call = lambda key: {'type': 'function_call', 'call_id': key, 'name': 'read', 'arguments': '{}'}
    output = lambda key: {'type': 'function_call_output', 'call_id': key, 'output': 'fixture'}
    request = {'model': 'm', 'tools': [{'type': 'function', 'name': 'read', 'parameters': {}}],
               'input': [call('a'), item(), call('b'), output('b'), item(), output('a'),
                         {'role': 'assistant', 'content': 'next'}, call('c'), item(), output('c')]}
    original = json.dumps(request)
    guard.validate_request(request, 'm')
    assert json.dumps(request) == original
    for items, reason in (([call('a'), item()], 'TOOL_RESULT_MISSING'),
            ([call('a'), item(), call('a')], 'TOOL_REFERENCE_INVALID'),
            ([call('a'), item(), output('wrong')], 'TOOL_REFERENCE_INVALID'),
            ([call('a'), output('a'), item(), output('a')], 'TOOL_REFERENCE_INVALID')):
        with pytest.raises(ValueError, match=reason):
            guard.validate_request({**request, 'input': items}, 'm')
    with pytest.raises(ValueError, match='ENCRYPTED_INPUT_UNSUPPORTED'):
        guard.validate_request({'model': 'm', 'input': [{'role': 'user', 'content': '', 'encrypted_content': ''}]}, 'm')


def test_recorder_is_bounded_first_reason_only_and_concurrent(tmp_path):
    path = tmp_path/'control'
    fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_APPEND, 0o600)
    try:
        recorder = guard.AdmissionRecorder(fd)
        assert not os.get_inheritable(fd)
        recorder('private secret', 400)
        recorder('BODY_INVALID', 500)
        recorder('REASONING_ENVELOPE_INVALID', 400)
        with ThreadPoolExecutor(max_workers=8) as pool:
            list(pool.map(lambda _: recorder('BODY_INVALID', 400), range(100)))
    finally:
        os.close(fd)
    raw = path.read_bytes()
    assert len(raw) < 1024 and raw.count(b'\n') == 1
    assert json.loads(raw) == {'version': 1, 'component': 'BRIDGE_ADMISSION',
                              'reasonCode': 'REASONING_ENVELOPE_INVALID', 'status': 400}
    recorder = guard.AdmissionRecorder(None)
    recorder('BODY_INVALID', 400)


def test_recorder_write_failure_and_runtime_closes_private_fd(tmp_path, monkeypatch):
    fd = os.open(tmp_path/'control', os.O_CREAT | os.O_WRONLY, 0o600)
    recorder = guard.AdmissionRecorder(fd)
    os.close(fd)
    recorder('BODY_INVALID', 400)
    fd = os.open(tmp_path/'second', os.O_CREAT | os.O_WRONLY, 0o600)
    monkeypatch.setattr(runtime.signal, 'signal', lambda *args: None)
    def execute(command, env, deadline, cancelled, rejection):
        assert 'RVPORT_AGENT_STATUS_FD' not in env
        assert not os.get_inheritable(fd)
        rejection('BODY_LIMIT', 413)
        return 1
    monkeypatch.setattr(runtime, 'run', execute)
    assert runtime.main([], {'RVPORT_AGENT_STATUS_FD': str(fd), 'RVPORT_OCX_TIMEOUT_SECONDS': '1'}) == 1
    with pytest.raises(OSError):
        os.fstat(fd)


def test_python_java_reason_whitelists_match():
    java = (Path(__file__).parents[2]/'main/java/cn/rvport/backend/codexprovider/ControlledAgentStatus.java').read_text()
    for reason in guard.REASONS:
        assert reason in java
