#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""反向钉：check_ignored_bugs.py 必须「该拦的拦住 + 不该拦的放行」。

判据口径（与守卫一致）：
  - 只扫 `/src/test/` 下的 @Ignore / @org.junit.Ignore / @Disabled / @org.junit.jupiter.api.Disabled；
  - 只在 reason 文本命中禁用词（实现 bug / 是 stub / 逻辑问题 / 待修复 …）时判违规；
  - 裸 @Ignore（无 reason）不在范围内；正当理由（需要数据库等）不命中。
"""
import os
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
GUARD_NAME = "check_ignored_bugs.py"
GUARD = os.path.join(HERE, GUARD_NAME)


def make_repo():
    tmp = tempfile.mkdtemp(prefix="zutil-ignoreguard-")
    script_dir = os.path.join(tmp, "_doc", "003_script")
    os.makedirs(script_dir)
    shutil.copy(GUARD, os.path.join(script_dir, GUARD_NAME))
    return tmp


def write(root, rel, content):
    path = os.path.join(root, rel)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as fh:
        fh.write(content)


def run(root):
    return subprocess.run(
        [sys.executable, os.path.join(root, "_doc", "003_script", GUARD_NAME)],
        capture_output=True, text=True)


def case(name, setup, expect_rc):
    root = make_repo()
    try:
        setup(root)
        result = run(root)
        ok = result.returncode == expect_rc
        print("%s %s（rc=%d，期望 %d）" % ("PASS" if ok else "FAIL", name,
                                            result.returncode, expect_rc))
        if not ok:
            print(result.stdout)
            print(result.stderr)
        return ok
    finally:
        shutil.rmtree(root, ignore_errors=True)


def red_known_bug_reason(root):
    write(root, "mod/src/test/java/com/x/FooTest.java",
          'public class FooTest {\n'
          '    @Ignore("实现 bug，结果与预期不符")\n'
          '    public void t() {}\n'
          '}\n')


def red_known_bug_english(root):
    write(root, "mod/src/test/java/com/x/FooTest.java",
          'public class FooTest {\n'
          '    @org.junit.Ignore("known bug in sum()")\n'
          '    public void t() {}\n'
          '}\n')


def green_legit_reason(root):
    write(root, "mod/src/test/java/com/x/FooTest.java",
          'public class FooTest {\n'
          '    @Ignore("需要外部数据库，环境不具备")\n'
          '    public void t() {}\n'
          '}\n')


def green_bare_ignore(root):
    write(root, "mod/src/test/java/com/x/FooTest.java",
          'public class FooTest {\n'
          '    @Ignore\n'
          '    public void t() {}\n'
          '}\n')


def red_disabled_known_bug(root):
    write(root, "mod/src/test/java/com/x/FooTest.java",
          'public class FooTest {\n'
          '    @Disabled("实现 bug，结果与预期不符")\n'
          '    void t() {}\n'
          '}\n')


def red_qualified_disabled_english(root):
    write(root, "mod/src/test/java/com/x/FooTest.java",
          'public class FooTest {\n'
          '    @org.junit.jupiter.api.Disabled("known bug in sum()")\n'
          '    void t() {}\n'
          '}\n')


def green_disabled_legit_reason(root):
    write(root, "mod/src/test/java/com/x/FooTest.java",
          'public class FooTest {\n'
          '    @Disabled("需要 MySQL 数据库连接")\n'
          '    void t() {}\n'
          '}\n')


def green_bare_disabled(root):
    write(root, "mod/src/test/java/com/x/FooTest.java",
          'public class FooTest {\n'
          '    @Disabled\n'
          '    void t() {}\n'
          '}\n')


def green_main_source_not_scanned(root):
    write(root, "mod/src/main/java/com/x/Foo.java",
          'public class Foo {\n'
          '    @Ignore("实现 bug")\n'
          '    void t() {}\n'
          '}\n')


def main():
    results = [
        case("reason 写「实现 bug」⇒ 必须红", red_known_bug_reason, 1),
        case("reason 写 known bug ⇒ 必须红", red_known_bug_english, 1),
        case("reason 是正当理由 ⇒ 必须绿", green_legit_reason, 0),
        case("裸 @Ignore（无 reason）⇒ 必须绿（不在判据内）", green_bare_ignore, 0),
        case("主源码里的 @Ignore ⇒ 必须绿（只扫测试源码）", green_main_source_not_scanned, 0),
        case("@Disabled 写「实现 bug」⇒ 必须红", red_disabled_known_bug, 1),
        case("@org.junit.jupiter.api.Disabled 写 known bug ⇒ 必须红", red_qualified_disabled_english, 1),
        case("@Disabled 是正当理由 ⇒ 必须绿", green_disabled_legit_reason, 0),
        case("裸 @Disabled（无 reason）⇒ 必须绿（不在判据内）", green_bare_disabled, 0),
    ]
    failed = results.count(False)
    print("\n== 反向钉 %s：%d/%d 通过 ==" % (GUARD_NAME, len(results) - failed, len(results)))
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
