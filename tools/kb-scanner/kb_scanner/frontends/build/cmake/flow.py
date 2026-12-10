"""CMake 可继续路径的有界合流；终止分支不贡献后续变量值。"""
from dataclasses import dataclass, field


@dataclass
class Continuation:
    variables: dict
    origins: dict
    terminating: bool
    paths: list = field(default_factory=list)
    rejected: bool = False

    def save(self, active, terminating, variables, origins):
        if active is False:
            return
        if terminating:
            self.rejected = True
        else:
            self.paths.append((dict(variables), dict(origins)))

    def merge(self, remaining):
        if remaining is not False and not self.terminating:
            self.paths.append((self.variables, self.origins))
        if not self.paths:
            return dict(self.variables), dict(self.origins), True
        variables, origins = {}, {}
        names = set().union(*(set(env) for env, _ in self.paths))
        for name in names:
            values = [env.get(name) for env, _ in self.paths]
            variables[name] = values[0] if all(v == values[0] for v in values) else None
            origins[name] = tuple(sorted({key for _, source in self.paths for key in source.get(name, ())}))
        return variables, origins, self.terminating
