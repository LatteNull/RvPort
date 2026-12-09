"""业务候选资格；保留原始事实，不引入第二次人工筛选。"""
from collections import Counter

VERSION = 'kb-candidate-v1'
EXTENSION = 'org.rvport.kb-scanner.candidate-selection'
VIEWS = ('CANDIDATES', 'EXCLUDED', 'HINTS')
LABELS = {
    'CANDIDATES': '问题候选（含待核实项） / Candidates (including uncertain items)',
    'EXCLUDED': '确定排除（原始事实） / Excluded (original facts)',
    'HINTS': '纯提示 / Informational hints',
}


def valid(item):
    """仅检查消费者已有轻量字段，不要求展开完整证明图。"""
    return (item.get('severity') in ('critical', 'high', 'medium', 'low', 'info')
            and type(item.get('actionable')) is bool and type(item.get('blocking')) is bool
            and not (item['blocking'] and not item['actionable'])
            and not (item.get('status') == 'inactive' and item.get('archReachability') in
                     ('selected', 'reachable', 'unknown', 'ambiguous', 'partial')))


def category(item):
    if valid(item) and not item['actionable'] and not item['blocking']:
        if item.get('status') == 'inactive':
            return 'EXCLUDED'
        if item.get('status') == 'complete' and item['severity'] == 'info':
            return 'HINTS'
    return 'CANDIDATES'


def counts(items):
    totals = Counter()
    for item in items:
        view = category(item)
        totals[view] += 1
        if view == 'CANDIDATES':
            totals['uncertain'] += not valid(item) or item.get('status') != 'complete'
            totals['blocking'] += type(item.get('blocking')) is bool and item['blocking']
    return dict(policyVersion=VERSION, raw=sum(totals[v] for v in VIEWS),
                candidates=totals['CANDIDATES'], excluded=totals['EXCLUDED'], hints=totals['HINTS'],
                uncertain=totals['uncertain'], blocking=totals['blocking'])


def legacy_conclusion(item):
    """V1 保留原字段；兼容投影的分类类型是其既有结论载体。"""
    kind = item.get('finding_type')
    return dict(severity=item.get('severity'), actionable=item.get('is_actionable'),
                blocking=item.get('is_blocking'), archReachability=item.get('arch_reachability'),
                status='inactive' if kind in ('inactive', 'guarded') else
                'complete' if kind == 'hint' else 'unknown')
