#!/usr/bin/env python3
"""断言 cargo-crap 的 --fail-above 门禁语义确实生效。

T-004 要验证的是"工具能不能当门禁用"，不是让产品代码当前的 CRAP 分数
决定本 workflow 的成败：产品代码超标属于 T-104 的输入，写进报告传给下一任务。

判定表：
  超标函数数 > 0 且 --fail-above 退出码 != 0  -> 通过（门禁生效）
  超标函数数 > 0 且 --fail-above 退出码 == 0  -> 失败（--fail-above 无效）
  超标函数数 == 0 且 --fail-above 退出码 == 0 -> 通过
  超标函数数 == 0 且 --fail-above 退出码 != 0 -> 失败（误报）

用法：
  python3 scripts/tool-compat/assert_crap_gate.py \
      --json /tmp/tool-compat/crap-lcov.json \
      --exit-file /tmp/tool-compat/crap-gate.exit \
      --threshold 6 \
      --report /tmp/tool-compat/crap-over-threshold.txt

退出码：0 = 语义正确；1 = 语义不符；2 = 输入无法解析。
"""

import argparse
import json
import sys


def load_entries(path):
    with open(path, encoding="utf-8") as fh:
        data = json.load(fh)
    if isinstance(data, dict) and isinstance(data.get("entries"), list):
        return data["entries"]
    if isinstance(data, list):
        return data
    raise ValueError("no entries array in %s" % path)


def parse_exit(path):
    with open(path, encoding="utf-8") as fh:
        text = fh.read()
    digits = "".join(ch for ch in text.split("exit=")[-1] if ch.isdigit() or ch == "-")
    if not digits:
        raise ValueError("cannot parse exit code from %s: %r" % (path, text[:120]))
    return int(digits)


def main(argv):
    ap = argparse.ArgumentParser()
    ap.add_argument("--json", required=True)
    ap.add_argument("--exit-file", required=True)
    ap.add_argument("--threshold", type=float, default=6.0)
    ap.add_argument("--report")
    args = ap.parse_args(argv)

    try:
        entries = load_entries(args.json)
        gate_exit = parse_exit(args.exit_file)
    except (OSError, ValueError, json.JSONDecodeError) as exc:
        print("crap-gate: %s" % exc, file=sys.stderr)
        return 2

    rows = []
    for entry in entries:
        score = entry.get("crap")
        if not isinstance(score, (int, float)):
            continue
        rows.append((float(score), entry.get("file", "?"), entry.get("function", "?"), entry.get("cyclomatic"), entry.get("coverage")))

    rows.sort(reverse=True)
    over = [row for row in rows if row[0] > args.threshold]

    print("crap-gate: functions=%d over_threshold=%d threshold=%.2f fail_above_exit=%d"
          % (len(rows), len(over), args.threshold, gate_exit))
    for score, path, func, comp, cov in over[:20]:
        print("  OVER %-28s %-34s CRAP=%6.2f comp=%s cov=%s"
              % (path, func, score, comp, ("%.1f%%" % cov) if isinstance(cov, (int, float)) else "?"))

    if args.report:
        with open(args.report, "w", encoding="utf-8") as fh:
            fh.write("# cargo-crap 超阈值函数（threshold %.2f）\n\n" % args.threshold)
            fh.write("本文件是 T-104 的输入，不是 T-004 的失败原因。\n\n")
            fh.write("| CRAP | 文件 | 函数 | 圈复杂度 | 覆盖率 |\n|---|---|---|---|---|\n")
            for score, path, func, comp, cov in over:
                fh.write("| %.2f | %s | %s | %s | %s |\n"
                         % (score, path, func,
                            comp if comp is not None else "?",
                            ("%.1f%%" % cov) if isinstance(cov, (int, float)) else "?"))

    if over and gate_exit == 0:
        print("crap-gate: FAIL --fail-above returned 0 although %d function(s) exceed the threshold" % len(over), file=sys.stderr)
        return 1
    if not over and gate_exit != 0:
        print("crap-gate: FAIL --fail-above returned %d although no function exceeds the threshold" % gate_exit, file=sys.stderr)
        return 1

    print("crap-gate: OK (--fail-above semantics consistent with report)")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
