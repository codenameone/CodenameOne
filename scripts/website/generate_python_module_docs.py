#!/usr/bin/env python3
# Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
# DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
# This code is free software; you can redistribute it and/or modify it
# under the terms of the GNU General Public License version 2 only, as
# published by the Free Software Foundation.  Codename One designates this
# particular file as subject to the "Classpath" exception as provided
# by Oracle in the LICENSE file that accompanied this code.
"""Reference pages for the Python packages Codename One bundles.

The Python API reference has two halves. The doclet renders the Codename One
classes as Python calls them; this script renders the Python modules the
translator ships (``maven/python-transpiler/.../python/{site,stdlib}``): the
third-party packages it provides (requests, numpy, PIL...) and the standard
library modules written in Python.

Sources are read with ``ast`` and never imported, so nothing here runs the
bundled code. Every public module, class, function and method gets its
signature and the first paragraph of its docstring. Pages go to
``content/python/api/modules/``, and each module and class is appended to the
Python search index the doclet wrote, so one search covers both halves.

Usage: generate_python_module_docs.py <python-root> <content-dir> <search-index>
"""
import ast
import json
import sys
from pathlib import Path

URL_ROOT = "/python/api/modules/"


def first_paragraph(doc):
    if not doc:
        return ""
    return doc.strip().split("\n\n", 1)[0].replace("\n", " ").strip()


def signature(node, drop_self):
    args = node.args
    text = ast.unparse(args)
    if drop_self:
        parts = [a.strip() for a in text.split(",")] if text else []
        if parts and parts[0] in ("self", "cls"):
            text = ", ".join(parts[1:])
    returns = " -> " + ast.unparse(node.returns) if node.returns is not None else ""
    return "(" + text + ")" + returns


def public(name):
    return not name.startswith("_")


def module_name(root, path):
    rel = path.relative_to(root).with_suffix("")
    parts = list(rel.parts[1:])  # drop "site" / "stdlib"
    if parts and parts[-1] == "__init__":
        parts = parts[:-1]
    return ".".join(parts)


def describe(path):
    try:
        tree = ast.parse(path.read_text(encoding="utf-8"))
    except (SyntaxError, UnicodeDecodeError):
        return None
    functions, classes = [], []
    for node in tree.body:
        if isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef)) and public(node.name):
            functions.append((node.name, signature(node, False), first_paragraph(ast.get_docstring(node))))
        elif isinstance(node, ast.ClassDef) and public(node.name):
            bases = ", ".join(ast.unparse(b) for b in node.bases)
            methods = []
            for item in node.body:
                if isinstance(item, (ast.FunctionDef, ast.AsyncFunctionDef)) and (
                        public(item.name) or item.name == "__init__"):
                    methods.append((item.name, signature(item, True),
                                    first_paragraph(ast.get_docstring(item))))
            classes.append((node.name, bases, first_paragraph(ast.get_docstring(node)), methods))
    return first_paragraph(ast.get_docstring(tree)), functions, classes


def anchor(name):
    return name.lower().replace(".", "-")


def render(name, kind, summary, functions, classes):
    front = {
        "title": name,
        "seoTitle": name + " (Python module, Codename One)",
        "description": summary or ("The " + name + " module as Codename One provides it."),
        "url": URL_ROOT + name + "/",
        "track": "python",
    }
    lines = ["---", json.dumps(front, indent=2), "---", ""]
    lines.append("Bundled " + ("third-party package" if kind == "site" else "standard library module")
                 + ". Import it as you would anywhere else:")
    lines += ["", "```python", "import " + name, "```", ""]
    if summary:
        lines += [summary, ""]
    if functions:
        lines += ["## Functions", ""]
        for fn, sig, doc in functions:
            lines += ["### " + fn + " {#" + anchor(fn) + "}", "", "```python", "def " + fn + sig, "```", ""]
            if doc:
                lines += [doc, ""]
    for cls, bases, doc, methods in classes:
        lines += ["## class " + cls + " {#" + anchor(cls) + "}", "", "```python",
                  "class " + cls + ("(" + bases + ")" if bases else ""), "```", ""]
        if doc:
            lines += [doc, ""]
        for meth, sig, mdoc in methods:
            label = cls if meth == "__init__" else meth
            lines += ["- `" + label + sig + "`" + (": " + mdoc if mdoc else "")]
        if methods:
            lines.append("")
    return "\n".join(lines)


def main(argv):
    if len(argv) != 4:
        print(__doc__, file=sys.stderr)
        return 2
    root, content, index_path = Path(argv[1]), Path(argv[2]), Path(argv[3])
    out_dir = content / "modules"
    out_dir.mkdir(parents=True, exist_ok=True)
    rows, listing = [], {"site": [], "stdlib": []}
    for kind in ("site", "stdlib"):
        for path in sorted((root / kind).rglob("*.py")):
            name = module_name(root, path)
            if not name or any(not public(part) for part in name.split(".")):
                continue
            described = describe(path)
            if described is None:
                continue
            summary, functions, classes = described
            if not functions and not classes:
                continue
            (out_dir / (name + ".md")).write_text(render(name, kind, summary, functions, classes), encoding="utf-8")
            listing[kind].append((name, summary))
            url = URL_ROOT + name + "/"
            rows.append({"n": name, "p": "python module", "u": url, "k": "module", "s": summary, "a": "python",
                         "m": [[f[0] + f[1], anchor(f[0])] for f in functions]})
            for cls, _, doc, methods in classes:
                rows.append({"n": cls, "p": name, "u": url + "#" + anchor(cls), "k": "class", "s": doc,
                             "a": "python", "m": []})
    index_lines = ["---", json.dumps({
        "title": "Bundled Python packages",
        "description": "The third-party packages and standard library modules Codename One compiles with your Python code.",
        "url": URL_ROOT, "track": "python"}, indent=2), "---", "",
        "These modules ship with Codename One and are compiled with your code; "
        "add the package to `dependencies` in `pyproject.toml` as usual. "
        "Standard library modules not listed here are provided by the runtime "
        "itself and follow CPython's documentation.", ""]
    for kind, title in (("site", "Third-party packages"), ("stdlib", "Standard library")):
        index_lines += ["## " + title, ""]
        for name, summary in listing[kind]:
            index_lines.append("- [`" + name + "`](" + URL_ROOT + name + "/)" + (": " + summary if summary else ""))
        index_lines.append("")
    (out_dir / "_index.md").write_text("\n".join(index_lines), encoding="utf-8")
    index = json.loads(index_path.read_text(encoding="utf-8")) if index_path.exists() else {"audience": "python", "types": []}
    index.setdefault("types", []).extend(rows)
    index_path.write_text(json.dumps(index, separators=(",", ":")), encoding="utf-8")
    print("python module docs: %d modules, %d search rows" % (len(listing["site"]) + len(listing["stdlib"]), len(rows)),
          file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
