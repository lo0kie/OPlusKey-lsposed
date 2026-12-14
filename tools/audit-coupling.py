#!/usr/bin/env python3
"""包级耦合审计：按模块源根检查禁止 import 边，再按物理路径检查 `:bridge-api` 的内部区域。

模块化后源根分散在 12 个 Gradle 模块；模块间判据按**包**来写，不按物理目录个数写。
`:bridge-api` 内部另有一套判据：`bridge/host/**` 与 `bridge/inject/**` 各自只在自己的进程里执行，
互相不许引用；`common`（bridge/ 根）只许经声明的通道端口跨区。见 `audit_bridge_areas`。
"""
import re
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parents[1]
SETTINGS = REPO / 'settings.gradle.kts'


def settings_modules() -> set[str]:
    text = SETTINGS.read_text(encoding='utf-8')
    return set(re.findall(r'^\s*include\(\s*["\']:([^"\']+)["\']\s*\)', text, re.M))

# 只列真正含源码的模块根；空模块或未拆出的目录不参与扫描。
ROOTS = [
    REPO / 'app/src/main/java/com/lookie/opluskey',
    REPO / 'app/src/debug/java/com/lookie/opluskey',
    REPO / 'app/src/release/java/com/lookie/opluskey',
    REPO / 'app/src/releaseLog/java/com/lookie/opluskey',
    REPO / 'core/src/main/java/com/lookie/opluskey',
    REPO / 'command/src/main/java/com/lookie/opluskey',
    REPO / 'contract/src/main/java/com/lookie/opluskey',
    REPO / 'domain/src/main/java/com/lookie/opluskey',
    REPO / 'config/src/main/java/com/lookie/opluskey',
    REPO / 'wire/src/main/java/com/lookie/opluskey',
    REPO / 'designsystem/src/main/java/com/lookie/opluskey',
    REPO / 'ui/src/main/java/com/lookie/opluskey',
    REPO / 'ui/src/debug/java/com/lookie/opluskey',
    REPO / 'ui/src/release/java/com/lookie/opluskey',
    REPO / 'ui/src/releaseLog/java/com/lookie/opluskey',
    REPO / 'inject/src/main/java/com/lookie/opluskey',
    REPO / 'host/src/main/java/com/lookie/opluskey',
    REPO / 'bridge-api/src/main/java/com/lookie/opluskey',
]

IMPORT = re.compile(r'^\s*import\s+([\w.]+)')
PACKAGE = re.compile(r'^\s*package\s+([\w.]+)', re.M)

# ---------------------------------------------------------------- bridge-api 内部区域
#
# `:bridge-api` 一个模块里同时住着两侧的东西。区域**只按物理路径判**：
#   bridge/            → common（跨进程通道的协议常量 + 双侧共用的反射 / Hook 工具）
#   bridge/host/**     → host  （只在宿主进程里执行）
#   bridge/inject/**   → inject（只在 system_server 里执行）
#
# 三条判据（都要成立）：
#   1. 每个文件的 `package` 必须与它所在的区域目录一致 —— 否则「按路径判」本身就是假的；
#   2. inject 不许引用 bridge.host，host 不许引用 bridge.inject（含 FQ 写法，不只看 import）；
#   3. common 跨区只许经**端口**：各通道的 `*Sender`（host 半边）与 `*Handler`（inject 半边）。
#      通道对象本身（常量 + 委派）留在 common —— 两侧都必须认识它。
BRIDGE_ROOT = REPO / 'bridge-api/src/main/java/com/lookie/opluskey/bridge'
BRIDGE_PKG = 'com.lookie.opluskey.bridge'
BRIDGE_PORTS = {
    'StatusBarSender', 'SettingSender', 'ProcessSender', 'FlexibleWindowSender',
    'StatusBarHandler', 'SettingHandler', 'ProcessHandler', 'FlexibleWindowHandler',
}


def bridge_area(path):
    """按物理路径定区域（不看 package —— package 是被这条判据检查的对象）。"""
    parts = path.relative_to(BRIDGE_ROOT).parts
    if len(parts) > 1 and parts[0] == 'inject':
        return 'inject'
    if len(parts) > 1 and parts[0] == 'host':
        return 'host'
    return 'common'


