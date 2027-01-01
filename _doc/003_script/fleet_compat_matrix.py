#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""fleet_compat_matrix.py — 跨仓 z-util 依赖兼容性矩阵。

扫描组织根下各兄弟仓（含 z-boot/z-script/业务仓）的 pom.xml，统计：
  * 当前 z-util 仓的发布版本（根 pom 的 revision / version）；
  * 每个消费仓对 z-util-* 构件的直接/托管依赖版本（解析 ${...} 属性）；
  * 版本管理属性钉（如 z-boot-parent 的 `<z-util.version>`）；
  * 相对当前 z-util 版本的漂移仓/漂移钉。

用法：
    python3 _doc/003_script/fleet_compat_matrix.py             # markdown 报告（默认）
    python3 _doc/003_script/fleet_compat_matrix.py --json      # JSON 报告
    python3 _doc/003_script/fleet_compat_matrix.py --check     # 有漂移即退出码 1
    python3 _doc/003_script/fleet_compat_matrix.py --root <dir> # 指定组织根（自测用）
"""
import json
import os
import re
import sys
import xml.etree.ElementTree as ET

HERE = os.path.dirname(os.path.abspath(__file__))
SKIP_DIRS = {"target", "node_modules", ".git", ".idea", ".cache"}
PROP_RE = re.compile(r"\$\{([^}]+)\}")


def find_repo_root(start):
    cur = start
    while True:
        if os.path.isdir(os.path.join(cur, ".git")):
            return cur
        parent = os.path.dirname(cur)
        if parent == cur:
            raise SystemExit("向上找不到 .git，无法定位仓根（fail-closed）")
        cur = parent


def strip_ns(tag):
    return tag.rsplit("}", 1)[-1] if "}" in tag else tag


def parse_pom(path):
    try:
        root = ET.parse(path).getroot()
    except (ET.ParseError, OSError):
        return None
    for el in root.iter():
        el.tag = strip_ns(el.tag)
    props = {}
    props_el = root.find("properties")
    if props_el is not None:
        for child in props_el:
            if child.text and child.text.strip():
                props[child.tag] = child.text.strip()
    version = ""
    v_el = root.find("version")
    if v_el is not None and v_el.text:
        version = v_el.text.strip()
    artifact_id = ""
    a_el = root.find("artifactId")
    if a_el is not None and a_el.text:
        artifact_id = a_el.text.strip()
    deps = []
    for dep in root.findall(".//dependencies/dependency"):
        gid = dep.find("groupId")
        aid = dep.find("artifactId")
        ver = dep.find("version")
        if aid is None or not aid.text:
            continue
        deps.append({
            "groupId": (gid.text or "").strip() if gid is not None else "",
            "artifactId": aid.text.strip(),
            "version": (ver.text or "").strip() if ver is not None else "",
        })
    return {"props": props, "version": version, "artifactId": artifact_id, "deps": deps}


def resolve(value, props, rounds=8):
    if not value:
        return value
    out = value
    for _ in range(rounds):
        changed = False

        def repl(m):
            key = m.group(1)
            if key in props and props[key] != m.group(0):
                return props[key]
            return m.group(0)

        nxt = PROP_RE.sub(repl, out)
        if nxt != out:
            out = nxt
            changed = True
        if not changed or "${" not in out:
            break
    return out


def iter_poms(repo_dir):
    for dirpath, dirnames, filenames in os.walk(repo_dir):
        dirnames[:] = [d for d in dirnames if d not in SKIP_DIRS]
        if "pom.xml" in filenames:
            yield os.path.join(dirpath, "pom.xml")


def is_zutil_artifact(group_id, artifact_id):
    return artifact_id.startswith("z-util") or (group_id == "io.github.yuku123" and artifact_id.startswith("z-util"))


def current_zutil_version(zutil_dir):
    root_pom = os.path.join(zutil_dir, "pom.xml")
    if not os.path.isfile(root_pom):
        return None
    parsed = parse_pom(root_pom)
    if parsed is None:
        return None
    props = dict(parsed["props"])
    v = parsed["version"] or props.get("revision", "")
    resolved = resolve(v, props)
    if "${" in resolved:
        resolved = props.get("revision", resolved)
    # 再多解一层（revision 与其它属性互相引用时）
    return resolve(resolved, props)


def scan_repo(org, name):
    repo_dir = os.path.join(org, name)
    poms = list(iter_poms(repo_dir))
    if not poms:
        return None
    merged_props = {}
    parsed_poms = []
    for pom in poms:
        parsed = parse_pom(pom)
        if parsed is None:
            continue
        parsed_poms.append((pom, parsed))
        for k, v in parsed["props"].items():
            if k not in merged_props or (k == "revision" and k not in merged_props.get("_keys", set())):
                merged_props.setdefault(k, v)
    refs = []
    pins = []
    for pom, parsed in parsed_poms:
        rel = os.path.relpath(pom, repo_dir).replace(os.sep, "/")
        local_props = dict(merged_props)
        local_props.update(parsed["props"])
        if parsed["version"]:
            local_props.setdefault("project.version", parsed["version"])
        for pname, pval in parsed["props"].items():
            if re.match(r"^z[-.]util[-.]version$", pname, re.I):
                pins.append({
                    "pom": rel,
                    "property": pname,
                    "value": pval,
                    "resolved": resolve(pval, local_props),
                })
        for dep in parsed["deps"]:
            if not is_zutil_artifact(dep["groupId"], dep["artifactId"]):
                continue
            ver = dep["version"]
            if not ver and "project.version" not in dep:
                # 缺 version 说明由外部 BOM 托管，记录为 inherited
                resolved = "inherited"
            else:
                resolved = resolve(ver, local_props) if ver else "inherited"
            refs.append({
                "pom": rel,
                "artifactId": dep["artifactId"],
                "version": resolved,
                "declared": ver,
            })
    # 去重（同一 pom 里 dependencyManagement 与 dependencies 各写一次）
    uniq = []
    seen = set()
    for r in refs:
        key = (r["pom"], r["artifactId"], r["version"])
        if key not in seen:
            seen.add(key)
            uniq.append(r)
    return {"repo": name, "pomCount": len(parsed_poms), "refs": uniq, "pins": pins}


def build_matrix(org):
    zutil_dir = os.path.join(org, "z-util")
    current = current_zutil_version(zutil_dir)
    repos = []
    for name in sorted(os.listdir(org)):
        full = os.path.join(org, name)
        if not os.path.isdir(full) or name.startswith((".", "_")) or name == "z-util":
            continue
        info = scan_repo(org, name)
        if info is not None:
            repos.append(info)
    artifact_counts = {}
    drift_repos = []
    drift_pins = []
    for r in repos:
        versions_by_artifact = {}
        repo_drift = False
        for ref in r["refs"]:
            versions_by_artifact.setdefault(ref["artifactId"], set()).add(ref["version"])
            artifact_counts[ref["artifactId"]] = artifact_counts.get(ref["artifactId"], 0) + 1
            if current and ref["version"] != "inherited" and "${" not in ref["version"] \
                    and ref["version"] != current:
                repo_drift = True
        for pin in r["pins"]:
            if current and "${" not in pin["resolved"] and pin["resolved"] != current:
                pin["drift"] = True
                drift_pins.append({"repo": r["repo"], **pin})
            else:
                pin["drift"] = False
        r["versionsByArtifact"] = {k: sorted(v) for k, v in sorted(versions_by_artifact.items())}
        r["drift"] = repo_drift
        if repo_drift:
            drift_repos.append(r["repo"])
    return {
        "currentVersion": current,
        "repos": repos,
        "summary": {
            "consumerRepos": len([r for r in repos if r["refs"] or r["pins"]]),
            "scannedRepos": len(repos),
            "artifactReferences": dict(sorted(artifact_counts.items())),
            "driftRepos": drift_repos,
            "driftPins": drift_pins,
        },
    }


def render_markdown(matrix):
    lines = []
    cur = matrix["currentVersion"] or "unknown"
    s = matrix["summary"]
    lines.append("# z-util 跨仓兼容性矩阵")
    lines.append("")
    lines.append("- 当前 z-util 版本: `%s`" % cur)
    lines.append("- 扫描仓数: %d，其中引用 z-util 的消费仓: %d" % (s["scannedRepos"], s["consumerRepos"]))
    lines.append("- 引用最多的构件:")
    for art, cnt in sorted(s["artifactReferences"].items(), key=lambda kv: (-kv[1], kv[0]))[:8]:
        lines.append("  - `%s`: %d 个 POM" % (art, cnt))
    lines.append("- 存在版本漂移的仓: %s" % (", ".join("`%s`" % r for r in s["driftRepos"]) or "无"))
    lines.append("")
    lines.append("| 仓 | POM 数 | z-util 构件@版本 | 版本钉 | 状态 |")
    lines.append("| --- | --- | --- | --- | --- |")
    for r in matrix["repos"]:
        if not r["refs"] and not r["pins"]:
            continue
        vers = "; ".join("%s@%s" % (k, ",".join(v)) for k, v in r["versionsByArtifact"].items())
        pin_txt = "; ".join("%s=%s" % (p["property"], p["resolved"]) for p in r["pins"]) or "-"
        status = "drift" if r["drift"] or any(p["drift"] for p in r["pins"]) else "ok"
        lines.append("| %s | %d | %s | %s | %s |" % (r["repo"], r["pomCount"], vers, pin_txt, status))
    lines.append("")
    if s["driftPins"]:
        lines.append("## 漂移的版本钉")
        lines.append("")
        for p in s["driftPins"]:
            lines.append("- `%s` %s `%s` = %s（当前 %s）" % (
                p["repo"], p["pom"], p["property"], p["resolved"], cur))
    return "\n".join(lines) + "\n"


def has_drift(matrix):
    s = matrix["summary"]
    return bool(s["driftRepos"] or s["driftPins"])


def main(argv=None):
    argv = list(sys.argv[1:] if argv is None else argv)
    as_json = "--json" in argv
    check = "--check" in argv
    if "--root" in argv:
        idx = argv.index("--root")
        org = os.path.abspath(argv[idx + 1])
    else:
        org = os.path.dirname(find_repo_root(HERE))
    matrix = build_matrix(org)
    if as_json:
        sys.stdout.write(json.dumps(matrix, ensure_ascii=False, indent=2) + "\n")
    else:
        sys.stdout.write(render_markdown(matrix))
    if check and has_drift(matrix):
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
