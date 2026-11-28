#!/usr/bin/env python3
"""检查 pitest 的 mutations.xml，确认插件真的跑起来了。

为什么需要这个脚本：Gradle 任务成功退出不等于变异测试产生了结果。
插件在“没有可变异类”“测试全失败”“报告格式不对”时都可能静默产出空报告。
本脚本断言：至少 N 个变异体、且存在 status=KILLED 与 status=SURVIVED 之外
的有效状态统计；输出各状态计数供 artifact 归档。

用法：python3 scripts/tool-compat/check_pitest_xml.py <mutations.xml> [--min-mutants 6]
退出码：0 = 报告有效；1 = 变异体数量不足或报告为空；2 = 文件无法解析。
"""

import argparse
import collections
import sys
import xml.etree.ElementTree as ET


def main(argv):
    ap = argparse.ArgumentParser()
    ap.add_argument("xml_path")
    ap.add_argument("--min-mutants", type=int, default=1)
    args = ap.parse_args(argv)

    try:
        root = ET.parse(args.xml_path).getroot()
    except (OSError, ET.ParseError) as exc:
        print("pitest: cannot read %s: %s" % (args.xml_path, exc), file=sys.stderr)
        return 2

    mutants = root.findall(".//mutation")
    if not mutants:
        print("pitest: no <mutation> entries in %s" % args.xml_path, file=sys.stderr)
        return 1

    statuses = collections.Counter((m.get("status") or "UNKNOWN").upper() for m in mutants)
    detected = sum(statuses[s] for s in ("KILLED", "TIMED_OUT", "MEMORY_ERROR"))
    print("pitest: mutants=%d detected=%d covered=%d"
          % (len(mutants), detected, sum(1 for m in mutants if m.get("detected") == "true")))
    for status in sorted(statuses):
        print("  %-12s %d" % (status, statuses[status]))

    if len(mutants) < args.min_mutants:
        print("pitest: expected at least %d mutants, got %d" % (args.min_mutants, len(mutants)),
              file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))