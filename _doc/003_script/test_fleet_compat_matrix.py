#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""反向钉：fleet_compat_matrix.py 必须正确解析属性、识别漂移并在 --check 下退出 1/0。"""
import json
import os
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(HERE, "fleet_compat_matrix.py")


def write(root, rel, content):
    path = os.path.join(root, rel)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as fh:
        fh.write(content)


def pom_root(artifact, version, props=None, dep_mgmt=None):
    props_xml = "".join("        <%s>%s</%s>\n" % (k, v, k) for k, v in (props or {}).items())
    dm_xml = ""
    if dep_mgmt:
        dm_xml = "    <dependencyManagement><dependencies>%s</dependencies></dependencyManagement>\n" % dep_mgmt
    return (
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
        "<project xmlns=\"http://maven.apache.org/POM/4.0.0\">\n"
        "    <modelVersion>4.0.0</modelVersion>\n"
        "    <groupId>io.github.yuku123</groupId>\n"
        "    <artifactId>%s</artifactId>\n"
        "    <version>%s</version>\n"
        "    <properties>\n%s    </properties>\n%s"
        "</project>\n" % (artifact, version, props_xml, dm_xml))


def dep(aid, version):
    return ("<dependency><groupId>io.github.yuku123</groupId><artifactId>%s</artifactId>"
            "<version>%s</version></dependency>" % (aid, version))


def make_org(with_drift=True):
    org = tempfile.mkdtemp(prefix="zutil-compat-")
    write(org, "z-util/pom.xml", pom_root("z-util", "${revision}", {"revision": "1.2.23"}))
    write(org, "z-script/pom.xml", pom_root("z-script", "1.0.3", {"revision": "1.0.3"},
          dep_mgmt=dep("z-util-core", "1.2.23") + dep("z-util-parser-json", "1.2.23")))
    write(org, "z-boot/z-boot-parent/pom.xml",
          pom_root("z-boot-parent", "1.2.6", {"z-util.version": "1.2.16"},
                   dep_mgmt=dep("z-util-core", "${z-util.version}")))
    if with_drift:
        write(org, "z-legacy/pom.xml", pom_root("z-legacy", "0.9.0", {}, dep_mgmt=dep("z-util-core", "1.2.0")))
    else:
        os.makedirs(os.path.join(org, "z-boot"), exist_ok=True)
    return org


def run(org, *args):
    return subprocess.run([sys.executable, SCRIPT, "--root", org, *args],
                          capture_output=True, text=True)


def main():
    failures = []

    def expect(cond, name, detail=""):
        print("%s %s" % ("PASS" if cond else "FAIL", name))
        if not cond:
            failures.append(name)
            if detail:
                print(detail)

    org = make_org(with_drift=True)
    try:
        md = run(org)
        expect(md.returncode == 0, "markdown 默认退出 0", md.stderr)
        expect("1.2.23" in md.stdout and "z-script" in md.stdout and "z-boot" in md.stdout,
               "markdown 含当前版本与消费仓", md.stdout)
        expect("z-util.version=1.2.16" in md.stdout, "markdown 识别版本钉", md.stdout)

        js = run(org, "--json")
        expect(js.returncode == 0, "json 退出 0", js.stderr)
        data = json.loads(js.stdout)
        expect(data["currentVersion"] == "1.2.23", "解析 revision 得当前版本", str(data.get("currentVersion")))
        expect("z-legacy" in data["summary"]["driftRepos"], "识别直接依赖漂移仓",
               str(data["summary"]["driftRepos"]))
        expect(any(p["repo"] == "z-boot" for p in data["summary"]["driftPins"]),
               "识别 z-boot 版本钉漂移", str(data["summary"]["driftPins"]))
        by_repo = {r["repo"]: r for r in data["repos"]}
        expect(by_repo["z-script"]["versionsByArtifact"].get("z-util-core") == ["1.2.23"],
               "解析直接版本", str(by_repo["z-script"]["versionsByArtifact"]))
        expect(by_repo["z-boot"]["versionsByArtifact"].get("z-util-core") == ["1.2.16"],
               "解析 ${z-util.version} 占位符", str(by_repo["z-boot"]["versionsByArtifact"]))

        chk = run(org, "--check")
        expect(chk.returncode == 1, "--check 有漂移必须退出 1", chk.stdout)
    finally:
        shutil.rmtree(org, ignore_errors=True)

    clean = make_org(with_drift=False)
    try:
        # z-boot 钉值改成当前版本，全舰队无漂移
        write(clean, "z-boot/z-boot-parent/pom.xml",
              pom_root("z-boot-parent", "1.2.6", {"z-util.version": "1.2.23"},
                       dep_mgmt=dep("z-util-core", "${z-util.version}")))
        chk = run(clean, "--check")
        expect(chk.returncode == 0, "--check 无漂移必须退出 0", chk.stdout + chk.stderr)
    finally:
        shutil.rmtree(clean, ignore_errors=True)

    print("\n%d 项失败" % len(failures))
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
