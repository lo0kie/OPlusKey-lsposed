#!/usr/bin/env python3
r"""中文界面文案标点审计.

检查 `bridge-api/src/main/res/values*/strings.xml` 的文案值, 规则:

1. 不使用中文直角括号, 书名号, 方头括号, 圆角/全角括号与其他全角标点.
2. 中文句子里逗号, 句号, 冒号, 分号, 问号, 叹号统一使用半角形式.
3. 这些标点后面若还有正文, 必须紧跟一个半角空格; 句末与换行不加空格.
4. 版本号, 域名, 协议, 命令前缀等纯 ASCII 技术文本里的标点按词法保留, 不按句读检查.
5. 箭头符号统一禁用并换成半角 `-`, 省略号字符统一禁用并直接删除, `–` 保留.

用法:

    python3 tools/check-copy-punctuation.py
    python3 tools/check-copy-punctuation.py path/to/strings.xml

退出码: 0 = 通过, 1 = 有命中.
"""

from __future__ import annotations

import re
import sys
import unicodedata
import xml.etree.ElementTree as ET
from pathlib import Path

for _stream in (sys.stdout, sys.stderr):
    try:
        _stream.reconfigure(encoding="utf-8", errors="replace")
    except (AttributeError, OSError):
        pass

REPO = Path(__file__).resolve().parent.parent
RES_DIR = REPO / "bridge-api/src/main/res"
DEFAULT_FILES = [RES_DIR / "values/strings.xml", RES_DIR / "values-en/strings.xml"]

CJK = re.compile(r"[\u3400-\u4dbf\u4e00-\u9fff\uf900-\ufaff]")
FORBIDDEN_BRACKETS = set("「」『』｢｣《》〈〉【】〔〕")
FORBIDDEN_QUOTES = set("“”‘’")
FORBIDDEN_ELLIPSES = set("…‥⋯")
ARROW_RANGES = ((0x2190, 0x21FF), (0x27F0, 0x27FF), (0x2900, 0x297F))
FORBIDDEN_ARROWS = set("➜➔➝➞➡➤➣➢➥➦")
SENTENCE_PUNCT = set(",.;:!?")
CLOSERS = set(")]}*_`")


def forbidden_kind(ch: str, chinese: bool) -> str | None:
    code = ord(ch)
    if ch in FORBIDDEN_ARROWS or any(start <= code <= end for start, end in ARROW_RANGES):
        return "箭头符号"
    if ch in FORBIDDEN_ELLIPSES:
        return "省略号"
    if ch in FORBIDDEN_BRACKETS:
        return "中文括号"
    if ch == "\u3000":
        return "全角空格"
    if ord(ch) >= 128 and unicodedata.category(ch)[0] in {"P", "S"}:
        if unicodedata.east_asian_width(ch) in {"F", "W"}:
            return "全角符号"
    if chinese and (ch in FORBIDDEN_QUOTES or ch == "—"):
        return "全角引号或破折号"
    return None


def is_ascii_token(text: str, index: int) -> bool:
    """标点是否处在一段纯 ASCII 技术文本里, 例如版本号或命令前缀."""
    left = index
    while left > 0 and not text[left - 1].isspace() and not CJK.match(text[left - 1]):
        left -= 1
    right = index + 1
    while right < len(text) and not text[right].isspace() and not CJK.match(text[right]):
        right += 1
    token = text[left:right]
    return not CJK.search(token) and any(ch.isascii() and ch.isalnum() for ch in token)


def unescape(value: str) -> str:
    """把原生资源正文还原成界面上真正显示的文本."""
    out: list[str] = []
    index = 0
    while index < len(value):
        ch = value[index]
        if ch == "\\" and index + 1 < len(value):
            nxt = value[index + 1]
            if nxt == "n":
                out.append("\n")
            elif nxt == "t":
                out.append("\t")
            else:
                out.append(nxt)
            index += 2
            continue
        out.append(ch)
        index += 1
    return "".join(out)


def key_lines(raw: str) -> dict[str, int]:
    lines: dict[str, int] = {}
    for number, line in enumerate(raw.splitlines(), 1):
        match = re.match(r'\s*<string\s+name="([^"]+)"', line)
        if match:
            lines[match.group(1)] = number
    return lines


def check_value(key: str, value: str, line: int) -> list[str]:
    problems: list[str] = []
    has_cjk = bool(CJK.search(value))

    for index, ch in enumerate(value):
        kind = forbidden_kind(ch, has_cjk)
        if kind:
            if kind == "箭头符号":
                fix = "请换成半角 `-`."
            elif kind == "省略号":
                fix = "请直接删掉."
            else:
                fix = "请改用半角标点."
            problems.append(
                f"{key}:{line} 文案含{kind} U+{ord(ch):04X} `{ch}`. {fix}"
            )
            continue

        if not has_cjk or ch not in SENTENCE_PUNCT or is_ascii_token(value, index):
            continue

        next_index = index + 1
        if next_index >= len(value):
            continue
        following = value[next_index]
        if following in "\r\n" or following in CLOSERS:
            continue
        if following != " ":
            problems.append(
                f"{key}:{line} 标点 `{ch}` 后需要一个半角空格, 当前后接 `{following}`."
            )
            continue
        if next_index + 1 < len(value) and value[next_index + 1] in {" ", "\t", "\u3000"}:
            problems.append(f"{key}:{line} 标点 `{ch}` 后只能有一个半角空格.")

    return problems


def check_file(path: Path) -> tuple[int, list[str]]:
    raw = path.read_text(encoding="utf-8")
    data = {node.attrib["name"]: unescape(node.text or "") for node in ET.fromstring(raw).findall("string")}
    lines = key_lines(raw)
    problems: list[str] = []
    for key, value in data.items():
        problems.extend(check_value(key, value, lines.get(key, 1)))
    return len(data), problems


def main() -> int:
    paths = [Path(arg) for arg in sys.argv[1:]] or DEFAULT_FILES
    problems: list[str] = []
    checked = 0

    for path in paths:
        if not path.is_file():
            sys.exit(f"文案标点审计: 文件不存在: {path}")
        try:
            count, found = check_file(path)
        except (OSError, ValueError, ET.ParseError, KeyError) as error:
            sys.exit(f"文案标点审计: 读取失败: {path}: {error}")
        checked += count
        for item in found:
            display = path.relative_to(REPO).as_posix() if path.is_relative_to(REPO) else path.as_posix()
            problems.append(f"{display}: {item}")

    print(f"文案 {checked} 条; 命中 {len(problems)} 条.")
    if problems:
        print("\n[不达标]")
        for item in problems:
            print(f"  - {item}")
        return 1
    print("\n[达标] 中文界面文案标点符合约定.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
