#!/usr/bin/env python3
"""校验 UI 截图用例清单两处一致。

清单有两份：
  - .github/workflows/build.yml 的 job 级 env UI_SCREENSHOT_CASES（决定拉取哪些图）；
  - app/src/debug/.../UiPreviewActivity.kt 的 PreviewCaseHolder.ALL（决定生成哪些图）。
两份不一致时 CI 一定会在截图校验步骤失败，但报错只会说「缺少有效截图 X」，
看不出是清单漏写。这里提前比较，让失败原因直接指向清单本身。

只做集合比较，不关心顺序：截图顺序由 Kotlin 侧的 ALL 决定。
"""

from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parent.parent
WORKFLOW = ROOT / ".github" / "workflows" / "build.yml"
PREVIEW = ROOT / "app/src/debug/kotlin/com/netdiskhub/app/ui/preview/UiPreviewActivity.kt"


def workflow_cases(text: str) -> list[str]:
    match = re.search(r"UI_SCREENSHOT_CASES:\s*>-\n((?:\s{6,}\S.*\n)+)", text)
    if match is None:
        raise SystemExit("build.yml 里找不到 UI_SCREENSHOT_CASES 定义")
    return match.group(1).split()


def preview_cases(text: str) -> list[str]:
    block = re.search(r"val ALL: List<String> = listOf\((.*?)\)", text, re.S)
    if block is None:
        raise SystemExit("UiPreviewActivity.kt 里找不到 PreviewCaseHolder.ALL")
    names = re.findall(r"CASE_([A-Z_]+)", block.group(1))
    return [name.lower() for name in names]


def main() -> int:
    declared = workflow_cases(WORKFLOW.read_text(encoding="utf-8"))
    generated = preview_cases(PREVIEW.read_text(encoding="utf-8"))
    print("build.yml      :", " ".join(declared))
    print("PreviewCaseHolder.ALL:", " ".join(generated))
    if sorted(declared) != sorted(generated):
        missing = sorted(set(generated) - set(declared))
        extra = sorted(set(declared) - set(generated))
        if missing:
            print("::error::build.yml 的 UI_SCREENSHOT_CASES 缺少用例: " + " ".join(missing))
        if extra:
            print("::error::build.yml 的 UI_SCREENSHOT_CASES 多出用例: " + " ".join(extra))
        return 1
    print("OK: 截图用例清单一致，共 " + str(len(declared)) + " 项")
    return 0


if __name__ == "__main__":
    sys.exit(main())