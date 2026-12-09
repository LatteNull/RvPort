"""引用分支的配置视图；静态选择不表示构建或测试成功。"""
from collections import defaultdict
import json
from ...core.metadata import to_json_compatible


class BranchSelectionProjection:
    def __init__(self, relations):
        groups = defaultdict(list)
        for relation in relations:
            item = relation.metadata.get('branchSelection', {})
            if item.get('terminal'):
                groups[item['evidenceId'], relation.metadata['configuration']].append(item)
        self.uses = defaultdict(dict)
        for (eid, config), items in sorted(groups.items()):
            states = {item['active'] for item in items}
            state = 'inactive' if states == {False} else 'selected' if states == {True} else 'unknown'
            self.uses[eid][config] = {
                'configuration':config, 'selectionStatus':state,
                'occurrenceIds':tuple(sorted({item['occurrence'] for item in items})),
                'translationUnits':tuple(sorted({item['translationUnit'] for item in items})),
                'reasonCodes':tuple(sorted({reason for item in items for reason in item.get('reasonCodes', ())})),
                'description':'仅表示此配置下的静态分支选择，未执行编译或测试。',
                'description_en':'Static branch selection in this configuration only; no compilation or tests were executed.',
                **({'inputScopes': tuple({json.dumps(to_json_compatible(item['inputScope']), sort_keys=True):
                    to_json_compatible(item['inputScope']) for item in items if item.get('inputScope')}.values())}
                    if any(item.get('inputScope') for item in items) else {}),
                **({'architectureConstraints': tuple({json.dumps(to_json_compatible(item['architectureConstraint']), sort_keys=True):
                    to_json_compatible(item['architectureConstraint']) for item in items if item.get('architectureConstraint')}.values())}
                    if any(item.get('architectureConstraint') for item in items) else {}),
            }

    def configurations(self, eid):
        return tuple(self.uses.get(eid, ()))

    def extension(self, eid, *, limit=32):
        uses = self.uses.get(eid, {})
        if not uses:
            return {}
        return {'org.rvport.kb-scanner.branch-selection': {
            'uses':tuple(uses[key] for key in tuple(uses)[:limit]), 'truncated':len(uses)>limit,
            'totalUses':len(uses), 'limit':limit}}
