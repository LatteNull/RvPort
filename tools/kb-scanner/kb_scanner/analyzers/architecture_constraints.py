"""有界必要架构条件；不为编译器宏赋值，也不证明工具链能力。"""
from dataclasses import replace
from .macro_state import MacroState, _TOKEN, integer

ARCHES = frozenset(('x86', 'x86_64', 'arm64', 'riscv32', 'riscv64', 'other'))
IDENTITIES = {
    '__x86_64__': frozenset(('x86_64',)), '__amd64__': frozenset(('x86_64',)),
    '_M_X64': frozenset(('x86_64',)), '__i386__': frozenset(('x86',)),
    '_M_IX86': frozenset(('x86',)), '__aarch64__': frozenset(('arm64',)),
    '_M_ARM64': frozenset(('arm64',)), '__riscv': frozenset(('riscv32', 'riscv64')),
    '__riscv__': frozenset(('riscv32', 'riscv64')),
}
VERSION = 'architecture-constraints-v1'
UNKNOWN = (ARCHES, ARCHES)


class ConstraintEnvironment(dict):
    """普通宏状态之外保存当前路径的必要条件；未知 include 独立污染来源。"""
    def __init__(self, values=(), *, region=ARCHES, origins=(), opaque=False, diagnostics=None):
        super().__init__(values)
        self.region, self.origins, self.opaque = region, origins, opaque
        self.diagnostics = diagnostics if diagnostics is not None else {}

    def copy(self):
        return ConstraintEnvironment(self, region=self.region, origins=self.origins,
                                     opaque=self.opaque, diagnostics=self.diagnostics)

    def fork(self, region, origin):
        result = self.copy()
        result.region &= region
        result.origins = tuple(sorted({*self.origins, origin}))
        return result

    def invalidate(self, values):
        result = self.copy()
        result.clear()
        result.update(values)
        result.opaque = True
        return result


def merge(environments, values, *, limit=64):
    """把分支可见来源保留到使用点；缺失来源是未知，不是 undef。"""
    first = environments[0]
    result = first.copy()
    result.clear()
    result.region = frozenset().union(*(env.region for env in environments))
    result.origins = tuple(sorted(set(first.origins).intersection(*(set(env.origins) for env in environments))))
    result.opaque = any(env.opaque for env in environments)
    for name, state in values.items():
        alternatives = {}
        for env in environments:
            current = env.get(name, MacroState(None, None, ''))
            for region, source in current.alternatives or ((ARCHES, current),):
                allowed = region & env.region
                if allowed:
                    key = replace(source, alternatives=(), constraint_origins=())
                    old_region, old_origins = alternatives.get(key, (frozenset(), frozenset()))
                    alternatives[key] = (old_region | allowed, old_origins | frozenset(source.constraint_origins) | frozenset(env.origins))
        if len(alternatives) > limit:
            result.diagnostics['architecture-alternative-budget'] = (len(alternatives), limit)
            result[name] = MacroState(None, None, state.evidence_id, state.origins)
        else:
            result[name] = replace(state, alternatives=tuple((region, replace(source, constraint_origins=tuple(sorted(origins))))
                for source, (region, origins) in alternatives.items()))
    return result


def possible(text, environment, *, node_limit=4096):
    """返回为真/为假的可能架构上界；任一集合包含目标都不意味着实际可达。"""
    visited, origins, consumed = set(), set(), 0

    def value(name, defined, depth):
        nonlocal consumed
        consumed += 1
        if consumed > node_limit:
            raise ValueError('architecture-formula-budget')
        state = environment.get(name)
        if state is None:
            return (IDENTITIES[name], ARCHES) if name in IDENTITIES and not environment.opaque else UNKNOWN
        origins.update(state.evidence_ids)
        origins.update(state.constraint_origins)
        if state.alternatives:
            yes, no = frozenset(), frozenset()
            for region, source in state.alternatives:
                a, b = state_value(source, defined, depth)
                yes |= a & region
                no |= b & region
            return yes, no
        return state_value(state, defined, depth)

    def state_value(state, defined, depth):
        origins.update(state.evidence_ids)
        origins.update(state.constraint_origins)
        if state.defined is None:
            return UNKNOWN
        if not state.defined:
            return frozenset(), ARCHES
        if defined:
            return ARCHES, frozenset()
        if state.value is None or state.function_like or state.value in visited:
            return UNKNOWN
        visited.add(state.value)
        try:
            return parse(state.value, depth + 1)
        finally:
            visited.remove(state.value)

    def parse(source, depth):
        nonlocal consumed
        if depth > 32:
            environment.diagnostics['architecture-depth-budget'] = (depth, 32)
            raise ValueError('architecture-depth-budget')
        tokens, offset = [], 0
        source = source.strip()
        while offset < len(source):
            match = _TOKEN.match(source, offset)
            if match is None:
                raise ValueError('architecture-expression-unsupported')
            consumed += 1
            if consumed > node_limit:
                raise ValueError('architecture-formula-budget')
            tokens.append(match[1])
            offset = match.end()
        index = 0

        def expression(minimum=0):
            nonlocal index
            token = tokens[index]
            index += 1
            if token == '!':
                yes, no = expression(3)
                left = no, yes
            elif token == '(':
                left = expression()
                if tokens[index] != ')':
                    raise ValueError('architecture-expression-unsupported')
                index += 1
            elif token == 'defined':
                wrapped = tokens[index] == '('
                index += int(wrapped)
                name = tokens[index]
                index += 1
                if not name.isidentifier():
                    raise ValueError('architecture-expression-unsupported')
                if wrapped:
                    if tokens[index] != ')':
                        raise ValueError('architecture-expression-unsupported')
                    index += 1
                left = value(name, True, depth)
            elif token.isidentifier():
                left = value(token, False, depth)
            else:
                number = integer(token)
                left = (ARCHES, frozenset()) if number else (frozenset(), ARCHES)
            precedence = {'||':1, '&&':2}
            while index < len(tokens) and precedence.get(tokens[index], -1) >= minimum:
                operator = tokens[index]
                index += 1
                right = expression(precedence[operator] + 1)
                left = (left[0] & right[0], left[1] | right[1]) if operator == '&&' else (
                    left[0] | right[0], left[1] & right[1])
            return left

        result = expression()
        if index != len(tokens):
            raise ValueError('architecture-expression-unsupported')
        return result

    try:
        result = parse(text, 0)
    except (ValueError, IndexError, RecursionError) as exc:
        reason = str(exc) if str(exc) in ('architecture-formula-budget','architecture-depth-budget') else 'architecture-expression-unsupported'
        if reason != 'architecture-depth-budget':
            environment.diagnostics[reason] = (consumed, node_limit)
        result = UNKNOWN
    return result, tuple(sorted(origins))
