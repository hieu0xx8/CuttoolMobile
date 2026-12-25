#!/usr/bin/env python3
"""Resolve Maven transitive deps (compile+runtime) by fetching POMs with curl.
No Gradle, no sockets from this process: curl handles the egress proxy."""
import os, subprocess, sys, xml.etree.ElementTree as ET
from collections import deque

REPOS = ["https://dl.google.com/dl/android/maven2",
         "https://repo.maven.apache.org/maven2"]
CACHE = os.path.join(os.path.dirname(os.path.abspath(__file__)), "cache")
NS = {"m": "http://maven.apache.org/POM/4.0.0"}

def fetch(url, dest):
    if os.path.exists(dest) and os.path.getsize(dest) > 0:
        return True
    os.makedirs(os.path.dirname(dest), exist_ok=True)
    r = subprocess.run(["curl", "-fsSL", "--retry", "3", "-o", dest + ".tmp", url],
                       capture_output=True, text=True)
    if r.returncode != 0:
        if os.path.exists(dest + ".tmp"):
            os.remove(dest + ".tmp")
        return False
    os.rename(dest + ".tmp", dest)
    return True

def artifact_path(g, a, v, ext):
    return f"{g.replace('.', '/')}/{a}/{v}/{a}-{v}.{ext}"

def fetch_artifact(g, a, v, ext):
    rel = artifact_path(g, a, v, ext)
    dest = os.path.join(CACHE, rel)
    for repo in REPOS:
        if fetch(f"{repo}/{rel}", dest):
            return dest
    return None

def text(el, tag):
    c = el.find(f"m:{tag}", NS)
    return c.text.strip() if c is not None and c.text else None

def parse_pom(g, a, v, seen_parents=None):
    """Return (properties, dependencyManagement, dependencies, packaging)."""
    path = fetch_artifact(g, a, v, "pom")
    if not path:
        raise SystemExit(f"POM not found: {g}:{a}:{v}")
    root = ET.parse(path).getroot()
    props, dep_mgmt, deps = {}, {}, []
    parent = root.find("m:parent", NS)
    if parent is not None:
        pg, pa, pv = text(parent, "groupId"), text(parent, "artifactId"), text(parent, "version")
        key = (pg, pa, pv)
        if seen_parents is None:
            seen_parents = set()
        if key not in seen_parents:
            seen_parents.add(key)
            props, dep_mgmt, _, _ = parse_pom(pg, pa, pv, seen_parents)
    props.update({"project.groupId": g, "project.artifactId": a, "project.version": v,
                  "pom.groupId": g, "pom.artifactId": a, "pom.version": v})
    pel = root.find("m:properties", NS)
    if pel is not None:
        for c in pel:
            tag = c.tag.split("}")[-1]
            if c.text:
                props[tag] = c.text.strip()
    def subst(s):
        if s is None:
            return None
        for _ in range(10):
            if "${" not in s:
                break
            start = s.index("${"); end = s.index("}", start)
            name = s[start + 2:end]
            s = s[:start] + props.get(name, "") + s[end + 1:]
        return s
    dm = root.find("m:dependencyManagement/m:dependencies", NS)
    if dm is not None:
        for d in dm.findall("m:dependency", NS):
            dg, da = subst(text(d, "groupId")), subst(text(d, "artifactId"))
            dv, dtype = subst(text(d, "version")), subst(text(d, "type")) or "jar"
            scope = text(d, "scope")
            if scope == "import" and dtype == "pom":
                # BOM import: merge its dependencyManagement
                _, bom_mgmt, _, _ = parse_pom(dg, da, dv, set())
                for k, val in bom_mgmt.items():
                    dep_mgmt.setdefault(k, val)
            elif dv:
                dep_mgmt[(dg, da)] = (dv, dtype)
    deps_el = root.find("m:dependencies", NS)
    if deps_el is not None:
        for d in deps_el.findall("m:dependency", NS):
            dg, da = subst(text(d, "groupId")), subst(text(d, "artifactId"))
            dv = subst(text(d, "version"))
            dtype = subst(text(d, "type")) or "jar"
            scope = text(d, "scope") or "compile"
            optional = text(d, "optional") == "true"
            if (dg, da) in dep_mgmt:
                mv, mtype = dep_mgmt[(dg, da)]
                dv = dv or mv
                if dtype == "jar" and mtype != "jar":
                    dtype = mtype
            deps.append((dg, da, dv, dtype, scope, optional))
    packaging = text(root, "packaging") or "jar"
    return props, dep_mgmt, deps, packaging

def ver_key(v):
    parts = []
    for p in v.replace("-", ".").split("."):
        parts.append((0, int(p)) if p.isdigit() else (1, p))
    return parts

def resolve(roots):
    chosen = {}   # (g,a) -> (version, type)
    queue = deque()
    for g, a, v in roots:
        queue.append((g, a, v, None))
    visited = set()
    while queue:
        g, a, v, dtype = queue.popleft()
        if v is None:
            print(f"WARN no version for {g}:{a}, skipping", file=sys.stderr)
            continue
        if v.startswith("[") or v.startswith("("):
            v = v.strip("[]()").split(",")[0].strip()
        cur = chosen.get((g, a))
        if cur and ver_key(cur[0]) >= ver_key(v):
            if (g, a, cur[0]) in visited:
                continue
            v = cur[0]
        else:
            chosen[(g, a)] = (v, dtype)
        if (g, a, v) in visited:
            continue
        visited.add((g, a, v))
        _, _, deps, packaging = parse_pom(g, a, v)
        if chosen[(g, a)][1] is None:
            chosen[(g, a)] = (v, packaging)
        for dg, da, dv, dtype2, scope, optional in deps:
            if scope in ("test", "provided", "system") or optional:
                continue
            if dg in ("org.jetbrains",) and da == "annotations":
                pass  # keep, harmless
            queue.append((dg, da, dv, dtype2 if dtype2 != "jar" else None))
    return chosen

if __name__ == "__main__":
    roots = [tuple(s.split(":")) for s in sys.argv[1:]]
    chosen = resolve(roots)
    out = []
    for (g, a), (v, t) in sorted(chosen.items()):
        ext = "aar" if t == "aar" else "jar"
        path = fetch_artifact(g, a, v, ext)
        if not path:
            # try the other extension
            ext2 = "jar" if ext == "aar" else "aar"
            path = fetch_artifact(g, a, v, ext2)
            ext = ext2
        if not path:
            raise SystemExit(f"artifact not found: {g}:{a}:{v}")
        out.append(f"{g}:{a}:{v}:{ext}\t{path}")
    print("\n".join(out))
