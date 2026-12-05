#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""反向钉：check_duplicate_classes.py 必须「该拦的拦住 + 不该拦的放行」。

为什么要有它（z-opc 守卫的同款口径）：一道没测过的闸门比没有闸门更危险 ——
它可能永远 fail-closed 把发布堵死，或者永远放行等于没加。
本脚本把守卫拷进临时假仓（守卫按「脚本所在仓根」定位扫描范围），喂四种形态，
断言退出码必须落在期望值上。
"""
import os
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
GUARD_NAME = "check_duplicate_classes.py"
GUARD = os.path.join(HERE, GUARD_NAME)


def make_repo():
    tmp = tempfile.mkdtemp(prefix="zutil-dupguard-")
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


def red_cross_module(root):
    write(root, "mod-a/src/main/java/com/x/Foo.java", "package com.x;\npublic class Foo {}\n")
    write(root, "mod-b/src/main/java/com/x/Foo.java", "package com.x;\npublic class Foo {}\n")


def green_different_package(root):
    write(root, "mod-a/src/main/java/com/x/Foo.java", "package com.x;\npublic class Foo {}\n")
    write(root, "mod-b/src/main/java/com/y/Foo.java", "package com.y;\npublic class Foo {}\n")


def green_same_module(root):
    # 同一模块内两份同包同名 —— 那是编译期错误，不属于本守卫的「跨模块」判据
    write(root, "mod-a/src/main/java/com/x/Foo.java", "package com.x;\npublic class Foo {}\n")
    write(root, "mod-a/src/main/java/com/x/sub/Foo.java", "package com.x;\npublic class Foo {}\n")


def green_empty(root):
    pass


def main():
    results = [
        case("跨模块同包同名 ⇒ 必须红", red_cross_module, 1),
        case("不同包同名 ⇒ 必须绿", green_different_package, 0),
        case("同模块内重复 ⇒ 必须绿（不属本守卫判据）", green_same_module, 0),
        case("空仓 ⇒ 必须绿", green_empty, 0),
    ]
    failed = results.count(False)
    print("\n== 反向钉 %s：%d/%d 通过 ==" % (GUARD_NAME, len(results) - failed, len(results)))
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
