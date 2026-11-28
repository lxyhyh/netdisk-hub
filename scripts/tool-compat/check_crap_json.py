#!/usr/bin/env python3
"""检查 cargo-crap 的 JSON 输出（带 lcov 的真实 CRAP）并做阈值判定。

cargo-crap 0.10.0 的 --format json 在 --summary 下输出聚合统计，在默认模式输出
每个函数的对象。本脚本两种都接受：只要能证明 “有数据 + 超阈值数量” 即可。

用法：python3 scripts/tool-compat/check_crap_json.py <json> [--threshold 6]
退出码：0 = 全部达标；1 = 存在超阈值函数；2 = 输入无法解析或没有数据。
"""

import argparse
import json
import sys


def iter_functions(node):
    """递归找出所有带 crap / score 字段的函数对象。"""
    if isinstance(node, dict):
        score = None
        for key in ("crap", "crapScore", "score"):
            if key in node and isinstance(node[key], (int, float)):
                score = float(node[key])
                break
        if score is not None:
            yield {
                "name": node.get("name") or node.get("function") or "?",
                "file": node.get("file") or node.get("path") or "?",
                "score": score,
            }
        for value in node.values():
            yield from iter_functions(value)
    elif isinstance(node, list):
        for item in node:
            yield from iter_functions(item)


def main(argv):
    ap = argparse.ArgumentParser()
    ap.add_argument("json_path")
    ap.add_argument("--threshold", type=float, default=6.0)
    args = ap.parse_args(argv)

    try:
        with open(args.json_path, encoding="utf-8") as fh:
            data = json.load(fh)
    except (OSError, json.JSONDecodeError) as exc:
        print("crap-json: cannot read %s: %s" % (args.json_path, exc), file=sys.stderr)
        return 2

    rows = list(iter_functions(data))
    if not rows:
        # --summary 模式只有聚合数字，没有逐函数行；这时用 summary 里的计数判定。
        summary = data if isinstance(data, dict) else {}
        analysed = summary.get("analyzed") or summary.get("totalAnalyzed")
        crappy = summary.get("crappy") or summary.get("totalCrappy")
        print("crap-json: no per-function rows; summary analyzed=%s crappy=%s" % (analysed, crappy))
        if crappy is None:
            print("crap-json: neither functions nor crappy count present", file=sys.stderr)
            return 2
        if int(crappy) > 0:
            print("crap-json: %s function(s) above threshold" % crappy)
            return 1
        return 0

    rows.sort(key=lambda r: r["score"], reverse=True)
    over = [r for r in rows if r["score"] > args.threshold]
    print("crap-json: functions=%d over_threshold=%d threshold=%.2f"
          % (len(rows), len(over), args.threshold))
    for row in rows[:10]:
        print("  %s.%s CRAP=%.2f" % (row["file"], row["name"], row["score"]))
    return 1 if over else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))