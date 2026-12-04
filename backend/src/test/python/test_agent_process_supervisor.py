"""supervisor 的系统调用使用替身；真实孤儿/中断回归由 Java 进程夹具补充。"""
import importlib.util
from pathlib import Path
from types import SimpleNamespace
import pytest

SPEC = importlib.util.spec_from_file_location("agent_supervisor", Path(__file__).parents[2] / "main/resources/agentruntime/agent_process_supervisor.py")
supervisor = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(supervisor)


def test_reads_only_own_children(monkeypatch):
    monkeypatch.setattr(supervisor.os, 'getpid', lambda: 42)
    seen = []
    monkeypatch.setattr(supervisor.Path, 'read_text', lambda path: seen.append(str(path)) or '123 456\n')
    assert supervisor.children() == [123, 456]
    assert seen == ['/proc/42/task/42/children']


def test_reap_exited_primary_and_adopted_children(monkeypatch):
    responses = iter([(2, 0), (1, 768), (0, 0)])
    monkeypatch.setattr(supervisor.os, 'waitpid', lambda *args: next(responses))
    assert supervisor.reap(1) == 3
    monkeypatch.setattr(supervisor.os, 'waitpid', lambda *args: (_ for _ in ()).throw(ChildProcessError()))
    assert supervisor.reap(1) is None


def test_kill_only_owned_children_and_handle_exit_race(monkeypatch):
    monkeypatch.setattr(supervisor, 'children', lambda: [1, 2])
    seen = []

    def kill(pid, sig):
        seen.append((pid, sig))
        if pid == 2:
            raise ProcessLookupError()

    monkeypatch.setattr(supervisor.os, 'kill', kill)
    supervisor.terminate_owned()
    assert seen == [(1, supervisor.signal.SIGKILL), (2, supervisor.signal.SIGKILL)]


@pytest.mark.parametrize('exit_code,expected', [(0, 0), (3, 3), (-9, 137)])
def test_normal_exit_waits_for_orphan_reaping(monkeypatch, exit_code, expected):
    reaped = iter([None, exit_code, None])
    children = iter([[12], []])
    kills = []
    sleeps = []
    monkeypatch.setattr(supervisor, 'reap', lambda pid: next(reaped))
    monkeypatch.setattr(supervisor, 'children', lambda: next(children))
    monkeypatch.setattr(supervisor, 'terminate_owned', lambda: kills.append(True))
    process = SimpleNamespace(pid=10, returncode=None)
    assert supervisor.supervise(process, [False], lambda: 0, sleeps.append) == expected
    assert process.returncode == exit_code
    assert kills == [True]
    assert sleeps == [0.01, 0.01]


def test_cancel_and_cleanup_deadline(monkeypatch, capsys):
    monkeypatch.setattr(supervisor, 'reap', lambda pid: None)
    monkeypatch.setattr(supervisor, 'children', lambda: [])
    assert supervisor.supervise(SimpleNamespace(pid=1), [True]) == 130
    monkeypatch.setattr(supervisor, 'children', lambda: [2])
    monkeypatch.setattr(supervisor, 'terminate_owned', lambda: None)
    times = iter([0, 1.5])
    assert supervisor.supervise(SimpleNamespace(pid=1), [True], lambda: next(times)) == 125
    assert 'AGENT_SUPERVISOR_CLEANUP_INCOMPLETE' in capsys.readouterr().err


def test_startup_and_signal_handling(monkeypatch, capsys):
    assert supervisor.main([]) == 127
    monkeypatch.setattr(supervisor.ctypes, 'CDLL', lambda *args, **kwargs: SimpleNamespace(prctl=lambda *args: -1))
    assert supervisor.main(['example']) == 127
    monkeypatch.setattr(supervisor.ctypes, 'CDLL', lambda *args, **kwargs: SimpleNamespace(prctl=lambda *args: 0))
    handlers = {}
    monkeypatch.setattr(supervisor.signal, 'signal', lambda sig, handler: handlers.update({sig: handler}))
    monkeypatch.setattr(supervisor.subprocess, 'Popen', lambda *args, **kwargs: (_ for _ in ()).throw(OSError('secret')))
    assert supervisor.main(['example']) == 127
    process = SimpleNamespace(pid=1)
    monkeypatch.setattr(supervisor.subprocess, 'Popen', lambda *args, **kwargs: process)

    def run(child, cancelled):
        assert child is process
        handlers[supervisor.signal.SIGTERM](15, None)
        assert cancelled == [True]
        return 130

    monkeypatch.setattr(supervisor, 'supervise', run)
    assert supervisor.main(['example']) == 130
    assert 'secret' not in capsys.readouterr().err


