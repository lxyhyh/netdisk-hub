#!/usr/bin/env python3
"""从 JaCoCo XML 计算 CRAP 指标（Kotlin/JVM 侧 CRAP 的替代实现）。

背景：ADR-001 的 Kotlin 侧候选在 Maven 生态中不存在可用工具（T-004 复核结论）。
替代方案：JaCoCo 0.8.x 产出的 XML 报告里，每个 <method> 自带 COMPLEXITY 与
INSTRUCTION 计数器，足以按 CRAP 原始定义计算：

    CRAP(m) = comp^2 * (1 - cov)^3 + comp

其中 comp = 圈复杂度，cov = 覆盖率（0..1）。覆盖率取 INSTRUCTION 计数器优先，
缺失时退回 LINE 计数器。

用法：
    python3 scripts/tool-compat/crap_from_jacoco.py <jacoco.xml> [--threshold 6]
             [--top 20] [--json out.json] [--quiet]
             [--include com.netdiskhub.app] [--exclude com.netdiskhub.app.ProviderProbe]

--include / --exclude 可重复，按类名前缀匹配：include 先筛（留空表示全收），
exclude 再剔除。质量门禁必须用它们排除两类代码——UniFFI 生成的绑定
（com.netdiskhub.core.*）是生成代码；ProviderProbe 这类纯编译期探针在宿主机上
没有可执行路径，覆盖率恒为 0，纳入门禁只会让门禁永远红。

退出码：0 = 有数据且全部方法 <= 阈值；1 = 存在超阈值方法；2 = 输入或解析错误
（含「筛选后一个方法都不剩」，防止 include 写错导致门禁空跑通过）。
"""

import argparse
import json
import sys
import xml.etree.ElementTree as ET


def _counter(node, kind):
    for c in node.findall("counter"):
        if c.get("type") == kind:
            return int(c.get("covered", "0")), int(c.get("missed", "0"))
    return None


def coverage_of(method):
    for kind in ("INSTRUCTION", "LINE", "BRANCH"):
        pair = _counter(method, kind)
        if pair is not None:
            covered, missed = pair
            total = covered + missed
            if total == 0:
                continue
            return covered / total, kind
    return None, None


def complexity_of(node):
    pair = _counter(node, "COMPLEXITY")
    if pair is None:
        return None
    covered, missed = pair
    return covered + missed


def crap(comp, cov):
    return round(comp * comp * (1.0 - cov) ** 3 + comp, 2)


def _matches(cls_name, prefixes):
    if not prefixes:
        return True
    # 嵌套类与匿名 lambda 在字节码里用 $ 连接，例如
    # com.x.FooKt$Foo$1$1；只按 . 前缀匹配会漏掉它们。
    for p in prefixes:
        if cls_name == p or cls_name.startswith(p + ".") or cls_name.startswith(p + "$"):
            return True
    return False


def collect(xml_path, includes=(), excludes=()):
    root = ET.parse(xml_path).getroot()
    rows = []
    for pkg in root.findall("package"):
        pkg_name = pkg.get("name", "")
        for cls in pkg.findall("class"):
            cls_name = cls.get("name", "")
            dotted = cls_name.replace("/", ".")
            if not _matches(dotted, includes) or (excludes and _matches(dotted, excludes)):
                continue
            for method in cls.findall("method"):
                name = method.get("name", "")
                desc = method.get("desc", "")
                comp = complexity_of(method)
                cov, basis = coverage_of(method)
                if comp is None:
                    continue
                if cov is None:
                    cov, basis = 0.0, "none"
                rows.append({
                    "package": pkg_name,
                    "class": dotted,
                    "method": name,
                    "desc": desc,
                    "line": int(method.get("line", "0") or 0),
                    "complexity": comp,
                    "coverage": round(cov, 4),
                    "coverageBasis": basis,
                    "crap": crap(comp, cov),
                })
    rows.sort(key=lambda r: r["crap"], reverse=True)
    return rows


def main(argv):
    ap = argparse.ArgumentParser()
    ap.add_argument("xml")
    ap.add_argument("--threshold", type=float, default=6.0)
    ap.add_argument("--top", type=int, default=20)
    ap.add_argument("--json")
    ap.add_argument("--quiet", action="store_true")
    ap.add_argument("--include", action="append", default=[], metavar="PREFIX",
                    help="只统计类名前缀命中的类，可重复")
    ap.add_argument("--exclude", action="append", default=[], metavar="PREFIX",
                    help="剔除类名前缀命中的类，可重复")
    args = ap.parse_args(argv)

    try:
        rows = collect(args.xml, args.include, args.exclude)
    except (OSError, ET.ParseError) as exc:
        print("crap: cannot read %s: %s" % (args.xml, exc), file=sys.stderr)
        return 2

    if not rows:
        print("crap: no methods left after filtering in %s (include=%s exclude=%s)"
              % (args.xml, args.include or "-", args.exclude or "-"), file=sys.stderr)
        return 2

    over = [r for r in rows if r["crap"] > args.threshold]
    worst = rows[0]
    print("crap: methods=%d over_threshold=%d threshold=%.2f" % (len(rows), len(over), args.threshold))
    print("crap: worst=%s.%s CRAP=%.2f (comp=%d cov=%.2f via %s)"
          % (worst["class"], worst["method"], worst["crap"], worst["complexity"],
             worst["coverage"], worst["coverageBasis"]))
    if not args.quiet:
        for r in rows[: args.top]:
            flag = "FAIL" if r["crap"] > args.threshold else "ok"
            print("  %-4s %7.2f  %s.%s (comp=%d cov=%.2f)"
                  % (flag, r["crap"], r["class"], r["method"], r["complexity"], r["coverage"]))
    if args.json:
        with open(args.json, "w", encoding="utf-8") as fh:
            json.dump({"threshold": args.threshold, "methods": rows}, fh, indent=2)
        print("crap: json written to %s" % args.json)
    return 1 if over else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
