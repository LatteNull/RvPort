"""本地验收模型协议的边界测试；真实执行器另行验收。"""
import importlib.util
import io
import json
from pathlib import Path
from unittest.mock import Mock, patch

spec = importlib.util.spec_from_file_location("source_baseline_model", Path(__file__).parents[1] / "fixtures/source_baseline_model.py")
model = importlib.util.module_from_spec(spec)
spec.loader.exec_module(model)


def test_initial_call_uses_actual_available_tool():
    result = model.completion_events({"model": "fixture", "tools": [{"function": {"name": "read"}}, {"function": {"name": "bash"}}]})
    call = result[0]["choices"][0]["delta"]["tool_calls"][0]
    assert call["function"]["name"] == "bash"
    assert json.loads(call["function"]["arguments"])["command"] == model.COMMAND
    assert result[-1]["choices"][0]["finish_reason"] == "tool_calls"


def test_tool_completion_and_missing_tool_are_explicit():
    assert model.completion_events({"messages": [{"role": "tool", "content": "FIXTURE_TOOL_COMPLETE"}]})[0]["choices"][0]["delta"]["content"] == "DONE"
    assert model.completion_events({"messages": [{"role": "tool", "content": "failed command"}]})[0]["choices"][0]["delta"]["content"].startswith("FAIL:")
    assert model.completion_events({})[0]["choices"][0]["delta"]["content"].startswith("FAIL:")


def test_running_command_is_polled_without_early_success():
    request = {"messages": [{"role": "tool", "content": "Process running with session ID 42"}],
        "tools": [{"function": {"name": "write_stdin"}}]}
    events = model.completion_events(request)
    call = events[0]["choices"][0]["delta"]["tool_calls"][0]["function"]
    assert call["name"] == "write_stdin"
    assert json.loads(call["arguments"]) == {"session_id": 42, "chars": "", "yield_time_ms": 1000, "max_output_tokens": 1024}
    assert events[-1]["choices"][0]["finish_reason"] == "tool_calls"
    request["tools"] = []
    assert model.completion_events(request)[0]["choices"][0]["delta"]["content"].startswith("FAIL:")


def test_report_request_uses_paged_reader_and_codex_tool_contract():
    for name in ("exec_command", "shell_command", "bash"):
        result = model.completion_events({"tools": [{"function": {"name": name}}],
            "messages": [{"role": "user", "content": "逐项复核，写入 output/results.jsonl"}]})
        call = result[0]["choices"][0]["delta"]["tool_calls"][0]["function"]
        assert call["name"] == name
        args = json.loads(call["arguments"])
        assert args["cmd" if name == "exec_command" else "command"] == model.REPORT_COMMAND
        if name == "exec_command":
            assert args["yield_time_ms"] == 10000
            assert args["max_output_tokens"] == 1024


def test_http_emits_bounded_valid_sse_without_sensitive_logging():
    handler = object.__new__(model.Handler)
    handler.rfile, handler.wfile = io.BytesIO(b'{}'), io.BytesIO()
    handler.headers = {"Content-Length": "2"}
    handler.send_response, handler.send_header, handler.end_headers = Mock(), Mock(), Mock()
    handler.do_POST()
    assert handler.wfile.getvalue().endswith(b'data: [DONE]\n\n')
    handler.send_header.assert_called_once_with("Content-Type", "text/event-stream")
    handler.log_message("must not log", "secret")


def test_server_requires_isolated_resources(monkeypatch):
    import pytest
    monkeypatch.delenv("RVPORT_ACCEPTANCE_PROJECT", raising=False)
    with pytest.raises(SystemExit):
        model.serve()
    monkeypatch.setenv("RVPORT_ACCEPTANCE_PROJECT", "rvport-source-baseline-acceptance")
    with patch.object(model, "ThreadingHTTPServer") as server:
        model.serve()
        server.return_value.serve_forever.assert_called_once_with()
