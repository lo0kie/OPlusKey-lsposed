#!/usr/bin/env python3
r"""i18n 键集合与调用点字面量键审计。

默认中文与英文两份原生资源表的 `<string name>` 必须一致；代码直接写资源名字符串调
`I18n.get` / `I18n.format` / `I18n.getOr`，调用点第一个参数里的字面量键必须都在表里。
漏翻译一条，英文界面会静默掉回中文；调用点写错键名，界面会直接显示键名。
占位符一致性由 `tools/verify-apk.py` 核。

用法（仓库根目录）：`python3 tools/check-i18n-keys.py`
"""

from __future__ import annotations

import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
ZH = REPO / "bridge-api/src/main/res/values/strings.xml"
EN = REPO / "bridge-api/src/main/res/values-en/strings.xml"
SOURCE_ROOTS = sorted(path for path in REPO.glob("*/src") if path.is_dir())
CALL_RE = re.compile(r"\bI18n\.(get|format|getOr)\(")


def load_names(path: Path) -> set[str]:
    return {node.attrib["name"] for node in ET.parse(path).getroot().findall("string")}


def mask_code(text: str) -> str:
    """把注释、字符串与字符字面量换成空格（保留换行），只留下代码供定位调用点。"""
    out = list(text)
    n = len(text)

    def blank(start: int, end: int) -> None:
        for index in range(start, min(end, n)):
            if out[index] != "\n":
                out[index] = " "

    i = 0
    while i < n:
        if text.startswith("//", i):
            end = text.find("\n", i)
            end = n if end < 0 else end
            blank(i, end)
            i = end
        elif text.startswith("/*", i):
            depth = 1
            end = i + 2
            while end < n and depth:
                if text.startswith("/*", end):
                    depth += 1
                    end += 2
                elif text.startswith("*/", end):
                    depth -= 1
                    end += 2
                else:
                    end += 1
            blank(i, end)
            i = end
        elif text.startswith('"""', i):
            end = text.find('"""', i + 3)
            end = n if end < 0 else end + 3
            blank(i, end)
            i = end
        elif text[i] in ('"', "'"):
            quote = text[i]
            end = i + 1
            while end < n:
                if text[end] == "\\":
                    end += 2
                elif text[end] == quote:
                    end += 1
                    break
                else:
                    end += 1
            blank(i, end)
            i = end
        else:
            i += 1
    return "".join(out)


def first_argument_end(masked: str, start: int) -> int | None:
    """从 `(` 之后开始，按括号配对找第一个实参的结束位置（顶层逗号或调用右括号）。"""
    depth = 0
    i = start
    while i < len(masked):
        char = masked[i]
        if char in "([{":
            depth += 1
        elif char == "," and depth == 0:
            return i
        elif char in ")]}":
            if depth == 0:
                return i if char == ")" else None
            depth -= 1
        i += 1
    return None


def string_literals(fragment: str) -> list[str]:
    """取实参文本里的普通字符串字面量；带插值（`$`）的字面量算动态键。"""
    literals: list[str] = []
    i = 0
    n = len(fragment)
    while i < n:
        if fragment.startswith("//", i):
            end = fragment.find("\n", i)
            i = n if end < 0 else end
        elif fragment.startswith("/*", i):
            end = fragment.find("*/", i + 2)
            i = n if end < 0 else end + 2
        elif fragment.startswith('"""', i):
            end = fragment.find('"""', i + 3)
            if end < 0:
                break
            value = fragment[i + 3 : end]
            if "$" not in value:
                literals.append(value)
            i = end + 3
        elif fragment[i] == '"':
            j = i + 1
            chars: list[str] = []
            while j < n:
                if fragment[j] == "\\" and j + 1 < n:
                    chars.append(fragment[j : j + 2])
                    j += 2
                elif fragment[j] == '"':
                    j += 1
                    break
                else:
                    chars.append(fragment[j])
                    j += 1
            value = "".join(chars)
            if "$" not in value:
                literals.append(value)
            i = j
        elif fragment[i] == "'":
            j = i + 1
            while j < n:
                if fragment[j] == "\\" and j + 1 < n:
                    j += 2
                elif fragment[j] == "'":
                    j += 1
                    break
                else:
                    j += 1
            i = j
        else:
            i += 1
    return literals


def scan_call_sites(keys: set[str]) -> tuple[int, int, int, int, list[tuple[Path, int, str]]]:
    files = 0
    calls = 0
    dynamic = 0
    literal_keys: set[str] = set()
    missing: list[tuple[Path, int, str]] = []
    for root in SOURCE_ROOTS:
        for path in sorted(root.rglob("*.kt")):
            files += 1
            text = path.read_text(encoding="utf-8")
            masked = mask_code(text)
            for match in CALL_RE.finditer(masked):
                calls += 1
                end = first_argument_end(masked, match.end())
                if end is None:
                    line = text.count("\n", 0, match.start()) + 1
                    missing.append((path, line, "<括号不配对>"))
                    continue
                literals = string_literals(text[match.end() : end])
                if not literals:
                    dynamic += 1
                    continue
                line = text.count("\n", 0, match.start()) + 1
                for key in literals:
                    literal_keys.add(key)
                    if key not in keys:
                        missing.append((path, line, key))
    return files, calls, dynamic, len(literal_keys), missing


def main() -> int:
    for stream in (sys.stdout, sys.stderr):
        try:
            stream.reconfigure(encoding="utf-8", errors="replace")
        except (AttributeError, OSError):
            pass
    for path in (ZH, EN):
        if not path.is_file():
            sys.exit(f"i18n 键集合审计：文件不存在：{path}")

    zh = load_names(ZH)
    en = load_names(EN)
    only_zh = sorted(zh - en)
    only_en = sorted(en - zh)
    for key in only_zh:
        print(f"values-en/strings.xml 缺这一条：{key}")
    for key in only_en:
        print(f"values-en/strings.xml 多出这一条（默认资源里没有）：{key}")

    print(f"默认资源 {len(zh)} 键；英文资源 {len(en)} 键；两边的键集合{'一致' if not (only_zh or only_en) else '不一致'}")

    files, calls, dynamic, literal_count, missing = scan_call_sites(zh)
    print(
        f"调用点：扫描 {files} 个 Kotlin 文件 / {calls} 处 I18n 调用，"
        f"字面量键 {literal_count} 个（动态键 {dynamic} 处）"
    )
    for path, line, key in missing:
        print(f"{path.relative_to(REPO).as_posix()}:{line} 引用了不存在的键：{key}")
    if missing:
        print(f"调用点字面量键缺失 {len(missing)} 处。")

    if only_zh or only_en or missing:
        return 1
    print("\n[达标] 两份原生资源表键集合一致，调用点字面量键均存在。")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
