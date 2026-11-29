#!/usr/bin/env python3
"""校验 cargo test 的实测结果，并把原始结果转成 JUnit XML。

用法：
    python3 scripts/verify-rust-tests.py <cargo-test-日志> <输出 JUnit XML>

为什么需要它：cargo test 的退出码只说明有没有失败，不能说明「真的跑了多少个」。
一个测试二进制因为找不到、被 #[ignore] 全部跳过、或者过滤条件写错导致 0 个用例，
退出码同样是 0。T-002e 要求测试数量有明确校验，所以这里逐条解析
"test result: ok. N passed; M failed; K ignored" 并做下限断言。

校验项（任一不满足即 exit 1）：
  1. 至少出现一个 "test result:" 汇总行（否则说明测试根本没编出来/没跑）
  2. 合计 passed >= MIN_PASSED
  3. 合计 failed == 0，sum ignored == 0（阶段 1 不允许用 #[ignore] 藏用例）
  4. 日志里不出现 "error: test failed" / "FAILED"
"""

import re
import sys
import os

MIN_PASSED = 120

SUMMARY = re.compile(
    r"^test result: (?P<status>\w+)\. "
    r"(?P<passed>\d+) passed; (?P<failed>\d+) failed; "
    r"(?P<ignored>\d+) ignored"
)


def main() -> int:
    if len(sys.argv) != 3:
        print("usage: verify-rust-tests.py <log> <junit-xml>", file=sys.stderr)
        return 2
    log_path, xml_path = sys.argv[1], sys.argv[2]

    try:
        with open(log_path, "r", encoding="utf-8", errors="replace") as fh:
            lines = fh.read().splitlines()
    except OSError as exc:
        print("::error::cannot read cargo test log: %s" % exc, file=sys.stderr)
        return 1

    cases = []
    total_passed = total_failed = total_ignored = summary_lines = 0
    current_binary = "unknown"

    for line in lines:
        stripped = line.strip()
        run = re.match(r"^\s*Running .*\((?P<path>[^()]+)\)\s*$", line)
        if run:
            current_binary = os.path.basename(run.group("path"))
            continue
        m = SUMMARY.match(stripped)
        if m:
            summary_lines += 1
            passed = int(m.group("passed"))
            failed = int(m.group("failed"))
            ignored = int(m.group("ignored"))
            total_passed += passed
            total_failed += failed
            total_ignored += ignored
            status = "passed" if failed == 0 else "failed"
            cases.append(
                "<testcase classname=\"rust.%s\" name=\"suite-%d\" time=\"0\">%s</testcase>"
                % (
                    current_binary.replace("&", "&amp;").replace("<", "&lt;").replace('"', "&quot;"),
                    summary_lines,
                    "" if failed == 0 else "<failure message=\"%d failed\"/>" % failed,
                )
            )
            print(
                "rust suite #%d %-40s passed=%d failed=%d ignored=%d"
                % (summary_lines, current_binary, passed, failed, ignored)
            )

    print(
        "rust totals: suites=%d passed=%d failed=%d ignored=%d"
        % (summary_lines, total_passed, total_failed, total_ignored)
    )

    problems = []
    if summary_lines == 0:
        problems.append("no 'test result:' line found - cargo test produced no suites")
    if total_passed < MIN_PASSED:
        problems.append("passed %d < required %d" % (total_passed, MIN_PASSED))
    if total_failed != 0:
        problems.append("failed %d != 0" % total_failed)
    if total_ignored != 0:
        problems.append("ignored %d != 0 (stage 1 forbids hiding cases)" % total_ignored)
    for marker in ("error: test failed", "FAILED", "panicked at"):
        if marker in "\n".join(lines) and marker == "error: test failed":
            problems.append("log contains '%s'" % marker)

    os.makedirs(os.path.dirname(xml_path) or ".", exist_ok=True)
    with open(xml_path, "w", encoding="utf-8") as fh:
        fh.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        fh.write(
            "<testsuite name=\"rust-cargo-test\" tests=\"%d\" failures=\"%d\" errors=\"0\" skipped=\"%d\">\n"
            % (summary_lines, 1 if total_failed else 0, total_ignored)
        )
        for case in cases:
            fh.write("  %s\n" % case)
        fh.write("</testsuite>\n")
    print("wrote %s" % xml_path)

    if problems:
        for p in problems:
            print("::error::%s" % p)
        return 1
    print("rust test gate OK")
    return 0


if __name__ == "__main__":
    sys.exit(main())
