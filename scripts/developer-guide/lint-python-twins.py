#!/usr/bin/env python3
"""Static check of the developer guide's Python twins against the real API.

A Java member a Python twin names but the class lacks still transpiles and
compiles: the call is resolved at run time and raises AttributeError there.
So the twins are also checked here, against the jars they run with:

* every ``from java.<pkg> import <Name>`` names a public class that exists;
* every ``<Name>.<member>`` on such an imported class names a public or protected member of
  it or of a supertype;
* every camelCase method call ``x.someName(...)`` names a member some API
  class has (an instance's type is unknown, so this catches invented names,
  not a real name used on the wrong type), unless the twin defines it.

Usage: lint-python-twins.py <jar>[:<jar>...] <twin.py>...
"""
import ast
import re
import subprocess
import sys
import zipfile
from pathlib import Path

CAMEL = re.compile(r"^[a-z]+[A-Z0-9]\w*$")
MEMBER = re.compile(r"^\s+(?:public|protected)\s[^(=;]*?(\w+)\s*(?:\(|;|=)")
HEADER = re.compile(r"^(?:public\s+)?(?:abstract\s+|final\s+|static\s+|sealed\s+)*"
                    r"(?:class|interface|enum|@interface)\s+([\w.$]+)(?:<.*?>)?"
                    r"(?:\s+extends\s+([\w.$<>, ?]+?))?(?:\s+implements\s+([\w.$<>, ?]+?))?\s*\{")


BINARY = {}


def classes_in(jars):
    names = set()
    for jar in jars:
        with zipfile.ZipFile(jar) as z:
            for n in z.namelist():
                if n.endswith(".class"):
                    # Nested classes are named the way Python imports them: Outer.Inner.
                    dotted = n[:-6].replace("/", ".").replace("$", ".")
                    names.add(dotted)
                    BINARY[dotted] = n[:-6].replace("/", ".")
    return names


def javap(classpath, classes):
    out = subprocess.run(["javap", "-protected", "-cp", classpath] + sorted(BINARY.get(c, c) for c in classes),
                         capture_output=True, text=True).stdout
    members, supers, current = {}, {}, None
    for line in out.splitlines():
        m = HEADER.match(line.strip())
        if m:
            current = m.group(1).replace("$", ".")
            members.setdefault(current, set())
            parents = []
            for group in (m.group(2), m.group(3)):
                if group:
                    parents += [re.sub(r"<.*", "", p).strip().replace("$", ".") for p in re.split(r",(?![^<]*>)", group)]
            supers[current] = parents
            continue
        mm = MEMBER.match(line)
        if mm and current:
            members[current].add(mm.group(1))
    return members, supers


def main(argv):
    if len(argv) < 3:
        print(__doc__, file=sys.stderr)
        return 2
    classpath = argv[1]
    jars = [j for j in classpath.split(":") if j]
    available = classes_in(jars)
    twins = [Path(p) for p in argv[2:]]
    parsed, wanted = {}, set()
    for twin in twins:
        tree = ast.parse(twin.read_text(encoding="utf-8"), str(twin))
        parsed[twin] = tree
        for node in ast.walk(tree):
            if isinstance(node, ast.ImportFrom) and node.module and node.module.startswith("java."):
                for alias in node.names:
                    wanted.add(node.module[5:] + "." + alias.name)
    members, supers = javap(classpath, {c for c in wanted if c in available})
    # Every public member name of every API class: a second javap over the core
    # packages the twins use is enough to know a camelCase name is real.
    packages = {c.rsplit(".", 1)[0] for c in wanted}
    known_all = set()
    # Every API class, not just the imported packages': an instance's type is
    # unknown, and a twin must not import a class only to satisfy this check.
    extra = {c for c in available if c.startswith(("com.codename1.", "java."))
             and ".impl." not in c}
    # Nested classes too: GroupLayout.SequentialGroup's members are reached
    # through instances the twin never imports.
    all_members, all_supers = javap(classpath, {c for c in extra if not re.search(r"\.\d", c)})
    members.update({k: v for k, v in all_members.items() if k not in members})
    supers.update({k: v for k, v in all_supers.items() if k not in supers})
    for names in members.values():
        known_all |= names

    def resolve(cls, seen=None):
        seen = seen or set()
        if cls in seen:
            return set()
        seen.add(cls)
        found = set(members.get(cls, ()))
        for parent in supers.get(cls, ()):
            if parent not in members and parent in available:
                m2, s2 = javap(classpath, {parent})
                members.update(m2)
                supers.update(s2)
            found |= resolve(parent, seen)
        return found

    problems = []
    for twin, tree in parsed.items():
        imported, defined = {}, set()
        for node in ast.walk(tree):
            if isinstance(node, ast.ImportFrom) and node.module and node.module.startswith("java."):
                for alias in node.names:
                    full = node.module[5:] + "." + alias.name
                    if full not in available:
                        problems.append("%s:%d: no class %s" % (twin, node.lineno, full))
                    imported[alias.asname or alias.name] = full
            elif isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef, ast.ClassDef)):
                defined.add(node.name)
            elif isinstance(node, ast.Attribute) and isinstance(node.ctx, ast.Store):
                defined.add(node.attr)
        for node in ast.walk(tree):
            if not isinstance(node, ast.Attribute):
                continue
            base = node.value
            if isinstance(base, ast.Name) and base.id in imported:
                full = imported[base.id]
                inner = full + "." + node.attr
                if node.attr not in resolve(full) and inner not in available and node.attr != "class":
                    problems.append("%s:%d: %s has no public member %s" % (twin, node.lineno, full, node.attr))
            elif CAMEL.match(node.attr) and node.attr not in defined and node.attr not in known_all:
                problems.append("%s:%d: no API class has a member named %s" % (twin, node.lineno, node.attr))
    for p in problems:
        print(p, file=sys.stderr)
    print("Python twin lint: %d twins, %d problems" % (len(parsed), len(problems)))
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
