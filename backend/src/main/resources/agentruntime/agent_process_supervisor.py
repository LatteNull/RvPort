"""Linux 执行级 subreaper：回收 CLI 退出后被遗留的孙进程与管道。"""
import ctypes
import os
from pathlib import Path
import signal
import subprocess
import sys
import time


def children():
    pid = os.getpid()
    return [int(value) for value in Path(f"/proc/{pid}/task/{pid}/children").read_text().split()]


def reap(primary):
    result = None
    while True:
        try:
            pid, status = os.waitpid(-1, os.WNOHANG)
        except ChildProcessError:
            break
        if not pid:
            break
        if pid == primary:
            result = os.waitstatus_to_exitcode(status)
    return result


def terminate_owned():
    # 只操作本 supervisor 的直接子进程；父进程退出后，后代由 subreaper 接管并在下一轮回收。
    for pid in children():
        try:
            os.kill(pid, signal.SIGKILL)
        except ProcessLookupError:
            pass


def supervise(process, cancelled, clock=time.monotonic, pause=time.sleep, status_fd=None):
    result = None
    cleanup_started = None
    while True:
        code = reap(process.pid)
        if code is not None:
            result = code
            process.returncode = code
        if result is not None or cancelled[0]:
            if cleanup_started is None:
                cleanup_started = clock()
            if not children():
                return 130 if cancelled[0] else (128 - result if result < 0 else result)
            terminate_owned()
            if clock() - cleanup_started >= 1.5:
                print("AGENT_SUPERVISOR_CLEANUP_INCOMPLETE", file=sys.stderr)
                record(status_fd, "AGENT_SUPERVISOR_CLEANUP_INCOMPLETE")
                return 125
        pause(0.01)


def main(argv):
    # 此通道与 stdout/stderr 分离；Agent 不能靠回显诊断标记改变分类。
    path = os.environ.pop("RVPORT_AGENT_STATUS_PATH", None)
    fd = os.open(path, os.O_WRONLY | os.O_APPEND | os.O_NOFOLLOW) if path else None
    try:
        return run(argv, fd)
    finally:
        if fd is not None:
            os.close(fd)


def record(fd, signal):
    if fd is not None:
        os.write(fd, (signal + "\n").encode("ascii"))


def run(argv, fd=None):
    if not argv:
        print("AGENT_SUPERVISOR_COMMAND_REQUIRED", file=sys.stderr)
        record(fd, "AGENT_SUPERVISOR_COMMAND_REQUIRED")
        return 127
    # PR_SET_CHILD_SUBREAPER 必须成功；不能静默退回可能泄漏孤儿进程的执行方式。
    if ctypes.CDLL(None, use_errno=True).prctl(36, 1, 0, 0, 0) != 0:
        print("AGENT_SUPERVISOR_UNAVAILABLE", file=sys.stderr)
        record(fd, "AGENT_SUPERVISOR_UNAVAILABLE")
        return 127
    cancelled = [False]

    def cancel(_signum, _frame):
        cancelled[0] = True

    signal.signal(signal.SIGTERM, cancel)
    signal.signal(signal.SIGINT, cancel)
    try:
        env = dict(os.environ)
        managed_bridge = env.pop("RVPORT_AGENT_MANAGED_BRIDGE", None) == "OPENCODEX_V1"
        env.pop("RVPORT_AGENT_STATUS_FD", None)
        passed = ()
        if fd is not None and (managed_bridge or "RVPORT_REPORT_REVIEW_SANDBOX" in env):
            env["RVPORT_AGENT_STATUS_FD"] = str(fd)
            passed = (fd,)
        process = subprocess.Popen(argv, start_new_session=True, env=env, pass_fds=passed)
    except OSError:
        print("AGENT_SUPERVISOR_START_FAILED", file=sys.stderr)
        record(fd, "AGENT_SUPERVISOR_START_FAILED")
        return 127
    return supervise(process, cancelled, status_fd=fd) if fd is not None else supervise(process, cancelled)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
