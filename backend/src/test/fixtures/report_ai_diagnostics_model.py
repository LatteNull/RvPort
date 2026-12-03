"""仅供隔离本地 DSH 验收：真实工具读源码/证据，模型仅提供确定性协议响应。"""
import json
import os
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from source_baseline_model import completion_events


def avx_sources(count=100):
    if not 1 <= count <= 1000:
        raise ValueError('fixture count out of bounds')
    return {f'src/vector_{i:04d}.cpp': '#include <immintrin.h>\n'
            + f'void add_vectors_{i}(const float* a,const float* b,float* out){{\n'
            + '  __m256 left=_mm256_loadu_ps(a);\n  __m256 right=_mm256_loadu_ps(b);\n'
            + '  __m256 result=_mm256_add_ps(left,right);\n  _mm256_storeu_ps(out,result);\n}\n'
            for i in range(count)}


class State:
    def __init__(self):
        self.lock = threading.Lock()
        self.requests = self.completed = self.failed = 0
        self.mode = 'success'
        self.fail_after = 3
        self.released = False
        self.reasoning = False
        self.replayed = 0

    def respond(self, request):
        with self.lock:
            self.requests += 1
            if self.mode == 'auth':
                self.failed += 1
                return 401, None
            if self.mode in ('recover', 'service') and self.completed >= self.fail_after and not self.released:
                self.failed += 1
                return 503, None
            events = completion_events(request)
            if self.reasoning:
                messages = request.get('messages', [])
                self.replayed += sum(bool(message.get('reasoning_content')) for message in messages)
                returned = [message for message in messages if message.get('role') == 'tool']
                shell = next((tool['function']['name'] for tool in request.get('tools', [])
                              if tool.get('function', {}).get('name') == 'exec_command'), None)
                if shell and not returned:
                    events[0]['choices'][0]['delta'] = {'tool_calls': [{'index': 0, 'id': 'fixture_read_manifest',
                        'type': 'function', 'function': {'name': shell, 'arguments': json.dumps({
                            'cmd': 'test -r input/manifest.json && echo ROUNDTRIP_FIRST',
                            'yield_time_ms': 1000, 'max_output_tokens': 128})}}]}
                    events[-1]['choices'][0]['finish_reason'] = 'tool_calls'
                elif returned and 'ROUNDTRIP_FIRST' in json.dumps(returned[-1]) and 'FIXTURE_TOOL_COMPLETE' not in json.dumps(returned[-1]):
                    events = completion_events({**request, 'messages': [message for message in messages if message.get('role') != 'tool']})
                events[0]['choices'][0]['delta']['reasoning_content'] = (
                    'x' * (1600 * 1024) if self.mode == 'guard' and self.completed >= self.fail_after
                    else 'Local fixture reasoning; not a real model conclusion')
            delta = events[0]['choices'][0]['delta']
            for call in delta.get('tool_calls', []):
                function = call['function']
                if function['name'] == 'bash':
                    args = json.loads(function['arguments'])
                    args.update(description='Read fixed evidence and source, write review results', timeoutMs=120000)
                    function['arguments'] = json.dumps(args)
            if delta.get('content') == 'DONE':
                self.completed += 1
            return 200, events

    def snapshot(self):
        with self.lock:
            return dict(requests=self.requests, completed=self.completed, failed=self.failed,
                        mode=self.mode, released=self.released, reasoning=self.reasoning, replayed=self.replayed)

    def control(self, body):
        with self.lock:
            if body.get('release') is True:
                self.released = True
                return
            mode = body.get('mode', 'success')
            count = body.get('failAfter', 3)
            if mode not in ('success', 'auth', 'recover', 'service', 'guard') or not isinstance(count, int) or not 0 <= count <= 100:
                raise ValueError('invalid fixture control')
            if not isinstance(body.get('reasoning', False), bool):
                raise ValueError('invalid fixture reasoning control')
            self.requests = self.completed = self.failed = 0
            self.reasoning, self.replayed = body.get('reasoning', False), 0
            self.mode, self.fail_after, self.released = mode, count, False


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *_args):
        pass  # 不存请求正文、授权头或原始模型输出。

    def reply(self, code, body):
        data = json.dumps(body).encode()
        self.send_response(code)
        self.send_header('Content-Type', 'application/json')
        self.send_header('Content-Length', str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        self.reply(200, self.server.state.snapshot())

    def do_POST(self):
        size = int(self.headers.get('Content-Length', 0))
        if not 0 < size <= 4 * 1024 * 1024:
            self.reply(413, {'error': 'fixture request size'}); return
        try:
            body = json.loads(self.rfile.read(size))
            if self.path == '/control':
                self.server.state.control(body)
                self.reply(200, self.server.state.snapshot()); return
            status, events = self.server.state.respond(body)
        except (ValueError, TypeError, KeyError):
            self.reply(400, {'error': 'fixture request invalid'}); return
        if status != 200:
            self.reply(status, {'error': {'message': 'PRIVATE_FAKE_SENTINEL Bearer fake-secret https://user:pass@fixture/?token=secret'}}); return
        self.send_response(200)
        self.send_header('Content-Type', 'text/event-stream')
        self.end_headers()
        for event in events:
            self.wfile.write(('data: ' + json.dumps(event) + '\n\n').encode())
        self.wfile.write(b'data: [DONE]\n\n')


def serve():
    if os.environ.get('RVPORT_ACCEPTANCE_PROJECT') not in ('rvport-report-ai-diagnostics', 'rvport-codex-reasoning'):
        raise SystemExit('Only isolated report diagnostics acceptance resources are allowed')
    server = ThreadingHTTPServer(('0.0.0.0', 8000), Handler)
    server.state = State()
    server.serve_forever()


if __name__ == '__main__':
    serve()
