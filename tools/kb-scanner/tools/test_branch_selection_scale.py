"""独立容器中的旧版/候选规模验收；每次启动全新扫描子进程。"""
import argparse
import json
import os
from pathlib import Path
import statistics
import subprocess
import sys
import time


def fixture(root, mixed=False, count=800, conditional=False):
    root.mkdir(parents=True)
    names = ('a.cpp', 'b.cpp', 'c.cpp', 'd.cpp') if conditional else ('a.cpp', 'b.cpp') if mixed else ('a.cpp',)
    for name in names:
        headers = '#include <cstdint>\n#include <cstddef>\n#include <cstdint>\n'
        prefix = headers + ('' if mixed else '#define USE_RVV 1\n')
        body = '\n'.join(f'void f{i}(){{_mm256_add_ps(a,b);}}' for i in range(count//len(names)))
        if conditional:
            initial = '#undef A\n' if name in ('a.cpp','b.cpp') else '#if OVERRIDE\n#define A 1\n#else\n#undef A\n#endif\n'
            (root/name).write_text(headers+initial+'#if defined(__x86_64__) && defined(__AVX2__)\n#define A 1\n#endif\n'
                '#define ALIAS A\n#if ALIAS\n'+body+'\n#endif\n')
        else:
            (root/name).write_text(prefix+'#if 1\n#if USE_RVV\n#else\n'+body+'\n#endif\n#endif\n')
    if mixed:
        sources = ' '.join(names)
        definitions = ('OVERRIDE=0','OVERRIDE=1') if conditional else ('USE_RVV=1','USE_RVV=0')
        (root/'CMakeLists.txt').write_text(f'add_library(on {sources})\n'
            f'target_compile_definitions(on PRIVATE {definitions[0]})\n'
            f'add_library(off {sources})\ntarget_compile_definitions(off PRIVATE {definitions[1]})\n'
            'target_include_directories(off PRIVATE shadow)\n')
        (root/'shadow').mkdir()
        (root/'shadow/cstdint').write_text('// 项目同名头：必须优先解析\n#define SHADOW_HEADER 1\n')


def measure(root, source, output):
    output.mkdir(parents=True)
    started = time.perf_counter()
    result = subprocess.run([sys.executable, '-m', 'tests.performance.child', str(source), str(output/'report')],
        cwd=root, env={**os.environ, 'PYTHONPATH': str(root)}, capture_output=True, text=True, timeout=90)
    seconds = time.perf_counter()-started
    (output/'stdout.jsonl').write_text(result.stdout)
    (output/'stderr.log').write_text(result.stderr)
    if result.returncode:
        raise ValueError('扫描子进程失败: '+str(result.returncode))
    events = [json.loads(line) for line in result.stdout.splitlines()]
    resources = next(e for e in events if e.get('event') == 'resource')
    payload = json.loads((output/'report/scan-result.json').read_text())
    findings = [f for f in payload['findings'] if f['fact']['symbol'] == '_mm256_add_ps']
    return {'seconds': seconds, 'peakKiB': resources['maxRssKiB'], 'references': len(findings),
            'inactive': sum(f['conclusion']['status'] == 'inactive' for f in findings),
            'configurations': sorted({len(f['occurrences']) for f in findings}),
            'truncated': any(f['evidenceChain']['budget']['truncated'] for f in findings)}


def verify(baseline, candidate, mixed, conditional=False):
    if len(baseline) != 3 or len(candidate) != 3:
        raise ValueError('必须各运行三次')
    for row in (*baseline, *candidate):
        if row['references'] != 800 or row['peakKiB'] >= 2*1024*1024 or row['truncated']:
            raise ValueError('规模、内存或完整性不满足')
    for row in candidate:
        if row['inactive'] != (400 if conditional else 0 if mixed else 800) or row['configurations'] != ([2] if mixed else [1]):
            raise ValueError('候选分支语义不满足')
    old = statistics.median(r['seconds'] for r in baseline)
    new = statistics.median(r['seconds'] for r in candidate)
    if new > min(60, old*2):
        raise ValueError('中位耗时超过门槛')
    return {'baselineMedianSeconds': old, 'candidateMedianSeconds': new, 'ratio': new/old, 'passed': True}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--baseline-root', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=False)
    record = {'passed': False, 'profiles': {}}
    for label, mixed, conditional in (('local', False, False), ('multi-tu-target-nested', True, False),
                                      ('multi-tu-conditional-alias-override', True, True)):
        source = args.output/label/'source'
        fixture(source, mixed, conditional=conditional)
        rows = record['profiles'][label] = {}
        for name, root in (('baseline', args.baseline_root), ('candidate', Path(__file__).resolve().parents[1])):
            rows[name] = [measure(root, source, args.output/label/name/str(i)) for i in range(3)]
            (args.output/'performance.json').write_text(json.dumps(record, indent=2))
        rows['gate'] = verify(rows['baseline'], rows['candidate'], mixed, conditional)
    record['passed'] = True
    (args.output/'performance.json').write_text(json.dumps(record, indent=2))
    print(json.dumps(record, indent=2))
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
