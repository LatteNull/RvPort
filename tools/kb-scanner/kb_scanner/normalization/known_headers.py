"""已知头的有界输入约定；不是 SDK、宏值或工具链支持数据库。"""
from functools import lru_cache
import json
from pathlib import Path
import re

VERSION = 'known-header-scope-v1'
# C/C++ 标准库头名称清单；含历史标准头，仅作精确名称识别，不保证实现可用。
STANDARD_HEADERS = frozenset('''
assert.h complex.h ctype.h errno.h fenv.h float.h inttypes.h iso646.h limits.h locale.h
math.h setjmp.h signal.h stdalign.h stdarg.h stdatomic.h stdbit.h stdbool.h stdckdint.h
stddef.h stdint.h stdio.h stdlib.h stdnoreturn.h string.h tgmath.h threads.h time.h
uchar.h wchar.h wctype.h
algorithm any array atomic barrier bit bitset cassert cctype cerrno cfenv cfloat charconv
chrono cinttypes ciso646 climits clocale cmath codecvt compare complex concepts condition_variable
coroutine csetjmp csignal cstdalign cstdarg cstdbool cstddef cstdint cstdio cstdlib cstring
ctgmath ctime cuchar cwchar cwctype deque exception execution expected filesystem format
forward_list fstream functional future generator initializer_list iomanip ios iosfwd iostream
istream iterator latch limits list locale map mdspan memory memory_resource mutex new numbers
numeric optional ostream print queue random ranges ratio regex scoped_allocator semaphore set
shared_mutex source_location span spanstream sstream stack stacktrace stdexcept stdfloat stop_token
streambuf string string_view strstream syncstream system_error thread tuple type_traits typeindex
typeinfo unordered_map unordered_set utility valarray variant vector version
'''.split())
LIBRARY_NAMES = frozenset('''assert static_assert NDEBUG NULL EOF WEOF RSIZE_MAX TSS_DTOR_ITERATIONS errno stdin stdout stderr
EDOM EILSEQ ERANGE HUGE_VAL HUGE_VALF HUGE_VALL INFINITY NAN math_errhandling
MATH_ERRNO MATH_ERREXCEPT setjmp va_list va_start va_arg va_end va_copy
bool true false alignas alignof noreturn complex imaginary I imaginary_unit
atomic_init atomic_is_lock_free atomic_load atomic_store atomic_exchange
atomic_compare_exchange_strong atomic_compare_exchange_weak atomic_fetch_add atomic_fetch_sub
atomic_fetch_or atomic_fetch_xor atomic_fetch_and atomic_flag_test_and_set atomic_flag_clear
ATOMIC_VAR_INIT ATOMIC_FLAG_INIT offsetof unreachable thread_local ONCE_FLAG_INIT
and and_eq bitand bitor compl not not_eq or or_eq xor xor_eq
'''.split())
LIBRARY_PATTERN = re.compile(r'^(?:INT|UINT|SIZE|PTRDIFF|SIG_ATOMIC|WCHAR|WINT|CHAR|SCHAR|UCHAR|SHRT|USHRT|LONG|ULONG|LLONG|ULLONG|FLT|DBL|LDBL|DEC|FE_|FP_|PRI|SCN|SIG|LC_|CLOCK|TIME_|SEEK_|EXIT_|RAND_|MB_|BUFSIZ|FOPEN_|FILENAME_|TMP_|L_tmpnam|ATOMIC_|atomic_|memory_order|thrd_|mtx_|cnd_|tss_|M_).*$')


def project_owned(name):
    """还须有项目定义来源；排除库拥有名称及实现保留名称。"""
    return bool(isinstance(name, str) and re.fullmatch(r'[A-Za-z][A-Za-z0-9_]*', name)
                and name.isupper() and '__' not in name and name not in LIBRARY_NAMES and not LIBRARY_PATTERN.fullmatch(name))


@lru_cache(maxsize=1)
def architecture_headers():
    """复用现有生成知识的 headers 类别；读取失败时不扩大信任范围。"""
    root = Path(__file__).resolve().parents[2] / 'rulesets/riscv-porting/generated'
    names = {'riscv_vector.h'}  # RVV 编译器头；仅说明内容不展开，不推定 RVV 支持。
    for filename in ('gcc-x86-entries.json', 'clang-x86-entries.json'):
        try:
            data = json.loads((root / filename).read_text(encoding='utf-8'))
            headers = data.get('headers', ()) if isinstance(data, dict) else ()
            if isinstance(headers, list):
                names.update(name for name in headers if isinstance(name, str) and re.fullmatch(r'[A-Za-z0-9_]+\.h', name))
        except (OSError, ValueError):
            continue
    return frozenset(names)


def header_kind(name):
    if name in STANDARD_HEADERS:
        return 'standard'
    return 'architecture' if name in architecture_headers() else 'unknown'


def scope_record(item, kind, name):
    reason, zh, en = {
        'standard': ('known-standard-header-scoped', '标准头内部未展开；按已提供输入保留项目宏，不验证编译器支持。', 'Standard header contents were not expanded; project macros are scoped to supplied inputs, without verifying compiler support.'),
        'architecture': ('known-architecture-header-scoped', '架构头内部未展开；不排除头自身风险，不推定特性支持。', 'Architecture header contents were not expanded; the header risk is retained and feature support is not assumed.'),
        'project': ('project-header-resolved', '优先采用已提供的同名项目头及其实际宏操作。', 'The supplied project header and its actual macro operations take precedence.'),
        'unknown': ('macro-include-unresolved', '头内容或搜索路径不完整；保留可能的宏副作用。', 'Header contents or search paths are incomplete; possible macro side effects are retained.'),
    }[kind]
    return {'policyVersion': VERSION, 'header': name, 'headerKind': kind,
            'file': item.location.start.path, 'line': item.location.start.line,
            'evidenceId': item.id, 'projectSearch': 'matched' if kind == 'project' else 'no-match',
            'reasonCode': reason, 'description': zh, 'description_en': en}
