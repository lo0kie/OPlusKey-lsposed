#!/usr/bin/env python3
r"""i18n 键集合审计 —— 默认中文与英文两份原生资源表的 `<string name>` 必须一致。

代码直接用资源名字符串调 `I18n.get`，不再经过常量表；两份 XML 是唯一的文案真源。
漏翻译一条，英文界面会静默掉回中文；多出一条孤儿键，下一次按中文抄一遍时会被带回界面。
占位符一致性由 `tools/verify-apk.py` 核。

用法（仓库根目录）：`python3 tools/check-i18n-keys.py`
"""

from __future__ import annotations

import sys
import xml.etree.ElementTree as ET
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
ZH = REPO / "bridge-api/src/main/res/values/strings.xml"
EN = REPO / "bridge-api/src/main/res/values-en/strings.xml"


def load_names(path: Path) -> set[str]:
    return {node.attrib["name"] for node in ET.parse(path).getroot().findall("string")}


def main() -> int:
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
    if only_zh or only_en:
        return 1
    print("\n[达标] 两份原生资源表键集合一致。")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