def test_control_channel_is_separate_and_not_inherited_by_plain_cli(monkeypatch, tmp_path):
    status = tmp_path / 'status'
    status.touch()
    monkeypatch.setenv('RVPORT_AGENT_STATUS_PATH', str(status))
    monkeypatch.delenv('RVPORT_REPORT_REVIEW_SANDBOX', raising=False)
    monkeypatch.setattr(supervisor.ctypes, 'CDLL', lambda *a, **k: SimpleNamespace(prctl=lambda *a: 0))
    captured = []
    monkeypatch.setattr(supervisor.subprocess, 'Popen', lambda *a, **k: captured.append(k) or SimpleNamespace(pid=1))
    monkeypatch.setattr(supervisor, 'supervise', lambda *a, **k: 125)
    assert supervisor.main(['fixture']) == 125
    assert captured[0]['pass_fds'] == ()
    assert 'RVPORT_AGENT_STATUS_PATH' not in captured[0]['env']
    assert status.read_text() == ''  # CLI 自己返回125不能冒充 supervisor 清理失败。


def test_control_channel_reports_start_and_cleanup_not_raw_errors(monkeypatch, tmp_path):
    status = tmp_path / 'status'
    status.touch()
    monkeypatch.setenv('RVPORT_AGENT_STATUS_PATH', str(status))
    assert supervisor.main([]) == 127
    assert status.read_text() == 'AGENT_SUPERVISOR_COMMAND_REQUIRED\n'
    monkeypatch.setenv('RVPORT_AGENT_STATUS_PATH', str(status))
    monkeypatch.setenv('RVPORT_REPORT_REVIEW_SANDBOX', '/fixture')
    monkeypatch.setattr(supervisor.ctypes, 'CDLL', lambda *a, **k: SimpleNamespace(prctl=lambda *a: 0))
    captured = []
    def launch(*a, **k):
        captured.append(k)
        raise OSError('SECRET')
    monkeypatch.setattr(supervisor.subprocess, 'Popen', launch)
    assert supervisor.main(['fixture']) == 127
    assert captured[0]['pass_fds']
    assert 'RVPORT_AGENT_STATUS_FD' in captured[0]['env']
    assert status.read_text().endswith('AGENT_SUPERVISOR_START_FAILED\n')
    assert 'SECRET' not in status.read_text()
    with status.open('ab') as output:
        monkeypatch.setattr(supervisor, 'reap', lambda pid: None)
        monkeypatch.setattr(supervisor, 'children', lambda: [2])
        monkeypatch.setattr(supervisor, 'terminate_owned', lambda: None)
        ticks = iter([0, 2])
        assert supervisor.supervise(SimpleNamespace(pid=1), [True], lambda: next(ticks), lambda _: None, output.fileno()) == 125
    assert status.read_text().endswith('AGENT_SUPERVISOR_CLEANUP_INCOMPLETE\n')


@pytest.mark.parametrize('marker,passes', [('OPENCODEX_V1', True), ('OPENCODEX_V2', False)])
def test_only_explicit_managed_bridge_receives_control_fd(monkeypatch, tmp_path, marker, passes):
    status = tmp_path/'status'
    status.touch()
    monkeypatch.setenv('RVPORT_AGENT_STATUS_PATH', str(status))
    monkeypatch.setenv('RVPORT_AGENT_MANAGED_BRIDGE', marker)
    monkeypatch.setenv('RVPORT_AGENT_STATUS_FD', '999')
    monkeypatch.delenv('RVPORT_REPORT_REVIEW_SANDBOX', raising=False)
    monkeypatch.setattr(supervisor.ctypes, 'CDLL', lambda *a, **k: SimpleNamespace(prctl=lambda *a: 0))
    captured = []
    monkeypatch.setattr(supervisor.subprocess, 'Popen', lambda *a, **k: captured.append(k) or SimpleNamespace(pid=1))
    monkeypatch.setattr(supervisor, 'supervise', lambda *a, **k: 0)
    assert supervisor.main(['managed-fixture']) == 0
    assert bool(captured[0]['pass_fds']) == passes
    assert ('RVPORT_AGENT_STATUS_FD' in captured[0]['env']) == passes
    assert captured[0]['env'].get('RVPORT_AGENT_STATUS_FD') != '999'
    assert 'RVPORT_AGENT_STATUS_PATH' not in captured[0]['env']
    assert 'RVPORT_AGENT_MANAGED_BRIDGE' not in captured[0]['env']