def bridge_expected_pkg(area):
    return BRIDGE_PKG if area == 'common' else f'{BRIDGE_PKG}.{area}'


def cross_area_symbol(name):
    """这条 import 跨到了哪个区、引的是哪个符号；不跨区返回 (None, None)。"""
    for area in ('inject', 'host'):
        prefix = f'{BRIDGE_PKG}.{area}.'
        if name.startswith(prefix):
            return area, name[len(prefix):].split('.')[0]
    return None, None


def audit_bridge_areas(problems):
    counts = {'common': 0, 'host': 0, 'inject': 0}
    if not BRIDGE_ROOT.exists():
        return counts
    for path in sorted(BRIDGE_ROOT.rglob('*.kt')):
        area = bridge_area(path)
        counts[area] += 1
        rel = path.relative_to(REPO)
        text = path.read_text(encoding='utf-8', errors='replace')

        found = PACKAGE.search(text)
        expected = bridge_expected_pkg(area)
        if found is None or found.group(1) != expected:
            got = found.group(1) if found else '（没有 package 行）'
            problems.append(f'{rel}: package {got} 与物理区域 {area} 不符（应为 {expected}）')

        for lineno, line in enumerate(text.splitlines(), 1):
            hit = IMPORT.match(line)
            if hit:
                name = hit.group(1)
                other, symbol = cross_area_symbol(name)
                if other is None or other == area:
                    continue
                if area == 'common' and symbol in BRIDGE_PORTS:
                    continue          # 通道端口：声明过的跨区委派
                if area == 'common':
                    problems.append(
                        f'{rel}:{lineno}: common 区域只许经通道端口（*Sender / *Handler）跨区，'
                        f'禁止 import {name}',
                    )
                else:
                    problems.append(f'{rel}:{lineno}: {area} 区域禁止反向引用 {name}')
                continue

            stripped = line.strip()
            if stripped.startswith(('*', '//', '/*')):
                continue              # 注释里提到包名不算引用
            for other in ('inject', 'host'):
                if other == area:
                    continue
                marker = f'{BRIDGE_PKG}.{other}.'
                at = line.find(marker)
                if at < 0:
                    continue
                symbol = re.match(r'[A-Za-z_][A-Za-z0-9_]*', line[at + len(marker):])
                if area == 'common' and symbol and symbol.group(0) in BRIDGE_PORTS:
                    continue          # 端口同样允许写全名
                problems.append(f'{rel}:{lineno}: {area} 区域出现 {other} 区的全限定引用')
    return counts


