"""独立本地执行器验收模型：只返回确定性工具调用，不连接任何真实模型。"""
import json
import os
import re
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


COMMAND = r'''python3 - <<'PY'
import json, pathlib, os
root=pathlib.Path('/app')
assert not (root/'.git').exists()
assert not pathlib.Path('/var/run/docker.sock').exists()
assert not pathlib.Path('/app/other-project').exists()
assert 'RVPORT_DB_PASSWORD' not in os.environ
assert 'RVPORT_CREDENTIAL_MASTER_KEY' not in os.environ
for folder in ['input','baseline']:
    try:
        (root/folder/'forbidden-write').write_text('invalid')
    except OSError:
        pass
    else:
        raise AssertionError(folder+' was writable')
data=json.loads((root/'input/scan_result.json').read_text())
items=data.get('suggestion_class',[])
entries=[]
for item in items:
    ident=item.get('id',item.get('scannerFindingId'))
    file=item.get('file',item.get('file_path','a.c'))
    path=pathlib.Path(file)
    if not path.is_absolute(): path=root/'source'/path
    assert path.resolve().is_relative_to(root/'source')
    text=path.read_text()
    if '/* local-fixture migration */' not in text:
        path.write_text(text+'\n/* local-fixture migration */\n')
    entries.append({'id':ident,'status':'DONE','changeSummary':'本地隔离验收修改','files':[str(path.relative_to(root/'source'))]})
(root/'output/migration_result.json').write_text(json.dumps({'entries':entries}))
(root/'output/isolation-proof.json').write_text(json.dumps({'inputReadOnly':True,'baselineReadOnly':True,'gitHidden':True,'socketHidden':True,'credentialsHidden':True}))
print('FIXTURE_TOOL_COMPLETE')
PY'''

REPORT_COMMAND = r'''python3 - <<'PY'
import json, pathlib, subprocess, hashlib
root=pathlib.Path.cwd()
manifest=json.loads((root/'input/manifest.json').read_text())
assert manifest['schemaVersion']=='report-ai-review.v2'
rows=[json.loads(line) for name in manifest['indexFiles'] for line in (root/name).read_text().splitlines()]
assert len(rows)==manifest['expectedCount']
reads=0
total=0
def read(ref):
    global reads,total
    cursor=0;parts=[]
    while True:
        response=json.loads(subprocess.check_output(['java','-jar','input/reader.jar',ref,str(cursor)],text=True))
        assert 'errorCode' not in response,response
        part=response['content'];assert len(part.encode())<=65536
        parts.append(part);reads+=1;total+=len(part.encode())
        if not response['hasMore']:break
        assert response['nextCursor']>cursor
        cursor=response['nextCursor']
    text=''.join(parts)
    assert hashlib.sha256(text.encode()).hexdigest()==response['hash']
    return text
out=[];shared=set()
for row in rows:
    detail=json.loads(read(row['detailRef']))
    assert detail['id']==row['inputId']
    if row.get('analysisRef') and row['analysisRef'] not in shared:
        json.loads(read(row['analysisRef']));shared.add(row['analysisRef'])
    if row.get('sourceRef') and row['sourceRef'] not in shared:
        read(row['sourceRef']);shared.add(row['sourceRef'])
    out.append(dict(inputId=row['inputId'],verdict='CONFIRMED_ISSUE' if row['sourceAvailable'] else 'INSUFFICIENT_EVIDENCE',
        reason='本地协议验收：已分页核对完整证据与固定源码，不代表真实模型判断',
        reasonEn='Local protocol fixture checked paged evidence and fixed source; this is not a real model verdict',
        evidenceRefs=row['evidenceRefs']))
(root/'output/results.jsonl').write_text(''.join(json.dumps(item)+'\n' for item in out))
(root/'output/read-proof.json').write_text(json.dumps({'items':len(out),'reads':reads,'bytes':total,'protocol':manifest['schemaVersion']}))
print('FIXTURE_TOOL_COMPLETE',len(out),reads,total)
PY'''


def completion_events(request):
    """首轮执行工具；真实 CLI 返回工具消息后，结束该轮。"""
    messages = request.get("messages", [])
    tools = request.get("tools", [])
    shell = next((tool["function"]["name"] for tool in tools if tool.get("function", {}).get("name") in ("bash", "exec_command", "shell_command")), None)
    returned = [message for message in messages if message.get("role") == "tool"]
    if returned:
        output = json.dumps(returned[-1].get("content", ""), ensure_ascii=False)
        session = re.search(r"session ID[: ]+(\d+)", output, re.IGNORECASE)
        if session and any(tool.get("function", {}).get("name") == "write_stdin" for tool in tools):
            delta = {"tool_calls": [{"index": 0, "id": "fixture_poll", "type": "function",
                "function": {"name": "write_stdin", "arguments": json.dumps({"session_id": int(session.group(1)),
                    "chars": "", "yield_time_ms": 1000, "max_output_tokens": 1024})}}]}
            reason = "tool_calls"
        else:
            delta, reason = {"content": "DONE" if "FIXTURE_TOOL_COMPLETE" in output else "FAIL: fixture tool did not complete"}, "stop"
    elif shell:
        report = 'output/results.jsonl' in json.dumps(messages, ensure_ascii=False)
        command = REPORT_COMMAND if report else COMMAND
        arguments = {"cmd": command, "yield_time_ms": 10000, "max_output_tokens": 1024} if shell == "exec_command" else {"command": command}
        delta = {"tool_calls": [{"index": 0, "id": "fixture_migration", "type": "function",
                                 "function": {"name": shell, "arguments": json.dumps(arguments)}}]}
        reason = "tool_calls"
    else:
        delta, reason = {"content": "FAIL: bash tool unavailable"}, "stop"
    return [{"id": "fixture-response", "object": "chat.completion.chunk", "created": 0,
             "model": request.get("model", "fixture"), "choices": [{"index": 0, "delta": delta, "finish_reason": None}]},
            {"id": "fixture-response", "object": "chat.completion.chunk", "created": 0,
             "model": request.get("model", "fixture"), "choices": [{"index": 0, "delta": {}, "finish_reason": reason}],
             "usage": {"prompt_tokens": 10, "completion_tokens": 10, "total_tokens": 20}}]


class Handler(BaseHTTPRequestHandler):
    def do_POST(self):
        body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        events = completion_events(body)
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.end_headers()
        for event in events:
            self.wfile.write(("data: " + json.dumps(event) + "\n\n").encode())
        self.wfile.write(b"data: [DONE]\n\n")

    def log_message(self, format, *args):
        # 不记录请求正文、Authorization 或模型输出。
        pass


def serve():
    if os.environ.get("RVPORT_ACCEPTANCE_PROJECT") != "rvport-source-baseline-acceptance":
        raise SystemExit("仅允许独立本地验收资源")
    ThreadingHTTPServer(("0.0.0.0", 8000), Handler).serve_forever()


if __name__ == "__main__":
    serve()