BLUEPRINT = {
    'bridge-api': [
        r'^androidx\.',
        r'^io\.github\.suqi8\.',
        r'^io\.github\.lyxnx\.',
        r'^com\.lookie\.opluskey\.ui\b',
        r'^com\.lookie\.opluskey\.host\b',
        r'^com\.lookie\.opluskey\.command\b',
    ],
    'inject': [
        r'^androidx\.',
        r'^io\.github\.suqi8\.',
        r'^com\.lookie\.opluskey\.ui\b',
        r'^com\.lookie\.opluskey\.bridge\.host\b',
        r'^com\.lookie\.opluskey\.host\b',
        r'^com\.lookie\.opluskey\.command\b',
        r'^com\.lookie\.opluskey\.core\.config\b',
    ],
    'command': [
        r'^com\.lookie\.opluskey\.ui\b',
        r'^com\.lookie\.opluskey\.inject\b',
        r'^com\.lookie\.opluskey\.host\b',
        r'^com\.lookie\.opluskey\.bridge\.host\b',
    ],
    'core': [
        r'^com\.lookie\.opluskey\.ui\b',
        r'^com\.lookie\.opluskey\.inject\b',
        r'^com\.lookie\.opluskey\.host\b',
    ],
    'contract': [
        r'^android\.',
        r'^androidx\.',
        r'^com\.lookie\.opluskey\.config\b',
        r'^com\.lookie\.opluskey\.ui\b',
        r'^com\.lookie\.opluskey\.inject\b',
        r'^com\.lookie\.opluskey\.host\b',
    ],
    'domain': [
        r'^android\.',
        r'^androidx\.',
        r'^com\.lookie\.opluskey\.config\b',
        r'^com\.lookie\.opluskey\.ui\b',
        r'^com\.lookie\.opluskey\.inject\b',
        r'^com\.lookie\.opluskey\.host\b',
    ],
    'config': [
        r'^androidx\.',
        r'^io\.github\.suqi8\.',
        r'^com\.lookie\.opluskey\.ui\b',
        r'^com\.lookie\.opluskey\.inject\b',
        r'^com\.lookie\.opluskey\.host\b',
        r'^com\.lookie\.opluskey\.command\b',
        r'^com\.lookie\.opluskey\.bridge\.host\b',
    ],
    'wire': [
        r'^androidx\.',
        r'^com\.lookie\.opluskey\.config\b',
        r'^com\.lookie\.opluskey\.ui\b',
        r'^com\.lookie\.opluskey\.inject\b',
        r'^com\.lookie\.opluskey\.host\b',
        r'^com\.lookie\.opluskey\.command\b',
    ],
    'designsystem': [
        r'^com\.lookie\.opluskey\.inject\b',
        r'^com\.lookie\.opluskey\.host\b',
        r'^com\.lookie\.opluskey\.command\b',
        r'^com\.lookie\.opluskey\.bridge\.(host|inject)\b',
    ],
    'ui': [
        r'^com\.lookie\.opluskey\.inject\b',
        r'^com\.lookie\.opluskey\.bridge\.inject\b',
    ],
    'host': [
        r'^com\.lookie\.opluskey\.ui\b',
        r'^com\.lookie\.opluskey\.inject\b',
        r'^com\.lookie\.opluskey\.bridge\.inject\b',
    ],
}

# 新模块默认无规则会静默漏扫；app 是组合根，按设计 import 所有进程侧模块，显式列入白名单。
NO_RULES = {'app'}


def module_of(path: Path) -> str:
    for root in ROOTS:
        try:
            path.relative_to(root)
            parts = root.relative_to(REPO).parts
            return parts[0]
        except ValueError:
            continue
    return 'unknown'


def main() -> int:
    problems = []
    scanned_modules = set()
    known_modules = set(BLUEPRINT) | NO_RULES
    root_modules = {root.relative_to(REPO).parts[0] for root in ROOTS}
    for module in sorted(settings_modules() - root_modules):
        problems.append(f'{module}: settings.gradle.kts 中有模块，但 ROOTS 没有扫描根')
    for root in ROOTS:
        if not root.exists():
            continue
        module = module_of(root)
        if module not in known_modules:
            problems.append(f'{module}: 没有 BLUEPRINT 规则，也未列入 NO_RULES 白名单')
            continue
        patterns = BLUEPRINT.get(module, [])
        if patterns:
            scanned_modules.add(module)
        for path in root.rglob('*.kt'):
            text = path.read_text(encoding='utf-8', errors='replace')
            for lineno, line in enumerate(text.splitlines(), 1):
                match = IMPORT.match(line)
                if not match:
                    continue
                name = match.group(1)
                for pattern in patterns:
                    if re.search(pattern, name):
                        rel = path.relative_to(REPO)
                        problems.append(f'{rel}:{lineno}: {module} 禁止 import {name}')
    bridge = audit_bridge_areas(problems)
    unconfigured = sorted(set(BLUEPRINT) - scanned_modules)
    if unconfigured:
        problems.append(f'BLUEPRINT 中配置了规则但当前未扫到源码根：{", ".join(unconfigured)}')
    for problem in problems:
        print(problem)
    print(
        'bridge-api 区域：'
        f'common {bridge["common"]} / host {bridge["host"]} / inject {bridge["inject"]}；'
        f'跨区端口 {len(BRIDGE_PORTS)} 个（*Sender 归 host、*Handler 归 inject）',
    )
    print(f'耦合审计：{len(problems)} 条禁止边')
    return 1 if problems else 0


if __name__ == '__main__':
    sys.exit(main())
