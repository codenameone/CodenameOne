#!/usr/bin/env python3
#
# Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
# DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
# This code is free software; you can redistribute it and/or modify it
# under the terms of the GNU General Public License version 2 only, as
# published by the Free Software Foundation.  Codename One designates this
# particular file as subject to the "Classpath" exception as provided
# in the LICENSE file that accompanied this code.
#
# This code is distributed in the hope that it will be useful, but WITHOUT
# ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
# FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
# version 2 for more details (a copy is included in the LICENSE file that
# accompanied this code).
#
# You should have received a copy of the GNU General Public License version
# 2 along with this work; if not, write to the Free Software Foundation,
# Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
#
# Please contact Codename One through http://www.codenameone.com/ if you
# need additional information or have any questions.
"""Fail when a change brings in a dependency version that is vulnerable, old or does not exist.

Dependabot reports a vulnerable version only after the pull request that added it was
merged. This asks the same question of the change itself: every (package, version) a
manifest names now and did not name at the merge base is looked up at https://osv.dev,
which carries the GitHub advisories Dependabot uses. An advisory published tomorrow against
a version that has been here for a year must not fail an unrelated pull request; --all
reports those.

What this recognizes in a change is JUDGED, or is named NOT CHECKED, and both can fail the run.

Judged is only what is written in the one plain form of its kind:
    pom.xml                      coordinates with one version, through the properties, parents and profiles in this tree
    maven/gradle-wrapper         the addresses the wrappers write themselves
    Gradle scripts               "group:artifact:version" in one string; id "plugin" version "1.0" of a plugin whose jar is known
    package.json                 "name": "1.2.3", or any range for which the package-lock.json over it was made
    package-lock.json            the entries from the npm registry
    workflows, actions           uses: owner/repo@v1, or @<commit> # v1.2.3 when GitHub has that tag at that commit
    Java, Kotlin, shell, Python  group:artifact:1.2.3 anywhere outside the tests: the builders write these into applications
    requirements, constraints    name==1.2.3, while no such file names another index
Everything else is only NAMED. That goes for another way to write one of these and for every
other kind in KINDS: Cargo, pub, Go, composer, NuGet, pyproject, container files, version
catalogs, properties, the commands of workflows, Ant and Ivy files, submodules, libraries stored as a file or in a zip, what the build hosts install, and the
lines of pages and JavaScript that load a library from one of the addresses in CDN. There is no reader for them, and none should
be added: one net names each added line that holds something like a version, or that names a
dependency without one. A lock file of those kinds gets one line, with the digest of the file.
QUIET lists what looks like a version and is none; it is short, and a false alarm costs one
line in the accepted file. The net is patterns, for the ways in which such files are written here and usually: it can be got around by
writing a thing in an unusual one, and it is no proof that a change adds nothing. Not seen, as far as is known: a whole number without quotes in a Gradle
script under a name that says nothing about a version (`okhttp = 5`), the version of a language that a
build runs on (`node-version: 22.1.0`, see LEVEL), what a command or a matrix of images adds without any
version (`pip install x`), a kind of file that is not in KINDS, a JavaScript library stored in the tree under a name without .min, a manifest in a zip, transitive dependencies outside a package-lock.json, and in the
pages and JavaScript everything else, in PowerShell anything, and in the
sources and other scripts everything but <version> elements and Maven coordinates, with one of the packagings in PACKAGING or without, and of those whose
version is not plain the ones with a group that has a dot or that the artifact is named after, unless it is a word (`:master`) and neither latest, a snapshot nor a commit: the version of a
tool that a script downloads, an npm or container name in a string, what a test uses, and what is wrong with a version of our own artifacts (OURS): it is released together with this tree.

A dependency of a pom with no version is named unless a pom of this tree gives it one, or
imports a BOM of its group, or of the group its group is in, and that BOM is judged.

A version that is added also has to exist and to be the current one, asked at
https://deps.dev: jsoup of 2023, org.json of 2022 and Electron 33 were added in late 2026,
typed from memory. A newer release counts once it is GRACE days old, and never when its
publisher has deprecated it. What nobody can order, or date, is named NOT CHECKED, and so is
a deprecated version that is added. What only a package-lock.json names, for the sake of
another package, is asked for advisories alone: nobody here chose its version. Actions are asked for advisories only: nothing here
knows the dates of their releases.

An exception goes into the accepted file with its reason, one per line. The output has
the first two ready to copy, after "accept"; any name of an advisory will do:
    GHSA-xxxx-xxxx-xxxx package reason            the advisory does not apply
    OLD package@version reason                    why not the current version
    UNREAD path: what was not checked | reason    how it was checked instead
The last is the text of the NOT CHECKED line, copied whole: it is for that one thing in
that file, so the next version written there is named again. A line about nothing in the
tree fails too: it is spelled wrong, or what it was for is gone.

    scripts/check-dependency-advisories.py --base origin/master
    scripts/check-dependency-advisories.py --all
    scripts/check-dependency-advisories.py --self-test

With --all the first 40 of the NOT CHECKED lines are printed, and those do not fail it.

Exit status: 0 clean, 1 something above applies, 2 the check could not be made. A
failed lookup is never reported as clean.

The repositories of the build service and of the build hosts have copies of this file: change all three.
"""
import argparse
import collections
import contextlib
import datetime
import functools
import hashlib
import http.client
import io
import itertools
import json
import os
import posixpath
import re
import shutil
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
import zipfile

OSV = "https://api.osv.dev/v1/querybatch"
# Every advisory for actions. Asked by name, osv.dev tells upper case from lower, and GitHub runs the action either way.
ACTION_ADVISORIES = "https://osv-vulnerabilities.storage.googleapis.com/GitHub%20Actions/all.zip"
VULN = "https://api.osv.dev/v1/vulns/"
DEPS = "https://api.deps.dev/v3/systems/%s/packages/%s"
GRADLE_RELEASES = "https://services.gradle.org/versions/all"
ACTIONS = "GitHub Actions"
# What a wrapper downloads has its advisories under the library inside it.
ADVISED_AS = {("Gradle", "gradle"): ("Maven", "org.gradle:gradle-core"),
              ("Maven", "org.apache.maven:apache-maven"): ("Maven", "org.apache.maven:maven-core")}
OURS = ("com.codenameone:", "com.codenameone.")  # released together with this tree, from our own repository
GRACE = 14
ACCEPTED = "scripts/dependency-advisories-accepted.txt"
# What can stand between the artifact and the version in Maven's own order: a packaging, and after it a classifier.
PACKAGING = r"(?:(?:jar|aar|pom|war|ear|rar|zip|tar|tar\.gz|tar\.bz2|tar\.xz|tgz|bundle|test-jar|maven-plugin|maven-archetype|ejb|nar|klib|apk|aab|module|json|xml|js|swc|so|dll|exe|dylib):(?:[A-Za-z][\w.-]*:)?)?"
EXACT = re.compile(r"^[0-9][0-9A-Za-z.+_-]*$")
# Where the libraries are that the registries asked here know. Another place can have another library under the same name.
MAVEN = (r"https://(?:repo\.maven\.apache\.org/maven2|repo1?\.maven\.org/maven2|maven-central(?:-eu|-asia)?\.storage(?:-download)?\.googleapis\.com/maven2|"
         r"maven\.google\.com|dl\.google\.com/(?:dl/)?android/maven2|plugins\.gradle\.org/m2|repo\.codenameone\.com/maven2)(?![\w.@:-])")
NPM = r"https://registry\.(?:npmjs\.org|yarnpkg\.com)/"
PYPI = r"https://(?:pypi\.org|files\.pythonhosted\.org)/"

Dep = collections.namedtuple("Dep", "ecosystem name version")


class CheckFailed(Exception):
    """The question could not be answered; never the same as a clean answer."""


def git(*args, **options):
    done = subprocess.run(("git",) + args, capture_output=True, **options)
    if done.returncode:
        raise CheckFailed("git %s: %s" % (" ".join(args), done.stderr.decode("utf-8", "replace").strip()))
    return done.stdout


class Tree:
    """The manifests of one revision, or the tracked ones of the working tree when rev is None.

    In a lenient tree a manifest that cannot be read names nothing. That is right for
    the base only: everything the change has in that file then counts as new, and a
    change that repairs a broken manifest is not failed for the one it repairs."""

    def __init__(self, rev, lenient=False):
        self.lenient, self.cache, self.roots, self.parsed, self.projects = lenient, {}, {}, {}, None
        # Of the sources and pages only those with something for from_source or the net: there are thousands without.
        found = subprocess.run(["git", "grep", "-l", "-z", "-a", "--no-color", "-E", "-e",
                                "://.*[A-Za-z0-9_-]@[~^v]?[0-9]|jsdelivr|unpkg|cdnjs|esm\\.|skypack|jspm|bootstrapcdn|code\\.jquery|ajax\\.|cdn\\.tailwindcss|polyfill", "-e",
                                "[A-Za-z0-9_-]:[A-Za-z0-9_][A-Za-z0-9_.-]*:([a-z][a-z0-9.-]*:([A-Za-z][A-Za-z0-9_.-]*:)?)?([^A-Za-z:]|[A-Za-z0-9_.-]*SNAPSHOT|[0-9a-f]{7}|[Ll][Aa][Tt][Ee][Ss][Tt]|[Rr][Ee][Ll][Ee][Aa][Ss][Ee]|[rv][0-9])|<version>"] + ([rev] if rev else []) + ["--"] + ["*." + e for e in ENDINGS], capture_output=True)
        if found.returncode not in (0, 1):  # 1: in no file
            raise CheckFailed("git grep: %s" % found.stderr.decode("utf-8", "replace").strip())
        sources = {p[len(rev) + 1 if rev else 0:] for p in found.stdout.decode("utf-8", "surrogateescape").split("\0")}
        sources = {p for p in sources if SOURCE.search(p) or WEB.search(p)}
        # A symbolic link with the name of a manifest is only named: what it leads to can have a name that is not read.
        if rev:
            entries = [e.partition("\t") for e in git("ls-tree", "-r", "-z", rev).decode("utf-8", "surrogateescape").split("\0")]
            blobs = {path: about.split()[2] for about, _, path in entries if about.startswith("100") and (MANIFEST.search(path) or path in sources)}
            self.paths = set(blobs)
            self.links = {path: about.split()[2] for about, _, path in entries if about.startswith("120000") and MANIFEST.search(path)}
            self.modules = {path: about.split()[2] for about, _, path in entries if about.startswith("160000")}
            out, at = git("cat-file", "--batch", input="".join(b + "\n" for b in blobs.values()).encode()), 0
            for path in blobs:  # one process for all: "<id> blob <size>", the content, an empty line
                end = out.index(b"\n", at)
                size = int(out[at:end].split()[2])
                self.cache[path] = out[end + 1:end + 1 + size]
                at = end + 2 + size
        else:
            entries = [e.partition("\t") for e in git("ls-files", "-s", "-z").decode("utf-8", "surrogateescape").split("\0")]
            names = [path for _, _, path in entries]
            self.links = {}
            for path in names:  # as they are on the disk, staged or not; the id is the one git gives a link
                if MANIFEST.search(path) and os.path.islink(path):
                    to = os.fsencode(os.readlink(path))
                    self.links[path] = hashlib.sha1(b"blob %d\0" % len(to) + to, usedforsecurity=False).hexdigest()
            self.modules = {path: git("-C", path, "rev-parse", "HEAD").decode().strip() if os.path.exists(os.path.join(path, ".git")) else about.split()[1]
                            for about, _, path in entries if about.startswith("160000")}
            self.paths = {p for p in names if (MANIFEST.search(p) or p in sources) and os.path.isfile(p) and not os.path.islink(p)}

    def read(self, path):
        if path not in self.cache:
            with open(path, "rb") as handle:
                self.cache[path] = handle.read()
        return self.cache[path]

    def text(self, path):
        body = self.read(path).decode("utf-8-sig", "replace").replace("\r\n", "\n").replace("\r", "\n")
        # pip ends a line where Python's splitlines does
        return re.sub("[\v\f\x1c-\x1e\x85\u2028\u2029]", "\n", body) if re.search(r"(^|/)(?:%s)$" % REQUIREMENTS, path) else body

    def xml(self, path):
        if path not in self.roots:
            try:
                self.roots[path] = ET.fromstring(self.read(path))
            except (ET.ParseError, LookupError, ValueError) as error:  # the second and third: an encoding nobody knows
                raise CheckFailed("%s is not well-formed XML: %s" % (path, error))
        return self.roots[path]

    def json(self, path):
        if path not in self.parsed:
            try:
                self.parsed[path] = json.loads(self.read(path).decode("utf-8-sig"))
            except ValueError as error:
                raise CheckFailed("%s is not valid JSON: %s" % (path, error))
            if not isinstance(self.parsed[path], dict):
                raise CheckFailed("%s is not a JSON object" % path)
        return self.parsed[path]

    def snapshot(self, group, artifact, version, own):
        """Is it a snapshot of ours, of a project in this tree or of the group own? Nobody else's is known to a registry."""
        if self.projects is None:
            self.projects = set()
            for path in self.paths:
                if path.endswith("pom.xml"):
                    with contextlib.suppress(CheckFailed):  # a pom that cannot be read is reported where it is read
                        root = self.xml(path)
                        self.projects.add((text(root, "groupId") or text(child(root, "parent"), "groupId"), text(root, "artifactId")))
        return version.endswith("-SNAPSHOT") and ((group + ":").startswith(OURS) or (group, artifact) in self.projects or group == own)

    def above(self, path, name):
        """The files of this name in the folder of path and in those around it, the nearest first."""
        folder = posixpath.dirname(path)
        while True:
            if posixpath.join(folder, name) in self.paths:
                yield posixpath.join(folder, name)
            if not folder:
                return
            folder = posixpath.dirname(folder)


class Reading:
    """What the strict readers found: deps {(Dep, path)}, and notes, "path: text", on what they saw and cannot judge.

    pins has the (action, version, commit, path) of each action named by its commit: the version is only what the
    comment beside it says.

    The net must not name the same text again: marks has the (name, value) pairs that were
    read of a pom or a package.json, left the text of any other file without what was taken."""

    def __init__(self):
        self.deps, self.notes, self.pins, self.marks, self.left = set(), [], set(), collections.defaultdict(set), {}

    def add(self, path, ecosystem, name, version):
        self.deps.add((Dep(ecosystem, name, version), path))

    def note(self, path, what):
        self.notes.append("%s: %s" % (path, what))


def local(tag):
    return str(tag).rsplit("}", 1)[-1]


def under(node, *names):
    """The elements inside the one these names lead to."""
    for name in names:
        node = next((item for item in node if local(item.tag) == name), None) if node is not None else None
    return [item for item in (node if node is not None else ()) if isinstance(item.tag, str)]


def child(node, name):
    return next((item for item in node if local(item.tag) == name), None)


def text(node, name):
    found = child(node, name) if node is not None else None
    return (found.text or "").strip() if found is not None else ""


def is_parent(pom, parent):
    """Is this the pom that a <parent> names? It has the group and the version of its own parent if it names none."""
    def same(name):
        has, wanted = text(pom, name) or text(child(pom, "parent"), name), text(parent, name)
        return has == wanted or name != "artifactId" and (not has or not wanted or "${" in has + wanted)
    return all(same(name) for name in ("artifactId", "groupId", "version"))


def pom_chain(tree, path):
    """[(path, root)] of a pom and its parents inside this tree, the outermost first."""
    chain = []
    while path in tree.paths and path not in [p for p, _ in chain]:
        root = tree.xml(path)
        if local(root.tag) != "project":
            break
        chain.append((path, root))
        parent = child(root, "parent")
        if parent is None:
            break
        relative = child(parent, "relativePath")
        where = "../pom.xml" if relative is None else (relative.text or "").strip()
        if not where:
            break
        up = posixpath.normpath(posixpath.join(posixpath.dirname(path), where))
        up = up if up.endswith(".xml") else posixpath.join(up, "pom.xml")
        # Maven takes the file only if it is the parent named; otherwise it asks a repository.
        if up in tree.paths and not is_parent(tree.xml(up), parent):
            break
        path = up
    return chain[::-1]


def pom_properties(chain):
    """The sets of properties a pom can be built with: without a profile, then with each and with several.

    Maven lays a profile over the pom it stands in, before a child inherits from that, so what the child says itself wins."""
    sets = [{}]
    for _, root in chain:
        props, profiles = {}, []
        parent = child(root, "parent")
        if parent is not None:
            props["project.parent.version"] = props["parent.version"] = text(parent, "version")
            props["project.parent.groupId"] = text(parent, "groupId")
        for name in ("version", "groupId"):
            props["project." + name] = props["pom." + name] = props[name] = text(root, name) or text(parent, name)
        props["project.artifactId"] = text(root, "artifactId")
        for index, scope in enumerate([root] + under(root, "profiles")):
            own = {local(item.tag): (item.text or "").strip() for item in under(scope, "properties")}
            if index == 0:
                props.update(own)
            elif own:
                profiles.append(own)
        sets = [dict(one, **props) for one in sets]
        # Two profiles can each give a part of one version. Beyond six profiles: every one, every two, and all of them.
        some = [c for n in range(1, len(profiles) + 1) if n <= 2 or n == len(profiles) or len(profiles) <= 6 for c in itertools.combinations(profiles, n)]
        sets += [dict(sets[0], **{k: v for own in c for k, v in own.items()}) for c in some]
    return sets


def resolve(value, props, used=None):
    """The text with its properties filled in; used gets (name, value) of each."""
    def known(m):
        name = m.group(1).strip()
        if used is not None and name in props:
            used.add((name, props[name]))
        return props.get(name, m.group(0))

    for _ in range(8):
        after = re.sub(r"\$\{([^}]+)\}", known, value)
        if after == value:
            break
        if len(after) > 1000000:  # ${a}${a} in the property a
            raise CheckFailed("the property in %s names itself" % value[:60])
        value = after
    return value


def group_of(node):
    return text(node, "groupId") or ("org.apache.maven.plugins" if local(node.tag) == "plugin" else "")


def versionless(chain, props):
    """"group:artifact" of what the last pom of the chain names with no version, where no pom of the chain manages it either.

    What a profile manages counts in that profile only."""
    def key(node):
        # <path> is what annotationProcessorPaths holds: a dependency, whose version the managed ones may give
        kind = "dependency" if local(node.tag) == "path" else local(node.tag)
        more = (text(node, "type") or "jar", text(node, "classifier")) if kind == "dependency" else ()
        return (kind, resolve("%s:%s" % (group_of(node), text(node, "artifactId")), props)) + more

    def managed(scope):
        """What this has a version for, and ("BOM", "group.") of each judged BOM it imports."""
        for names in (("dependencyManagement", "dependencies"), ("build", "pluginManagement", "plugins"), ("build", "plugins")):
            for node in under(scope, *names):
                if text(node, "version"):
                    yield key(node)
                if text(node, "scope") == "import" and judged(resolve(text(node, "version"), props)):
                    yield "BOM", resolve(group_of(node), props) + "."

    always, done, root = {key for _, root in chain for key in managed(root)}, set(), chain[-1][1]
    for scope in under(root, "profiles") + [root]:
        known = always | set(managed(scope))
        boms = tuple(entry[1] for entry in known if entry[0] == "BOM")
        for node in scope.iter():
            if local(node.tag) in ("dependency", "path", "plugin", "extension") and node not in done:
                done.add(node)
                name = key(node)[1]
                if text(node, "artifactId") and not text(node, "version") and key(node) not in known \
                        and not (local(node.tag) in ("dependency", "path") and (name.split(":")[0] + ".").startswith(boms)):
                    yield name


def judged(version):
    return bool(EXACT.match(version)) and not version.endswith("-SNAPSHOT")


def strange(url):
    """Is this the address of a repository that is neither known nor a folder here?"""
    return not re.match(MAVEN, url) and not url.startswith(("file:", "${project.basedir}", "${project.baseUri}", "${project.build.", "${basedir}"))


def from_pom(tree, path, out):
    chain = pom_chain(tree, path)
    if not chain:
        return
    root, variants = chain[-1][1], pom_properties(chain)
    for name in versionless(chain, variants[0]):
        if not name.startswith(OURS):
            out.note(path, "%s, with no version here" % name)
    for scope in [root] + under(root, "profiles"):
        for node in under(scope, "repositories") + under(scope, "pluginRepositories"):
            for url in {resolve(text(node, "url"), props) for props in variants}:
                if strange(url):
                    out.note(path, "the repository %s" % (url or text(node, "id")))
    for depth, (_, pom) in enumerate(chain[:-1]):  # what a parent writes with a property this pom can give another value
        for node in [r for name in ("repository", "pluginRepository") for r in pom.iter() if local(r.tag) == name and "${" in text(r, "url")]:
            for url in {resolve(text(node, "url"), props) for props in variants} - {resolve(text(node, "url"), props) for props in pom_properties(chain[:depth + 1])}:
                if strange(url):
                    out.note(path, "the repository %s, whose address its parent writes" % url)
    out.marks[path].add(("version", text(root, "version")))
    for depth, (where, pom) in enumerate(chain):
        inherited = pom_properties(chain[:depth + 1]) if where != path else None
        for node in pom.iter():
            tag, artifact, group, version = local(node.tag), text(node, "artifactId"), "", ""
            if node is not pom and artifact:
                group, version = group_of(node), text(node, "version")
            if not group or not version:
                continue
            raw = "%s:%s:%s" % (group, artifact, version)
            out.marks[where].add(("version", version))
            if tag == "parent":
                if len(chain) == 1 and not raw.startswith(OURS):  # else it is in this tree
                    out.note(path, "what the parent %s:%s %s manages" % (group, artifact, version))
                    if judged(version):
                        out.add(path, "Maven", "%s:%s" % (group, artifact), version)
                continue
            if inherited is not None and "${" not in raw:
                continue
            used, same = set(), {resolve(raw, props) for props in inherited or ()}
            results = {resolve(raw, props, used) for props in variants}
            for one, _ in chain:  # a property may stand in any of them
                out.marks[one] |= used
            whole = {result for result in results if "${" not in result}
            for result in sorted(whole - same):
                g, a, v = (result.split(":") + ["", ""])[:3]
                if text(node, "systemPath"):
                    if not result.startswith(OURS[0] + "codenameone-"):
                        out.note(path, "%s from the file %s" % (result, text(node, "systemPath")))
                    continue
                if tree.snapshot(g, a, v, variants[0]["project.groupId"]):
                    continue
                if not judged(v):
                    if not result.startswith(OURS):
                        out.note(path, result)
                    continue
                out.add(path, "Maven", "%s:%s" % (g, a), v)
                if text(node, "scope") == "import":
                    out.note(path, "what the BOM %s manages" % result)
            if inherited is None and not raw.startswith(OURS):
                # What it is without a profile (the first variant) may be open while a profile gives it its value.
                for result in sorted(results - whole - ({resolve(raw, variants[0])} if whole else set())):
                    out.note(path, result)


LOCAL = re.compile(r"(workspace|file|link|portal):|\.{0,2}/")


def npm_lock(tree, path):
    """(the packages of the lock file that covers this package.json, the package's folder as the lock spells it)."""
    folder = posixpath.dirname(path)
    locks = [lock for name in ("npm-shrinkwrap.json", "package-lock.json") for lock in tree.above(path, name)]
    for lock in sorted(locks, key=lambda lock: -len(posixpath.dirname(lock))):
        inside, packages = folder[len(posixpath.dirname(lock)):].lstrip("/"), tree.json(lock).get("packages") or {}
        if inside in packages:  # a workspace is listed at the root
            return packages, inside
    return {}, ""


def elsewhere(tree, path):
    """Does npm ask another registry here? A lock file can leave out where a package is from, and then it is from there."""
    for rc in tree.above(path, ".npmrc"):
        for line in tree.text(rc).splitlines():
            key, _, value = (part.strip().strip("\"'") for part in line.partition("="))
            if key.endswith("registry") and key[:1] not in "#;" and not re.fullmatch(NPM, value.rstrip("/") + "/"):
                return True
    return False


def npm_entry(tree, path, name, entry, out):
    version, source = entry.get("version") or "", entry.get("resolved") or ""
    if entry.get("link") or LOCAL.match(source or version):
        return
    name = entry.get("name") or name
    # npm installs what resolved names, whatever version stands beside it.
    archive = "%s/-/%s-%s.tgz" % (name, name.split("/")[-1], version.partition("+")[0])
    if version and not source and elsewhere(tree, path):
        out.note(path, "npm %s %s from the registry .npmrc names" % (name, version))
    elif not version or source and not re.match(NPM + re.escape(archive) + "$", urllib.parse.unquote(source)):
        out.note(path, "npm %s from %s" % (name, source or "a source the lock file does not name"))
    else:
        out.add(path, "npm", name, version)


def from_package(tree, path, out):
    data, (packages, inside) = tree.json(path), npm_lock(tree, path)
    out.marks[path].add((OWN, ""))
    for block in ("dependencies", "devDependencies", "optionalDependencies", "peerDependencies"):
        for name, wanted in (data.get(block) or {}).items():
            out.marks[path].add((name, wanted))
            entry, folder = None, inside
            if ((packages.get(inside) or {}).get(block) or {}).get(name) == wanted:  # else the next install changes the lock file
                while not entry:
                    entry = packages.get(posixpath.join(folder, "node_modules", name))
                    if not folder:
                        break
                    folder = posixpath.dirname(folder)
            if entry:
                npm_entry(tree, path, name, entry, out)
            elif re.match(r"\d+\.\d+\.\d+[\w.+-]*$", wanted) and not elsewhere(tree, path):
                out.add(path, "npm", name, wanted)
            elif not LOCAL.match(wanted):
                out.note(path, "npm %s %s" % (name, wanted))
    stack = [("", data.get(block)) for block in ("overrides", "resolutions", "pnpm")]
    while stack:
        name, value = stack.pop()
        if isinstance(value, dict):
            stack += value.items()
        elif isinstance(value, str):
            out.marks[path].add((name, value))
            out.note(path, "npm %s %s, where others are overridden" % (name, value))


def from_package_lock(tree, path, out):
    data = tree.json(path)
    packages, read = data.get("packages") or {}, set()
    if not packages and data.get("dependencies"):
        out.note(path, "a lock file of version 1, whose entries are not read, sha256 %s" % hashlib.sha256(tree.read(path)).hexdigest()[:16])
        return
    for where, entry in packages.items():
        if "node_modules/" in where:  # else a package of this tree
            name = where.rsplit("node_modules/", 1)[1]
            npm_entry(tree, path, name, entry, out)
            read |= {(name, entry.get("version")), (name, "npm:%s@%s" % (entry.get("name"), entry.get("version"))), (name, entry.get("resolved"))}
    # npm 6 installs from the older section, which says the same once more, or should.
    older = list((data.get("dependencies") or {}).items())
    while older:
        name, entry = older.pop()
        older += (entry.get("dependencies") or {}).items()
        if (name, entry.get("version")) not in read and not LOCAL.match(str(entry.get("version"))):
            out.note(path, "npm %s %s, which only the older section of the lock file has" % (name, entry.get("version")))


# The readers of lines get the text without its comments, and return it without what they took.
def from_wrapper(tree, path, body, out):
    def take(ecosystem, name):
        def one(m):
            out.add(path, ecosystem, name or "%s:%s" % (m.group(1).replace("/", "."), m.group(2)), m.group(m.lastindex))
            return ""
        return one

    body = re.sub(r"(?m)^wrapperVersion=(\d[\w.-]*)$", take("Maven", "org.apache.maven.wrapper:maven-wrapper"), body)
    body = re.sub(r"(?m)^distributionUrl=https\\?://services\.gradle\.org/distributions/gradle-(\d[\w.-]*)-(?:bin|all)\.zip$", take("Gradle", "gradle"), body)
    return re.sub(r"(?m)^(?:distribution|wrapper)Url=%s/([\w./-]+?)/([\w.-]+)/(\d[\w.-]*)/\2-\3[\w.-]*$" % MAVEN, take("Maven", ""), body)


# The jar a plugin is in, or for Kotlin one of the same release. Whole names: org.jetbrains.kotlinx.kover is another project.
PLUGIN_JARS = ((r"com\.android\.(?:application|library|test|dynamic-feature|asset-pack(?:-bundle)?|fused-library|lint|kotlin\.multiplatform\.library)", "com.android.tools.build:gradle"),
               (r"org\.jetbrains\.kotlin\.(?!.*\.experimental).+", "org.jetbrains.kotlin:kotlin-gradle-plugin"),
               (r"org\.springframework\.boot(?:\.aot)?", "org.springframework.boot:spring-boot-gradle-plugin"))


# What makes another string of the one before it. A question about it does not.
CHANGED = r"\s*(?:\+|\??\.\s*(?!(?:equals\w*|\w+With|contains|matches|length|hashCode|indexOf)\b)[A-Za-z])"


def from_gradle(tree, path, body, out):
    def coordinate(m):
        if m.group(4).endswith("-SNAPSHOT"):
            return m.group(0)
        out.add(path, "Maven", "%s:%s" % m.group(2, 3), m.group(4))
        return " "

    def plugin(m):
        jar = next((jar for name, jar in PLUGIN_JARS if re.fullmatch(name, m.group(2))), None)
        if not jar:
            return m.group(0)
        out.add(path, "Maven", jar, m.group(4))
        return " "

    body = re.sub(r"([\"'])([A-Za-z][\w.-]*):([\w.-]+):(\d[\w.-]*)\1(?!%s)" % CHANGED, coordinate, body)
    return re.sub(r"\bid[ \t]*\(?[ \t]*([\"'])([\w.-]+)\1[ \t]*\)?[ \t]*version[ \t]*\(?[ \t]*([\"'])(\d[\w.-]*)\3(?!%s)" % CHANGED, plugin, body)


REQUIREMENTS = r"requirements/[^/]+\.(txt|in)|[^/]*requirements[^/]*\.(txt|in)|[^/]*constraints[^/]*\.(txt|in)"
INDEX = re.compile(r"(?m)(?:^|\s)(?:-i|-f|--index|--extra|--find|--pypi)(?![\w-]*[\s=]*%s)" % PYPI)


def from_requirements(tree, path, body, out):
    # pip asks an index that one file names for what all of them name, and which are read together nobody here knows.
    if any(re.search(r"(^|/)pip\.conf$", one) or re.search(r"(^|/)(?:%s)$" % REQUIREMENTS, one) and INDEX.search(tree.text(one)) for one in tree.paths):
        return body

    def take(m):
        out.add(path, "PyPI", re.sub(r"[-_.]+", "-", m.group(1)).lower(), m.group(2))
        return ""
    return re.sub(r"(?m)^([A-Za-z0-9][\w.-]*)==(\d[\w.!+-]*)(?=(?:[ \t]+#.*|[ \t]*)$)", take, body)


def from_actions(tree, path, body, out):
    # Five digits and more are a date or the beginning of a commit.
    def take(m):
        out.add(path, ACTIONS, m.group(1), m.group(2) or m.group(4))
        if m.group(3):
            out.pins.add((m.group(1), m.group(4), m.group(3), path))
        return ""
    body = re.sub(r"(?m)^[ \t]*(?:- +)?uses: +\./\S*(?=[ \t]*$)", "", body)
    return re.sub(r"(?m)^[ \t]*(?:- +)?uses: +([\w.-]+(?:/[\w.-]+)+)@(?:v?(\d{1,4}(?:\.\d+){0,2})(?=(?:[ \t]+#.*|[ \t]*)$)|([0-9a-f]{40}) +# *v?(\d+\.\d+\.\d+)(?![\w.-]))", take, body)


ARTIFACT = r"(?=[\d_.-]*[A-Za-z])\w[\w.-]*"  # 3d-force-graph is one, and the 30 of 12:30 is none


def from_source(tree, path, body, out):
    def take(m):
        if m.group(3).endswith("-SNAPSHOT"):
            return m.group(0)
        out.add(path, "Maven", "%s:%s" % m.group(1, 2), m.group(3).rstrip("."))
        return " "
    # The version is whole, or it isn't taken: of 1.2.3 + x a shorter 1.2 is another version.
    return re.sub(r"(?<![\w.:/${}-])([A-Za-z][\w.-]*):(" + ARTIFACT + r"):" + PACKAGING +
                  r"(\d+\.\d[\w.-]*)(?![\w.-])(?::[a-z][\w-]*(?![\w-])|@[a-z]+\b|!!)?"
                  r"(?=$|[\s)\],;<>|&}\\]|[\"'`](?!" + CHANGED + r"|[\"']?[$\w{`]))", take, body)


# A source or a script that is no test. Of these the net names only what `told` below matches: nearly every line of
# code holds something like a version.
SOURCE = re.compile(r"^(?!(?:.*/)?(?:tests?|src/(?:test(?:[A-Z]\w*)?|\w*Test\w*)|[\w-]+-tests?)/)(?!(?:.*/)?(?:test_[^/]*|check-dependency-advisories\.py)$).*\.(?:java|kt|kts|groovy|sh|py)(?:s|\.txt)?$")

# All SOURCE and WEB have, for git grep: without them it looks through every image and video too.
ENDINGS = [e + more for e in "java kt kts groovy sh py".split() for more in ("", "s", ".txt")] + "html htm css ftl jsp vue svelte".split() + [
    c + e + x for c in ("", "c", "m") for e in ("js", "ts") for x in ("", "x")]
# A page, a style sheet or JavaScript that is no test, and where one of them loads a library from.
WEB = re.compile(r"^(?!(?:.*/)?(?:tests?|[\w-]+-tests?)/).*\.(?:html?|css|ftl|jsp|vue|svelte|[cm]?[jt]sx?)$")
CDN = (r"(?:jsdelivr\.net|unpkg\.com|cdnjs\.cloudflare\.com|esm\.(?:sh|run)|skypack\.dev|jspm\.(?:io|dev)|bootstrapcdn\.com|code\.jquery\.com|"
       r"ajax\.(?:googleapis|aspnetcdn)\.com|cdn\.tailwindcss\.com|polyfill\.io)/|https?://(?:(?!https?://)[^\s\"'`])*[\w-]@[~^v]?\d")
CONFIGURATION = (r"\b(?:\w*(?:[iI]mplementation|[aA]pi|[cC]ompile|[cC]ompileOnly(?:Api)?|[rR]untime(?:Only)?|[aA]nnotationProcessor|"
                 r"[pP]rovided|[dD]esugaring|[pP]latform)|classpath|kapt\w*|ksp\w*|lintChecks|lintPublish)")
LIBRARY = (r"[^/]+\.(?i:jar|aar|war|ear|apk|aab|ipa|cn1lib|klib|nupkg|whl|egg|gem|crate|phar|tgz|tbz2?|txz|tar(?:\.\w+)?|7z|rar|deb|rpm|msi|dmg|pkg|"
           r"dll|so(?:\.\d[\d.]*)?|a|dylib|lib|exe|node|wasm|min\.m?js)")
IMAGE_KEY = r"""(?:^|[\s{,"'-])(?:image|container)["']?\s*:\s*["']?[^\s{]"""
# What npm takes for a version and is a name: it means another one tomorrow.
TAG = r"(?:next|latest|canary|beta|alpha|rc|dev|nightly|stable|edge|experimental)"
# In a command: another repository, or an archive or a release from an address.
FETCHED = r"\bgit\s+clone\b|/releases/(?:download|latest)/|://\S*\.(?:jar|aar|zip|t[gbx]z\w*|tar(?:\.\w+)?|deb|dmg|pkg|exe|msi|whl)(?![\w.])"
KEY_ALONE = r"""|^[\s-]*\?\s+["']?(?:uses|image|container)\b"""  # the long form of a key: "? uses", with its value on the next line
# Each kind of file this knows: (file name, its strict reader or None, what a line looks like that names a
# dependency though it holds no version). A lock file has "lock" there, and one that is read is not for the net.
KINDS = [(re.compile(r"(^|/)(?:%s)$" % names), reader, re.compile(told) if told and told not in ("lock", "archive", "library") else told) for names, reader, told in (
    (r"[^/]*pom\.xml", from_pom, r"(?!)"),
    (r"package\.json", from_package, r"(?!)"),
    (r"package-lock\.json|npm-shrinkwrap\.json", from_package_lock, None),
    (r"(maven|gradle)-wrapper\.properties", from_wrapper, r"^\s*(?:distribution|wrapper)Url\b"),
    (r"[^/]+\.gradle(\.kts)?(\.txt)?", from_gradle,
     CONFIGURATION + r"""\s*\(?\s*(?:\w+\s*\(\s*)?["'][\w$][^"':]*:|["'][\w$.{}-]+:[\w$.{}-]+:[^"']*[\d$+]|["']\w[\w-]*\.[\w.-]+:[\w.-]+:?["']|["'][\w.-]+:[\w.-]+:(?:[\w.-]*-SNAPSHOT|[0-9a-f]{7,40})["']"""
     r"""|""" + CONFIGURATION + r"""\s*\(\s*["'][^"':]+["']\s*,|\bgroup\s*[:=]\s*["']|\b(?:id|kotlin)\b.*\bversion\b|\b(?:jcenter|mavenLocal)\b|://|\b(?:url|setUrl|uri)\b[\s=(]*(?!uri\b)[\w"'$]|\w["']?\s*[:=]\s*["']v?\d+["']"""),
    (REQUIREMENTS, from_requirements, r"\S"),
    (r"\.github/workflows/[^/]+\.ya?ml|action\.ya?ml", from_actions, r"""(?:^|[\s{,"'-])uses["']?\s*:|^\s*(?:-\s+)?(?:repository|ref|tag)["']?\s*:\s*["']?(?!\$\{\{)[\w$]|""" + FETCHED + "|" + IMAGE_KEY + KEY_ALONE),
    (r"[^/]+\.[cfv][sb]proj|Directory\.[^/]+\.(props|targets)", None, r"<(?:Global)?Package(?:Reference|Version|Download)\b|<DotNetCliToolReference\b|<Restore\w*Sources"),
    (r"pyproject\.toml(\.txt)?|setup\.py", None,
     r"""(?<!python_)requires?\s*=|=\s*\[\s*["']|^\s*["'][A-Za-z][\w.\[\]-]*(?:["']|\s*@)|\b(?:git|url|index\w*|source)["']?\s*[=:]|=\s*["'](?:\*|[\^~]?\d+["'])"""),
    (r"setup\.cfg", None, r"^\s*[A-Za-z][\w.-]*(\[.*\])?\s*(?:#.*)?$|requires?\s*=\s*\S"),
    (r"Cargo\.toml", None, r"""^\s*[\w."-]+\s*=\s*(?:\{|["'](?:[\^~<>=\s]*\d|\*))|\b(?:git|registry\S*|package)\s*="""),
    (r"pubspec\.yaml", None, r"""^\s+\w+:\s*(?:["']?any\b.*|(?:null|~)\s*(?:#.*)?|#.*)?$|\b(?:git|hosted|url|ref):"""),
    (r"go\.mod", None, r"=>"),
    (r"(?i:([^/]+\.)?(dockerfile|containerfile)([.-](?![^/]*(?:java|py|md|sh)$)[^/]*)?)", None, r"(?i)^\s*(?:FROM\b|ADD\b.*(?:://|git@))|\bfrom=|^\s*(?:ENV|ARG)\s+\w*(?:version|_ver|_tag|_rev|release)\w*\s+v?\d|" + FETCHED),
    (r"(?i:(docker-)?compose(\.[^/]*)?\.ya?ml)", None, IMAGE_KEY + KEY_ALONE),
    (r"codenameone_(settings|library_\w+)\.properties", None, r"(?i)^[^=]*(?:gradle\w*|dep|dependenc\w*|repositor\w*|\.pods[\w.]*|\.spm[\w.]*)\s*[=:]\s*\S|^\s+\S"),
    (r"(?i:versions)\.properties", None, r"(?i)(?:tag|revision|version|branch|commit)\w*\s*[=:]"),  # what our own builds fetch
    (r"gradle\.properties(\.txt)?", None, r"[\w.-]:[\w.-]+:(?:v?\d|[+\[(]|(?i:latest|release)\b)|^(?!\s*(?:org\.gradle|android|systemProp|kotlin)\.)\s*[\w.-]+\s*[=:]\s*v?\d+\s*$"),
    (r"project\.json|dotnet-tools\.json|global\.json|packages\.config", None, r"[\w.-]:[\w.-]+:\d|(?i:version)\s*=\s*\d+\s*$"),
    (r"pnpm-workspace\.yaml", None, r"""^\s+["']?[\w@/.-]+["']?\s*:\s*["']?(?:[\^~*<>=]|v?\d|%s\b|\w+:)""" % TAG),
    (r"extensions\.xml", None, r"<version>\s*\$"),
    (LIBRARY, None, "library"),  # stored here: named with its digest, also when only a pointer to it is (git-lfs)
    (r"[^/]+\.(?i:zip)", None, "archive"),  # the libraries in it are named
    (r"deploy/manifest\.json", None, r"""["']\w*(?:[uU]rl|build)["']\s*:"""),  # what the build hosts install
    (r"ivy\.xml", None, r"<dependency\b"),
    (r"nbproject/project\.properties", None, r"^\s*file\.reference\.[^=]*="),
    (r"build\.xml", None, r"<get\b|<(?:\w+:)?dependency\b|://\S*\.(?:jar|aar|zip|t?gz)\b"),
    (r"[^/]*pom\.xml\.txt", None, r"<version>\s*[^\s\d<]|<artifactId>[^<]*</artifactId>\s*$"),
    (r"package\.json\.txt", None, r"""["'][\w@/.-]+["']\s*:\s*["'](?:[\^~*<>=$]|v?\d+(?:["'\s]|\.)|%s["']|(?:github|gitlab|bitbucket|gist|npm|file|link|workspace|git(?:\+\w+)?|https?):"""
     r"""|[\w.-]+/[\w.-]+(?:#[^"']*)?(?<!\.js)(?<!\.ts)(?<!js\.map)(?<!\.css)(?<!\.json)["'])""" % TAG),
    (r"Gemfile", None, r"^\s*(?:gem|source|git|github)\b"),
    (r"Podfile", None, r"^\s*(?:pod|source)\b"),
    (r"Package\.swift(\.txt)?", None, r"\.(?:package|binaryTarget)\b|\b(?:branch|revision):"),
    (r"CMakeLists\.txt|[^/]+\.cmake", None, r"\b(?:GIT_REPOSITORY|GIT_TAG|URL|URL_HASH|FetchContent_Declare|ExternalProject_Add)\b"),
    (r"[^/]+\.podspec", None, r"\bdependency\b|:git\b|:http\b"),
    (r"[^/]+\.gemspec", None, r"\badd_(?:runtime_|development_)?dependency\b"),
    (r"\.pre-commit-config\.yaml", None, r"\b(?:repo|rev)\s*:"),
    (r"conanfile\.(?:txt|py)", None, r"\brequires?\b|[\w-]/[\w.\[]"),
    (r"\.tool-versions|\.(?:nvmrc|node-version|python-version|ruby-version|java-version)", None, r"\S"),
    (r"composer\.json", None, r"""["'][\w.-]+/[\w.-]+["']\s*:|["']url["']\s*:"""),
    # where a package manager looks for what the manifests name
    (r"\.npmrc|\.yarnrc(\.yml)?|pip\.conf|(?i:nuget\.config)|\.cargo/config(\.toml)?|settings\.xml|(uv|bunfig|poetry)\.toml", None, r"://"),
    (r"build\.sbt", None, r"%"),
    (r"Pipfile|[^/]+\.versions\.toml", None, r"^\s*[\"'\w][^=]*=\s*\S"),
    (r"environment\.ya?ml", None, r"^\s*-\s*\S"),
    (r"yarn\.lock|pnpm-lock\.yaml|bun\.lockb?|poetry\.lock|uv\.lock|Pipfile\.lock|Gemfile\.lock|Podfile\.lock|Package\.resolved|"
     r"composer\.lock|packages\.lock\.json|gradle\.lockfile|requirements\.lock|Cargo\.lock|pubspec\.lock", None, "lock"))]
# Of these the net names only what the pattern of their kind matches: the numbers in an Ant script are mostly about other things.
SCRIPT = re.compile(r"(^|/)(?:nbproject/project\.properties|build\.xml)$")
MANIFEST = re.compile("|".join(kind.pattern for kind, _, _ in KINDS))
KINDS.append((SOURCE, from_source, re.compile(
    r"""(?<![\w.:/-])[A-Za-z][\w-]*(?:\.[\w-]+)+:""" + ARTIFACT + ":" + PACKAGING + r"""(?:["']|[\w.-]*-SNAPSHOT\b|[0-9a-f]{7,40}(?![\w.-])|[$%{\[(\d+]|(?i:latest|release)\b|[rv]\d)"""
    # a group without a dot looks like anything else with colons, unless the artifact is named after it
    r"""|(?<![\w.:/-])(?P<group>[A-Za-z][\w-]+):(?P=group)(?:-[\w.-]*)?:""" + PACKAGING + r"""(?:["']\s*(?:\+|\.|%|,|$)|[$%{\[(\d+]|(?i:latest|release)\b)|<version>\s*(?:[\d$%{\[(]|["']|[rv]\d|(?i:latest|release)\b)""")))


KINDS.append((WEB, None, re.compile(CDN)))


def kind_of(path):
    return next(kind[1:] for kind in KINDS if kind[0].search(path))


def read_all(tree):
    out = Reading()
    for path, commit in sorted(tree.modules.items()):
        out.note(path, "the submodule at commit %s" % commit[:12])
    for path, blob in sorted(tree.links.items()):
        out.note(path, "a symbolic link, to what blob %s says" % blob[:12])
    for path in sorted(tree.paths):
        reader = kind_of(path)[0]
        found = Reading()
        found.marks = out.marks
        try:
            if reader in (from_pom, from_package, from_package_lock):
                reader(tree, path, found)
            elif reader:
                out.left[path] = reader(tree, path, bare(path, tree.text(path), COMMENTS), found)
        except (CheckFailed, AttributeError, LookupError, TypeError, ValueError) as error:
            if tree.lenient:
                continue
            raise error if isinstance(error, CheckFailed) else CheckFailed("%s has a shape this cannot read: %r" % (path, error))
        out.deps |= found.deps
        out.pins |= found.pins
        out.notes += found.notes
    return out


# What a line loses before the net looks at it, as (kinds of file, pattern). Each takes the text it is about and nothing
# after it: the rest of the line can hold a dependency. What needs the grammar of a language to be right is not here.
XML = r"\.xml$|proj$|\.(props|targets)$|(?i:nuget\.config)$|packages\.config$"
STRING = r"""(?:'[^'\\\n]*'|"[^"\\\n]*")"""
WORDS = r"(?:description|summary|title|name|author|license|keywords|homepage)"
LEVEL = (r"(?:(?:java|jdk|python|node|dotnet|go)(?:[-._]v|V)ersion|maven\.compiler\.\w+|(?:source|target)Compatibility|LangVersion|TargetFrameworks?|"
         r"jvmTarget|java-tests\.version|requires-python|rust-version|edition|(?:min|target|compile)_?[sS]dk(?:_?[vV]ersion|Preview)?)")


def patterns(*rows):
    return [(re.compile(kinds), re.compile(pattern)) for kinds, pattern in rows]


COMMENTS = patterns(  # whole lines only: what stands after code can be inside a string
    (XML, r"(?s)<!--.*?-->|<!\[CDATA\[.*?\]\]>"),  # bare() keeps the second: what looks like a comment in it is none
    (r"\.ya?ml$|\.toml(\.txt)?$|\.(py|cfg|txt|in|properties|lock|npmrc|conf)$|(?i:docker|container)file|(Gem|Pod|Pip)file$",
     r"(?m)^[ \t]*#(?![ \t]*(?:syntax|escape)[ \t]*=).*"),
    (r"\.(gradle|sbt|swift|java|kts?|groovy)(s|\.txt)?$|go\.mod$", r"(?m)^[ \t]*(?://.*|/\*(?s:.*?)\*/)"),
    (r"\.sh(\.txt)?$", r"(?m)^[ \t]*#.*"))
QUIET = patterns(
    # the versions of formats, and their namespaces
    (XML, r"""<\?xml[^>]*>|\bxmlns(?::\w+)?\s*=\s*["'][^"']*["']|\bxsi:\w+\s*=\s*["'][^"']*["']|<modelVersion>[^<]*"""),
    (r"\.json$", r"\"\$schema\"\s*:\s*\"[^\"]*\""),
    # a module's own version, which the next line of a table of dependencies cannot follow; and lists of folders
    (r"\.toml(\.txt)?$", r"(?m)^version[ \t]*=.*(?=\n(?:description|requires-python|edition|authors)\b)|^(?:testpaths|pythonpath|packages)[ \t]*=.*"),
    # prose
    (XML, r"(?i)<(%s)>[^<]*</\1>" % WORDS),
    (r"\.ya?ml$", r"""(?m)^[ \t]*(?:- )?%s:[ \t]+(?![\^~<>=v]*\s*\d|any\b|latest\b|dev-|%s[ \t]*(?:\#.*)?$)[^\s"'\[{|>&*#][^\n]*$""" % (WORDS, TAG)),
    (r"\.(json|toml|ya?ml)(\.txt)?$", r"""(?m)(?:^\s*(?:- )?|(?<=[{,])\s*)["']?%s["']?[ \t]*[:=][ \t]*(?!["']\s*(?:[\^~<>=v]*\s*\d|[*xX]["']|any["']|latest\b|dev-|%s["']|[\w.-]+(?::[\w.${}+-]+){1,2}["']))%s""" % (WORDS, TAG, STRING)),
    # the machine a job runs on, the level of a language, the platform of an application
    (r"\.ya?ml$", r"\b(?:ubuntu|macos|windows)-\d[\w.]*"),
    (XML, r"<%s>[^<]*|<(?:source|target|java|jdk|targetJdk|jdk\.version|kotlin\.compiler\.jvmTarget)>[\d.,\[\]()]*(?=<)" % LEVEL),
    (r"", r"""(?<![\w.-])(?:codename1\.arg\.|matrix\.)?%s["']?(?:[ \t]*[:=]+[ \t]*|[ \t]+)(?:%s|\[[^\]\n]*\]|\d[\w.]*)""" % (LEVEL, STRING)),
    (r"pubspec\.yaml$", r"(?m)^(?:[ \t]+sdk|version):.*"),
    (r"CMakeLists\.txt$|\.cmake$", r"(?i)\bcmake_minimum_required\s*\([^)]*\)"),
    # what is left out of a dependency
    (r"\.gradle(\.kts)?(\.txt)?$", r"""\bexclude\b[ \t(]*(?:(?:group|module)[ \t]*[:=][ \t]*%s[ \t]*,?[ \t]*)+""" % STRING),
    # the module's own version, and ours
    (r"^(?!(?:.*/)?(?i:versions)\.properties$).*\.(properties|gradle(\.kts)?)(\.txt)?$", r"(?m)^(?:codename1\.)?version(?:[ \t]*=[ \t]*|[ \t]+)(?:%s|\d[\w.+-]*)$" % STRING),
    (r"", r"""\bcom\.codenameone(?:\.[\w-]+)*(?::[\w.${}-]+(?::[\w.${}+-]+)?|["']\)?\s*version\s*["'][^"'\n]*["'])"""),
    (r"pom\.xml$", r"<version>[^<]*-SNAPSHOT"),
    (r"", r"""(?<![\w.])(?i:cn1|codename)[\w./-]*(?:["']?\s*[=:>]\s*["']?[\w.]*)?-SNAPSHOT\b"""),
    (r"", r"\bghcr\.io/codenameone/[\w./:@${}-]+|<cn1\.[\w.]*>[^<]*"),
    # addresses: of this machine, and of the registries this asks when nothing follows
    (r"", r"(?<![\w.-])(?:127\.0\.0\.1|0\.0\.0\.0)(?![\w.-])"),
    (r"", r"""(["']?)(?:%s|%s|%s(?:simple)?)/?\1(?=[\s"'<)}]|$)""" % (MAVEN, NPM[:-1], PYPI)))
VERSION = re.compile(r"""
    (?<!\d)(?<!\d\.)(?P<dotted>\d+(?:\.\d+)*\.\d+(?:\.[xX*+](?!\w))?|(?<![A-Za-uw-z])\d+\.[xX*+](?!\w))
  | (?:["'>:=\s][~^]|["'](?:[<>]=?|~=|={1,3})\s*|[\w\]](?:==|>=|~=)|\w@[~^]?v?)(?P<ranged>\d+)(?![\w.]*[\dx.])
  | ["'>](?P<interval>[\[(]\s*\d[\d.]*\s*,[\d.\s]*[\])])
  | (?:\w[:@]|["']\s*:\s*["']|=\s*["']|>|(?i:version)\w*\s*[:=]\s*|[\w"']:[ ]+(?=\S+\s*$))(?P<moving>LATEST|RELEASE|latest(?:\.\w+)?|dev-\w+)(?![\w=-])
  | (?i:(?:version|revision|_tag)\w*|\b(?:strictly|prefer|require))["']?\s*(?:[:=>(]|\s(?=["']))\s*["'=]?\s*v?(?P<named>\d[\w-]*)(?![\w-]|\.[\dxX*+])
  | \s(?:--version|-[vV])[ ]+["']?v?(?P<option>\d+)(?![\w-]|\.[\dxX*+])
  | (?:\w@|/[\w.-]{1,200}:)(?P<tag>%s)(?![\w.=/-])
  | (?<![0-9a-f])(?P<commit>(?!0{40})[0-9a-f]{40})(?![0-9a-f])
""" % TAG, re.X)
# A whole number behind any operator of a Python requirement: "x>1", 'y != 2'. Elsewhere that is arithmetic.
PYTHON = re.compile(r"(?:^|/)(?:pyproject\.toml(\.txt)?|setup\.(?:py|cfg))$")
REQUIRED = re.compile(r"[\w\]]\s*(?:===?|[<>!~]=|[<>])\s*v?(\d+)(?![\w.]*[\dx.])")
IMAGE = re.compile(r"(?<![\w{$.])[a-z][\w./-]{0,200}:(?:v?\d[\w.-]*|latest\b)|[\w./-]{1,200}@sha256:\w+")
PORT = re.compile(r"^localhost:|:(?!(?:19|20)\d\d$)\d{4,5}$")  # not 22, 80 or a year: those are tags of images too


def bare(path, body, rules):
    """The text of a file without what these patterns are for, line for line."""
    for kinds, pattern in rules:
        if kinds.search(path):
            body = pattern.sub(lambda m: m.group(0) if m.group(0).startswith("<![CDATA[") else " " + "\n" * m.group(0).count("\n"), body)
    return body


def versions_in(path, line):
    required = set()
    if PYTHON.search(path) or re.search(r"\b(?:pip[\d.]*|uv|pipx)\s+(?:install|add|download|wheel)\b", line):
        required = {m.group(1) for m in REQUIRED.finditer(line)}
    images = IMAGE.findall(line) if re.search(r"\.ya?ml$|(?i:docker|container)file", path) else ()
    return {m.group(m.lastgroup) for m in VERSION.finditer(" " + line)} | required | {image for image in images if not PORT.search(image)}


def unmarked(path, body, marks):
    """The text without the (name, value) pairs that were read, each only in a place the readers look at: the same
    version in the configuration of a plugin is another thing."""
    spans = [span for pair, span in (json_pairs if path.endswith(".json") else xml_pairs)(body) if pair in marks] if marks else ()
    for start, end in reversed(spans):
        body = body[:start] + " " + "\n" * body.count("\n", start, end) + body[end:]
    return body


def xml_pairs(body):
    """((name, text), (start, end)) of the elements with text of what has coordinates, and of the properties, in order."""
    body = re.sub(r"(?s)<!--.*?-->|<!\[CDATA\[.*?\]\]>|<\?.*?\?>", lambda m: " " * len(m.group(0)), body)
    found, stack = [], [("", 0, 0, [])]  # each open element: its name, where it and its content begin, the pairs in it
    for m in re.finditer(r"<(/?)([\w.:-]+)(?:\"[^\"]*\"|'[^']*'|[^<>\"'])*?(/?)>", body):
        if m.group(3):
            continue
        if not m.group(1):
            stack.append((m.group(2), m.start(), m.end(), []))
            continue
        if len(stack) < 2:
            break
        name, start, inside, pairs = stack.pop()
        names = {pair[0] for pair, _ in pairs}
        if name == "properties" and stack[-1][0] in ("project", "profile") or \
                "artifactId" in names and ("groupId" in names or name in ("plugin", "project")):
            found += pairs
        value = body[inside:m.start()]
        if "<" not in value:
            stack[-1][3].append(((name, value.strip()), (start, m.end())))
    return sorted(found, key=lambda pair: pair[1])


OWN = "the version of the module itself"


def json_pairs(body):
    """((name, text), (start, end)) of the entries of the blocks from_package reads, in order."""
    found, stack, key, last = [], [], None, None  # stack: the names of the open objects
    for m in re.finditer(r'"(?:[^"\\]|\\.)*"|[{}\[\],:]', body):
        token = m.group(0)
        if token in "{[":
            stack.append(json.loads(key.group(0)) if key and last == ":" else "")
        elif token in "}]":
            stack.pop()
        elif token[0] == '"' and last == ":":
            block = stack[1:]
            if not block and stack and key.group(0) == '"version"':  # the module's own
                found.append(((OWN, ""), (key.start(), m.end())))
            elif len(block) == 1 and block[0].lower().endswith("dependencies") or block and block[0] in ("overrides", "resolutions", "pnpm"):
                found.append(((json.loads(key.group(0)), json.loads(token)), (key.start(), m.end())))
        elif token[0] == '"':
            key = m
        last = token
    return found


COUNT = re.compile(r", \d+ packages added or changed\b")  # it differs with what is compared, so exceptions leave it out


def libraries_in(archive):
    """The libraries in a zip, each with its digest, or None when it cannot be read."""
    try:
        with zipfile.ZipFile(io.BytesIO(archive)) as files:
            return {"%s in it, sha256 %s" % (name, hashlib.sha256(files.read(name)).hexdigest()[:16])
                    for name in files.namelist() if re.search("(?:^|/)" + LIBRARY + "$", name)}
    except Exception:  # damaged, encrypted, or packed in a way Python does not know
        return None


def net(tree, former, moved, reading):
    """The lines of each file that were added, hold a version or name a dependency, and that no reader took."""
    for path in sorted(tree.paths):
        source, (_, told) = moved.get(path, path), kind_of(path)
        before = former.read(source) if former and source in former.paths else b""
        if tree.read(path) == before or told is None:
            continue
        digest = hashlib.sha256(tree.read(path)).hexdigest()[:16]
        if told == "archive":
            libraries, old = (libraries_in(archive) for archive in (tree.read(path), before))
            for said in ["a zip that cannot be read, sha256 " + digest] if libraries is None else sorted(libraries - (old or set())):
                yield "%s: %s" % (path, said)
            continue
        if told == "library" or b"\0" in tree.read(path):  # also UTF-16, which no reader here knows
            yield "%s: a binary file, sha256 %s" % (path, digest)
            continue
        now, had = tree.text(path), former.text(source) if before else ""
        lines = list(added(path, now, had, reading.left.get(path, now), reading.marks[path]))
        if told == "lock":
            packages = [line for line, _, _ in lines if re.match(r"\W*version\b", line)] or [line for line, _, _ in lines if versions_in(path, line)]
            if lines:
                yield "%s: a lock file no registry was asked about, sha256 %s, %d packages added or changed" % (path, digest, max(1, len(packages)))
            continue
        for line, left, whole in lines:
            found, line = [] if SCRIPT.search(path) or (SOURCE.search(path) or WEB.search(path)) and not MANIFEST.search(path) else sorted(versions_in(path, left)), " ".join(line.split())
            if not found and not told.search(left) and re.search(r"\w", left) and told.search(whole) and not re.search(FETCHED, whole[:-len(line)]):  # of a long RUN the line that fetches is enough
                line = whole
            if found or told.search(left) or line == whole:
                yield "%s: %s" % (path, line if len(line) < 300 else "%s ... with %s, sha256 %s" % (
                    line[:100], ", ".join(found) or "no version", hashlib.sha256(line.encode("utf-8")).hexdigest()[:16]))


def added(path, now, had, left, marks):
    """[(line, what is left of it, it with the lines it goes on from)] of the lines that are new. One that was only moved is not."""
    rules = COMMENTS + QUIET
    had, bared = bare(path, had, rules), bare(path, now, rules)
    before = collections.Counter(zip(placed(had), begun(path, had)))
    for line, quiet, begin, left in zip(now.split("\n"), placed(bared), begun(path, bared), bare(path, unmarked(path, left, marks), rules).split("\n")):
        if before[quiet, begin]:
            before[quiet, begin] -= 1
        elif quiet:
            yield line, left, " ".join((begin + " " + line).split()) if begin else ""


# How a line ends that names a dependency only together with the next one: FROM \, uses: >-, implementation(
GOES_ON = patterns(
    (r"\.gradle(\.kts)?(\.txt)?$", r"[(\[,\\]\s*(?://.*)?$"),
    (r"\.ya?ml$", r"""(?:^|[\s{,"'-])(?:uses|image|container)["']?\s*:\s*(?:[&!]\S+\s*)*(?:[>|][+\-\d]*)?\s*(?:\s#.*)?$"""),
    (r"(?i:docker|container)file", r"[\\`]\s*$"),
    (r"\.swift(\.txt)?$", r"[(\[,]\s*$"),
    (r"(?:^|/)(?:Pod|Gem)file$|\.(?:pod|gem)spec$|(?:^|/)conanfile\.py$", r"[(\[,]\s*$"),
    (r"(?:^|/)CMakeLists\.txt$|\.cmake$", r"\([^()]*$"),
    (XML, r"<[\w:.-]+(?:\s[^<>]*)?$"))


def begun(path, body):
    """For each line what stands on the lines it goes on from, and "" for one that starts by itself."""
    ends = [pattern for kinds, pattern in GOES_ON if kinds.search(path)]
    so_far = ""
    for line in body.split("\n"):
        if not line.strip():
            yield ""
            continue
        yield so_far
        whole = " ".join((so_far + " " + line).split())
        so_far = whole if any(end.search(whole) for end in ends) else ""


def placed(body):
    """The lines, each without its spaces. A version on a line of its own belongs to what stands above it, so that
    line has all of its block before it: the same `version = "1.0"` under another name is a new one."""
    lines = [" ".join(line.split()) for line in body.split("\n")]
    depth = [len(line) - len(line.lstrip()) for line in body.split("\n")]
    outer, table, blocks = [], 0, {}  # the lines this one is in, by their depth; the last [header]; {first line: (digest, up to where)}
    for number, line in enumerate(lines):
        if line:
            while outer and depth[outer[-1]] >= depth[number]:
                outer.pop()
            table = number if line.startswith("[") else table
        first = number
        if re.match(r"""[\s"'<]*(?:version|rev|revision|tag|digest|ref|commit|branch|sha\w*|resolved|url|git)\b""", line, re.I):
            first = max(table, outer[-1] if outer else 0)
            if not first and depth[number] == 0 and not lines[0].startswith("["):
                first = number  # in no block: `version=1` between other settings is about the file
        if first < number:  # its digest goes on from the line before in that block: a lock file has thousands
            digest, done = blocks.get(first) or (hashlib.sha256(), first)
            digest.update("".join(one + "\n" for one in lines[done:number]).encode("utf-8", "surrogatepass"))
            blocks[first] = digest, number
            line = "%s\n%s" % (digest.hexdigest(), line)
        yield line
        if lines[number]:
            outer.append(number)


@functools.lru_cache(maxsize=None)  # the same action stands in many workflows
def tags_of(action, *names):
    """[(commit, name)] of these tags on GitHub, or of all."""
    problem = None
    for attempt in range(4):  # as post() does
        if attempt:
            time.sleep(2 ** attempt)
        try:
            said = git("-c", "credential.helper=", "ls-remote", *(() if names else ("--tags",)), "https://github.com/" + "/".join(action.split("/")[:2]), *names,
                       env=dict(os.environ, GIT_TERMINAL_PROMPT="0", GIT_ASKPASS="false"), timeout=30)
            # A pattern of ls-remote is the end of a name: a branch can be called refs/tags/v1.0.0.
            return [(commit, name) for commit, _, name in (line.partition("\t") for line in said.decode("utf-8").splitlines()) if (name in names if names else name)]
        except (CheckFailed, subprocess.TimeoutExpired) as error:
            problem = error
    raise CheckFailed("the tags of %s: %s" % (action, problem)) from problem


def tagged(action, version):
    """The commits the tags of this version have; more than one, since an annotated tag is an object of its own."""
    return {commit for commit, _ in tags_of(action, *["refs/tags/%s%s%s" % (v, version, end) for v in ("v", "") for end in ("", "^{}")])}


def stands_at(action, version):
    """The releases at the commit of a tag such as v3.1, which can have stayed at 3.1.0 while there is a 3.1.1.

    Empty when no release has that commit: then it counts as the newest one."""
    commits = tagged(action, version)
    found = [re.fullmatch(r"refs/tags/v?(\d+\.\d+\.\d+)(?:\^\{\})?", name) for commit, name in tags_of(action) if commit in commits]
    return {m.group(1) for m in found if m}


def lookup(items):
    """Advisory ids per item. Raises CheckFailed unless every item got an answer."""
    answers = {}
    for start in range(0, len(items), 500):
        part = items[start:start + 500]
        pending = [(item, None) for item in part]
        while pending:
            queries = []
            for (eco, name, version), token in pending:
                eco, name = ADVISED_AS.get((eco, name), (eco, name))
                query = {"package": {"ecosystem": eco, "name": name}, "version": version}
                if token:
                    query["page_token"] = token
                queries.append(query)
            answer = post({"queries": queries})
            results = answer.get("results") if isinstance(answer, dict) else None
            if not isinstance(results, list) or len(results) != len(pending):
                raise CheckFailed("osv.dev answered %s results for %d queries"
                                  % (len(results) if isinstance(results, list) else "no", len(pending)))
            following = []
            for (item, _), result in zip(pending, results):
                if not isinstance(result, dict):
                    raise CheckFailed("osv.dev gave no answer for %s %s %s" % item)
                answers.setdefault(item, []).extend(v["id"] for v in result.get("vulns") or [])
                if result.get("next_page_token"):
                    following.append((item, result["next_page_token"]))
            pending = following
    return answers


def in_range(version, affected):
    """Is a release of an action in what an advisory names? A tag such as v4 is the newest 4."""
    def of(text, fill):
        found = [int(x) for x in re.match(r"v?(\d+(?:\.\d+)*)", text).group(1).split(".")]
        return found + [fill] * (4 - len(found))

    listed = affected.get("versions") or []
    if version in listed or "v" + version in listed:
        return True
    # A range with no fix can still have an end, which GitHub keeps here: "< 3.0.0".
    end = re.fullmatch(r"(<=?)\s*(\d\S*)", str((affected.get("database_specific") or {}).get("last_known_affected_version_range") or ""))
    ranges = [r["events"] for r in affected.get("ranges", []) if r.get("type") != "GIT"]
    moving = version.count(".") < 2
    mine = of(version, float("inf") if moving else 0)
    named = [int(x) for x in version.split(".")]

    def past(last):
        """Is it newer than the last affected one? The newest 2 can be 2.1.0, so for a tag 2 it is not."""
        return named > of(last, 0)[:len(named)] if moving else mine > of(last, 0)

    if not ranges:  # only these, or nothing about versions: all of them
        return not listed or moving and any(of(one, 0)[:len(named)] == named for one in listed)
    order = {"fixed": 0, "introduced": 1, "last_affected": 2}
    for events in ranges:
        inside = bounded = False
        for at, _, kind in sorted((of(event[kind], 0), order[kind], kind) for event in events for kind in order if kind in event):
            text = ".".join(map(str, at))
            if kind == "introduced":
                inside, bounded = (True, False) if mine >= at else (inside, bounded)
            elif mine >= at if kind == "fixed" else past(text):
                inside = False
            else:
                bounded = True
        if inside and (bounded or not end or not (past(end.group(2)) if end.group(1) == "<=" else mine >= of(end.group(2), 0))):
            return True
    return False


def affects(action, version, affected):
    """in_range, and for a short tag also with the release it is at, asked of GitHub only where that can make it another answer."""
    if in_range(version, affected) or version.count(".") >= 2:
        return in_range(version, affected)
    first = version + ".0" * (2 - version.count("."))
    fixes = [re.match(r"[\d.]+", event["fixed"]).group(0) for one in affected.get("ranges", []) if one.get("type") != "GIT" for event in one["events"] if re.match(r"\d", event.get("fixed", ""))]
    if not in_range(first, affected) and not any(fix.startswith(version + ".") for fix in fixes):
        return False
    return any(in_range(release, affected) for release in stands_at(action, version))


def archive(response):
    """The advisories in one of the archives of osv.dev."""
    with zipfile.ZipFile(io.BytesIO(response.read())) as files:
        return [json.loads(files.read(name).decode("utf-8")) for name in files.namelist()]


def action_lookup(items):
    """As lookup, for actions: osv.dev finds nothing when it is asked with a version, so this reads all it has on them."""
    known = collections.defaultdict(list)
    for advisory in post(None, ACTION_ADVISORIES, archive) if items else ():
        for affected in () if advisory.get("withdrawn") else advisory.get("affected") or ():
            known[re.sub(r"^(?:https?://)?(?:www\.)?github\.com/", "", (affected.get("package") or {}).get("name", "").lower())].append((advisory["id"], affected))
    if items and not known:
        raise CheckFailed("osv.dev has no advisory for any action")
    answers = {}
    for item in items:
        action = item[1].lower()
        answers[item] = [one for name in {action, "/".join(action.split("/")[:2])} for one, affected in known[name] if affects(item[1], item[2], affected)]
    return answers


def once(ids):
    """[(id, all its names)]: one advisory is published as GHSA and again as PYSEC, GO or RUSTSEC."""
    ids, groups = sorted(set(ids), key=lambda i: (not i.startswith("GHSA"), i)), []
    for one in ids:
        names = {one} | set(post(None, VULN + one).get("aliases") or ())  # among them the CVE
        same = [] if one.startswith("GHSA") else [g for g in groups if g[1] & names]
        for _, known in same:
            known |= names
        if not same:
            groups.append((one, names))
    return groups


def post(body, url=OSV, read=json.load):
    data = json.dumps(body).encode("utf-8") if body else None
    request = urllib.request.Request(url, data, {"Content-Type": "application/json"})
    problem = None
    for attempt in range(4):
        if attempt:
            time.sleep(2 ** attempt)
        try:
            with urllib.request.urlopen(request, timeout=30) as response:
                return read(response)
        except urllib.error.HTTPError as error:
            problem = error
            error.close()
            if error.code < 500 and error.code != 429:
                break
        except (OSError, ValueError, http.client.HTTPException, zipfile.BadZipFile) as error:
            problem = error
    raise CheckFailed("could not ask %s: %s" % (url.split("/")[2], problem)) from problem


def ask(url):
    """The answer, or None when there is no such thing."""
    try:
        return post(None, url)
    except CheckFailed as error:
        if isinstance(error.__cause__, urllib.error.HTTPError) and error.__cause__.code in (404, 410):
            return None
        raise


PRE_RELEASE = re.compile(r"(?i)alpha|beta|(?<![a-z])(rc|cr|c(?=[.\-_]?\d)|m|b|a|ea|pre|dev|next|preview|canary|snapshot|incubating|nightly|eap|milestone|pr|early|experimental|test|testing|insiders?|unstable)(?![a-z])")
Parsed = collections.namedtuple("Parsed", "numbers suffix epoch build")


def split_version(version):
    """((1, 10, 2), "jre", 0, "") for 1.10.2-jre; None for something that is no version. PyPI's 1!2.0 has the epoch 1."""
    m = re.match(r"v?(?:(\d+)!)?(\d+(?:\.\d+)*)(.*)$", version)
    if not m:
        return None
    found = [int(x) for x in m.group(2).split(".")]
    while found[-1] == 0 and len(found) > 1:
        found.pop()
    suffix, _, build = m.group(3).partition("+")
    return Parsed(tuple(found), suffix.strip(".-_").lower(), int(m.group(1) or 0), build.lower())


def numbers(version, ecosystem=""):
    """1.10.2-jre as (1, 10, 2); None for a pre-release, which on npm is any suffix, or something that is no version."""
    found = split_version(version)
    return None if not found or PRE_RELEASE.search(found.suffix) or found.suffix and ecosystem == "npm" else found.numbers


# Builds of one release for different platforms: none is newer than another.
VARIANT = re.compile(r"(?<![a-z])(?:jre|android|jdk|java|jvm|jakarta|javax|headless)[\d.]*(?![a-z])")
STAGES = {"alpha": 0, "a": 0, "beta": 1, "b": 1, "milestone": 2, "m": 2, "rc": 3, "cr": 3, "c": 3}
LATER = ("sp", "post", "patch", "p", "hotfix", "fix", "update", "u", "r", "rev")


def order(one, other, ecosystem=""):
    """1 when the first of two versions is the later, -1 when the other is, 0 for the same; None when nobody can say.

    Only the order of the numbers is the same everywhere. What follows them is ordered where its meaning is known."""
    def words(text):
        text = VARIANT.sub("", text)
        return [w for w in re.findall(r"[a-z]+", text) if w not in ("release", "final", "ga")], [int(n) for n in re.findall(r"\d+", text)]

    left, right = split_version(one), split_version(other)
    if (left.epoch, left.numbers) != (right.epoch, right.numbers):
        return 1 if (left.epoch, left.numbers) > (right.epoch, right.numbers) else -1
    early = [numbers(version, ecosystem) is None for version in (one, other)]
    if early[0] != early[1]:
        return -1 if early[0] else 1
    # A build counts for nothing in the rules of npm.
    for mine, theirs in [(left.suffix, right.suffix)] + ([] if ecosystem == "npm" else [(left.build, right.build)]):
        (said, counted), (says, counts) = words(mine), words(theirs)
        if said == says and counted != counts:
            return 1 if counted > counts else -1
        if said != says:
            if early[0] and len(said) == len(says) == 1 and said[0] in STAGES and says[0] in STAGES:
                if STAGES[said[0]] != STAGES[says[0]]:
                    return 1 if STAGES[said[0]] > STAGES[says[0]] else -1
                if counted != counts:
                    return 1 if counted > counts else -1
                continue
            elif not early[0] and not says + counts and said[0] in LATER:
                return 1
            elif not early[0] and not said + counted and says[0] in LATER:
                return -1
            return None
    return 0


def newer(version, releases, today, ecosystem=""):
    """Three answers, each (version, date) or None: the newest release above this version that is GRACE days old; one above
    that whose date nobody gives; one that came out on a later day and nobody can say whether it is above: its numbers are the same, or one of the two is a date.

    Of builds with the same numbers one of the same variant, -jre or -android, goes first. Above a pre-release and with no
    release above it, a later pre-release counts. One with the same numbers that came out first is not above, and neither is one of the
    same day: the builds of one release, for Hadoop 2 and for Hadoop 3, are published minutes apart."""
    mine = split_version(version)
    final, found, undated, early, unsure = numbers(version, ecosystem) is not None, [], [], [], []
    # A date as a version, 2021.4.0 or 20030203, is above every count, 0.9 or 2.21, unless the project gave the dates up.
    # Then it went on with 2.0, 2.1 and so on after the last of them. After a single one it can be the old line that lives on.
    dates = [published[:10] for name, published in releases if published and (numbers(name, ecosystem) or (0,))[0] > 1000]
    counts = {False: set(), True: set()}
    for name, published in releases:
        if dates and published and numbers(name, ecosystem) and numbers(name)[0] <= 1000:
            counts[published[:10] > max(dates)].add(numbers(name)[:2])
    begun = len(counts[True] - counts[False])
    since = next((published for name, published in releases if published and name == version), "")
    for name, published in releases:
        theirs, sooner = split_version(name), numbers(name, ecosystem) is None
        if published and (today - datetime.date.fromisoformat(published[:10])).days < GRACE or not theirs or sooner and (final or not published):
            continue
        above, a_date, from_date = order(name, version, ecosystem), theirs.numbers[0] > 1000, mine.numbers[0] > 1000
        if theirs.epoch == mine.epoch and begun > 1 and a_date:
            continue
        if theirs.epoch == mine.epoch and begun and a_date != from_date:
            above = None if begun == 1 else 1
        # -hadoop3 beside -hadoop2: the number names a variant. Of a word that counts what was added to a release it does not.
        words = [re.fullmatch(r"([a-z]{4,})\d+", v.suffix) for v in (theirs, mine)]
        if above == 1 and theirs.numbers == mine.numbers and published and since and published[:10] <= since[:10] and not sooner and \
                all(words) and words[0].group(1) == words[1].group(1) and words[0].group(1) not in ("post", "patch", "build", "update", "revision", "hotfix"):
            continue
        entry = ((theirs.epoch, theirs.numbers), name, (published or "")[:10])
        if above is None and not (published and since and published[:10] <= since[:10]):
            unsure.append(entry)
        elif above == 1:
            (early if sooner else found if published else undated).append(entry)

    def later(one, other):  # by what they are and not as text, in which M9 is above M10; then the one that came out later
        return (one[0] > other[0]) - (one[0] < other[0]) or order(one[1], other[1], ecosystem) or (one[::-1] > other[::-1]) - (one[::-1] < other[::-1])
    newest = functools.cmp_to_key(later)
    top = [f for f in found if f[0] == max(found)[0]]
    best = max([f for f in top if split_version(f[1]).suffix == mine.suffix] or top or early, default=None, key=newest)
    above = max((u for u in undated if not found or u[0] > max(found)[0]), default=None, key=newest)
    either = max(unsure, default=None, key=newest)
    return best and best[1:], above and above[1:], either and either[1:]


@functools.lru_cache(maxsize=None)
def releases_of(ecosystem, name):
    """([(version, date)], {the versions their own publisher tells everybody not to use})."""
    if ecosystem == "Gradle":
        return [(v["version"], "-".join((v["buildTime"][:4], v["buildTime"][4:6], v["buildTime"][6:8]))) for v in post(None, GRADLE_RELEASES)
                if not (v.get("snapshot") or v.get("nightly") or v.get("broken"))], set()
    found = (ask(DEPS % (ecosystem.lower(), urllib.parse.quote(name, safe=""))) or {}).get("versions", [])
    return [(v["versionKey"]["version"], v.get("publishedAt")) for v in found], {v["versionKey"]["version"] for v in found if v.get("isDeprecated")}


def outdated(items, allowed):
    """({item: (version, date)} for the old ones, {item: why it could not be judged})."""
    old, unknown, today = {}, {}, datetime.datetime.now(datetime.timezone.utc).date()
    for item in items:
        if item.ecosystem == ACTIONS or item.name.startswith(OURS):
            continue
        releases, gone = releases_of(item.ecosystem, item.name)
        mine = split_version(item.version)
        # Only PyPI takes 1.0 and 1.0.0 for one version.
        same = [name for name, _ in releases if name == item.version or item.ecosystem == "PyPI" and mine and split_version(name) == mine]
        if not releases:
            unknown[item] = "its registry has no such package"
        elif not same:
            unknown[item] = "there is no such version (deps.dev can be some hours behind a new release)"
        elif not mine:
            unknown[item] = "a version scheme this does not know"
        else:
            if gone.issuperset(same):
                unknown[item] = "its publisher has deprecated it"
            if ("OLD", "%s@%s" % (item.name, item.version)) in allowed:
                continue
            better, undated, unsure = newer(item.version, [one for one in releases if one[0] not in gone], today, item.ecosystem)
            if better:
                old[item] = better
            elif undated:
                unknown.setdefault(item, "%s is newer, and its registry does not say since when" % undated[0])
            elif unsure:
                unknown.setdefault(item, "nothing here knows whether %s is the later one" % unsure[0])
    return old, unknown


def accepted(rev=None):
    """[(line number, what is accepted, a package)], as that revision has them, and (number, "UNREAD", the rest of the line).

    A line without a reason is an error, not an exception."""
    result, lines = [], ""
    if rev:
        if git("ls-tree", "--name-only", rev, "--", ACCEPTED):
            lines = git("show", "%s:%s" % (rev, ACCEPTED)).decode("utf-8")
    elif os.path.exists(ACCEPTED):
        with open(ACCEPTED, encoding="utf-8") as handle:
            lines = handle.read()
    for number, line in enumerate(lines.split("\n"), 1):
        line = " ".join(line.split())
        what, _, rest = line.partition(" ")
        package, _, reason = rest.partition(" ")
        if not line or line.startswith("#"):
            continue
        if line.endswith("<reason>"):
            raise CheckFailed("%s:%d has the words of the output where the reason goes" % (ACCEPTED, number))
        if what == "UNREAD" and re.search(r"[^:]: .* \| .", rest):
            result.append((number, what, COUNT.sub("", rest)))
        elif reason and (re.match(r"[A-Z]+-\S", what) or what == "OLD" and "@" in package[1:]):
            result.append((number, what, package))
        else:
            raise CheckFailed("%s:%d is in none of the forms its header describes, each with a reason" % (ACCEPTED, number))
    return result


def matching(entries, lines, everything, deps):
    """(the NOT CHECKED lines that are accepted, [what is wrong with an entry that is about nothing in the tree]).

    everything: gives all NOT CHECKED lines of the tree. What a registry said of a version that was here before is not
    asked again, so for that the package and the version have to be in the tree."""
    def starts(entry, texts):
        """The longest of the texts that the entry has before its reason; " | " can stand in both."""
        return max((text for text in texts if entry.startswith(COUNT.sub("", text) + " | ")), key=len, default=None)

    taken, wrong, whole = set(), [], None
    names, versions = {item.name for item, _ in deps}, {"%s@%s" % item[1:] for item, _ in deps}
    asked = tuple("%s: %s %s %s, " % ((path,) + item) for item, path in deps)
    for number, kind, what in entries:
        about = what in (versions if kind == "OLD" else names) if kind != "UNREAD" else what.startswith(asked) or starts(what, lines)
        if kind == "UNREAD" and starts(what, lines):
            taken.add(starts(what, lines))
        elif not about:
            whole = everything() if whole is None else whole
            if kind != "UNREAD" or not starts(what, whole):
                wrong.append("%s:%d is about nothing in the tree, so take it out or correct it: %s %s" % (ACCEPTED, number, kind, what))
    return taken, wrong


def chosen(tree, paths):
    """Did somebody here write this dependency, or is it only in a lock file for another's sake?

    A package.json names the version its lock file has, so what is written here is in both."""
    return any(posixpath.basename(path) not in ("package-lock.json", "npm-shrinkwrap.json")
               or posixpath.join(posixpath.dirname(path), "package.json") not in tree.paths for path in paths)


class FakeTree(Tree):
    def __init__(self, files, lenient=False):
        self.cache = {k: v if isinstance(v, bytes) else v.encode("utf-8") for k, v in files.items()}
        self.modules, self.links = {}, {}
        self.paths, self.roots, self.parsed, self.projects, self.lenient = {f for f in files if MANIFEST.search(f) or SOURCE.search(f) or WEB.search(f)}, {}, {}, None, lenient


def self_test_poms(expect):
    def dep(name, version="", tag="dependency", more=""):
        return "<%s><groupId>%s</groupId><artifactId>%s</artifactId>%s%s</%s>" % ((tag,) + tuple(name.split(":")) + ("<version>%s</version>" % version if version else "", more, tag))

    def managed(*deps):
        return "<dependencyManagement><dependencies>%s</dependencies></dependencyManagement>" % "".join(deps)

    up = "<parent><groupId>g</groupId><artifactId>top</artifactId><version>1.7</version></parent>"
    paths = "<project>%s<build><plugins><plugin><artifactId>c</artifactId><version>1.0</version><annotationProcessorPaths>%s</annotationProcessorPaths></plugin></plugins></build></project>"
    expect("the paths of annotation processors", {"pom.xml": paths % (managed(dep("x.y:known", "1.0")), dep("x.y:known", tag="path") + dep("x.y:none", tag="path") + dep("x.y:own", "2.0", "path"))},
           ["Maven org.apache.maven.plugins:c 1.0", "Maven x.y:known 1.0", "Maven x.y:own 2.0"], ["x.y:none, with no version here"])
    expect("properties, parents, profiles", {
        "pom.xml": "<project xmlns='http://maven.apache.org/POM/4.0.0'><artifactId>top</artifactId><version>1.7</version><properties><j>4.13.2</j><k>1.0</k></properties>"
                   + managed(dep("junit:junit", "${j}")) + "<profiles><profile><properties><k>2.0</k></properties></profile>"
                   "<profile><properties><k>LATEST</k>\n<lone.version>7</lone.version>\n</properties></profile></profiles></project>",
        "a/pom.xml": "<project>" + up + "<properties><j>4.12</j></properties>" + dep("junit:junit") + dep("x.y:k", "${k}") + dep("x.y:z", "${no}") + dep("x.y:r", "[1,2)")
                     + dep("${no}:n", "1") + dep("x.y:s", "1-SNAPSHOT") + dep("x.y:top", "2-SNAPSHOT") + dep("h:hh", "3-SNAPSHOT") + dep("com.codenameone:x", "${v}") + dep("x.y:item", "5", "artifactItem")
                     + "<!-- " + dep("no:no", "1") + " -->\n<url>http://h/x-4.12.zip</url>\n</project>",
        "c/pom.xml": "<project><parent><groupId>h</groupId><artifactId>p</artifactId><version>${v}</version></parent><artifactId>hh</artifactId></project>"},
           ["Maven junit:junit 4.13.2", "Maven junit:junit 4.12", "Maven x.y:k 1.0", "Maven x.y:k 2.0", "Maven x.y:item 5"],
           ["x.y:k:LATEST", "x.y:z:${no}", "x.y:r:[1,2)", "${no}:n:1", "x.y:s:1-SNAPSHOT", "x.y:top:2-SNAPSHOT", "what the parent h:p ${v} manages", "<lone.version>7</lone.version>", "<url>http://h/x-4.12.zip</url>"])
    tree = FakeTree({"pom.xml": "<project><groupId>z.z</groupId><artifactId>a</artifactId>" + dep("evil.x:core", "8.0-SNAPSHOT") + "</project>",
                     "b/pom.xml": "<project><groupId>evil.x</groupId><artifactId>b</artifactId></project>"})
    if tree.snapshot("evil.x", "core", "8.0-SNAPSHOT", "z.z") or not tree.snapshot("z.z", "core", "8.0-SNAPSHOT", "z.z"):
        raise AssertionError("the first snapshot asked about is judged by the group of another pom")
    for base, first, second, judged_here, named in (("1.0", "${env.X}", "1.0", ["1.0"], ["${env.X}"]), ("", "1.0", "9.${k}", ["1.0"], ["9.${k}"]), ("", "1.0", "2.0", ["1.0", "2.0"], []), ("", "", "", [], ["${j}"])):
        def said(j):
            return "<properties><j>%s</j></properties>" % j if j else ""
        expect("open in one profile", {"pom.xml": "<project>%s<profiles><profile>%s</profile><profile>%s</profile></profiles>%s</project>" % (said(base), said(first), said(second), dep("a.b:c", "${j}"))},
               ["Maven a.b:c " + v for v in judged_here], ["a.b:c:" + v for v in named])
    halves = "<profiles>%s</profiles>" % "".join("<profile><properties>\n<%s>2</%s>\n</properties></profile>" % (x, x) for x in ("major", "minor"))
    expect("a version of which two profiles give a part each", {"pom.xml": "<project><properties>\n<major>1</major>\n<minor>0</minor>\n</properties>" + halves
                                                                + dep("a.b:c", "${major}.${minor}") + "</project>"}, ["Maven a.b:c 1.0", "Maven a.b:c 1.2", "Maven a.b:c 2.0", "Maven a.b:c 2.2"], [])
    expect("a parent's profile and the child's own property", {
        "pom.xml": "<project><groupId>g</groupId><artifactId>top</artifactId>\n<version>1.7</version><profiles><profile><properties>\n<k>2.0</k>\n</properties></profile></profiles></project>",
        "a/pom.xml": "<project>" + up + "<properties><k>3.0</k>\n<m>3.1</m></properties><profiles><profile><properties><m>4.1</m></properties></profile></profiles>" + dep("x.y:k", "${k}") + dep("x.y:m", "${m}") + "</project>"},
           ["Maven x.y:k 3.0", "Maven x.y:m 3.1", "Maven x.y:m 4.1"], ["<k>2.0</k>"])
    expect("an external parent, repositories", {
        "b-pom.xml": "<project><parent><groupId>o.s</groupId><artifactId>p</artifactId><version>2.5</version></parent><properties>\n<jackson.version>2.0</jackson.version>\n</properties>"
                     "<repositories><repository><url>https://repo.maven.apache.org/maven2</url></repository><repository><url>https://evil.example/m2</url></repository></repositories>"
                     "<dependencies>" + dep("o.s:web") + "</dependencies><build><plugins><plugin><artifactId>jar</artifactId></plugin></plugins></build></project>"},
           ["Maven o.s:p 2.5"], ["what the parent o.s:p 2.5 manages", "o.s:web, with no version here", "org.apache.maven.plugins:jar, with no version here",
                                 "<jackson.version>2.0</jackson.version>", "the repository https://evil.example/m2"])
    for where, parent in (("another group", "<groupId>o.s</groupId><artifactId>top</artifactId><version>1</version>"), ("another version", "<groupId>g</groupId><artifactId>top</artifactId><version>0.9</version>")):
        name, version = re.findall(r">([^<]+)<", parent)[0], re.findall(r">([^<]+)<", parent)[2]
        expect("a parent that is not the pom beside it, by " + where, {
            "pom.xml": "<project><groupId>g</groupId><artifactId>top</artifactId><version>1</version></project>", "a/pom.xml": "<project><parent>" + parent + "</parent></project>"},
               ["Maven %s:top %s" % (name, version)], ["what the parent %s:top %s manages" % (name, version)])
    expect("a parent whose own parent has its group, and a library that is a file", {
        "pom.xml": "<project><parent><groupId>com.codenameone</groupId><artifactId>x</artifactId><version>1</version></parent><artifactId>top</artifactId></project>",
        "a/pom.xml": "<project><parent><groupId>com.codenameone</groupId><artifactId>top</artifactId><version>1</version></parent>"
                     + dep("com.codenameone:codenameone-buildclient", "7.0", more="<scope>system</scope><systemPath>/lib/b.jar</systemPath>")
                     + dep("g.x:a", "1.0", more="<scope>system</scope><systemPath>/lib/a.jar</systemPath>") + "</project>"}, [], ["g.x:a:1.0 from the file /lib/a.jar"])
    bom = "<type>pom</type><scope>import</scope>"
    expect("a BOM of the group, or of the group around it", {
        "pom.xml": "<project><artifactId>top</artifactId><properties><b>5.0</b></properties>" + managed(dep("org.junit:bom", "${b}", more=bom), dep("o.open:bom", "${no}", more=bom)) + "</project>",
        "c/pom.xml": "<project>" + up + "<dependencies>" + dep("org.junit:api") + dep("org.junit.jupiter:api") + dep("org.junitx:api") + dep("o.open:api") + dep("o.p:api") + dep("a.b:tests")
                     + "</dependencies>" + managed(dep("a.b:tests", "2", more="<type>x</type>")) + "<build><plugins>" + dep("org.junit:plug", tag="plugin") + "</plugins></build><profiles><profile>"
                     + managed(dep("o.p:bom", "3", more=bom)) + "<dependencies>" + dep("o.p:api", more="<type>zip</type>") + "</dependencies></profile></profiles></project>"},
           ["Maven org.junit:bom 5.0", "Maven o.p:bom 3", "Maven a.b:tests 2"],
           ["what the BOM org.junit:bom:5.0 manages", "o.open:bom:${no}", "org.junitx:api, with no version here", "o.open:api, with no version here", "o.p:api, with no version here",
            "a.b:tests, with no version here", "org.junit:plug, with no version here", "what the BOM o.p:bom:3 manages"])


def self_test_forms(expect):
    """(files, what is judged, what is named: a text, or the number of a line of the first file)."""
    # a whole number is a version too, and so is one on the line after the name
    for files, want, named in (
            ({"package.json.txt": '"electron": "33",\n"a": "b"'}, [], [0]),
            ({"pyproject.toml": 'rich = "13"\nname = "x"'}, [], [0]),
            ({"gradle.properties": "lib=g:a:33\nguavaVersion=33\norg.gradle.workers.max=4"}, [], [0, 1]),
            ({"src/main/java/A.java": 'x("com.x:v:"\n    + V);\ny("junit:junit:"\n    + V);\nz("HH:mm:"\n    + s);'}, [], [0, 2])):
        first = next(iter(files.values())).split("\n")
        expect("whole %s" % list(files), files, want, [" ".join(first[n].split()) for n in named])
    v1 = '{"dependencies": {"x": {"version": "4.17.1"}}}'
    commit, web = "01234567ab" * 4, "https://repo.maven.apache.org/maven2/org/apache/maven/"
    gradle, flow = "distributionUrl=https\\://services.gradle.org%s/gradle-8.5-bin.zip", ".github/workflows/a.yml"

    def npm(name, version):
        return "https://registry.npmjs.org/%s/-/%s-%s.tgz" % (name, name.split("/")[-1], version)
    for files, want, named in (
            ({"w/maven-wrapper.properties": "# wrapperVersion=1.0\nwrapperVersion=3.3.2\ndistributionUrl=" + web + "apache-maven/3.9.6/apache-maven-3.9.6-bin.zip\nwrapperUrl=" + web
              + "wrapper/maven-wrapper/3.2.0/maven-wrapper-3.2.0.jar\r\ndistributionUrl=" + web + "apache-maven/3.9.6/apache-maven-3.9.5-bin.zip\ndistributionUrl=" + web.replace("repo.", "evil.")
              + "apache-maven/3.9.6/apache-maven-3.9.6-bin.zip\nwrapperVersion=x3.1\n  distributionUrl=https://h/mvnd.zip\nvalidateDistributionUrl=true"},
             ["Maven org.apache.maven.wrapper:maven-wrapper 3.3.2", "Maven org.apache.maven:apache-maven 3.9.6", "Maven org.apache.maven.wrapper:maven-wrapper 3.2.0"], [4, 5, 6, 7]),
            ({"gradle-wrapper.properties": "\n".join(gradle % x for x in ("/distributions", "@evil.example/distributions", ".evil.example/distributions"))}, ["Gradle gradle 8.5"], [1, 2]),
            ({"build.gradle": "implementation 'log4j:log4j:1.2.17'\n// api 'g.x:no:1'\n/* 'g.x:no:2'\n */ implementation(\"g.x:a-b:1.0-jre\") { transitive = false }\nid 'com.android.application' version '8.1.0'\n"
              "id(\"some.other\") version \"3\"\nid 'com.codenameone' version '7.0'\nimplementation 'g:r:1.+'\nimplementation 'g:c:1.0:c@jar'\nimplementation 'g:s:1-SNAPSHOT'\nimplementation \"g:v:$v\"\n"
              "implementation 'g:n'\nimplementation(platform('g:bom'))\nx 'g.h:n'\nimplementation group: 'g', name: 'm', version: v\ndef v = '1.8.0'\nimplementation 'g:sum:1.0' + x\nt 'HH:mm:ss'\n"
              "implementation project(':a:b')\nkotlin(\"jvm\") version libs.k\nmaven { url 'https://evil.example/m2' }\nmaven { url = uri(corp) }\nmaven { url 'https://repo1.maven.org/maven2/' }\n"
              "url = uri(\"https://maven.google.com\")\napply from: 'https://h/x.gradle'\nstrictly('1')\nimplementation 'a:b:1.0', 'a:c:2.0' // evil-3.0\nimplementation 'com.codenameone:x:7.0'\n"
              "id 'org.jetbrains.kotlin.jvm' version v\nimplementation 'g:late:latest.release'"},
             ["Maven log4j:log4j 1.2.17", "Maven g.x:a-b 1.0-jre", "Maven com.android.tools.build:gradle 8.1.0", "Maven a:b 1.0", "Maven a:c 2.0", "Maven com.codenameone:x 7.0"],
             [5, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 24, 25, 26, 28, 29]),
            ({"package.json": '{"name": "x", "version": "1.0.0",\n"packageManager": "pnpm@6.0.0",\n"dependencies": {"a": "33.0.0", "b": "^1.2.3", "c": "*", "d": "file:../d", "e": "npm:left@1.2.3", "f": "o/r"},'
              '"peerDependencies": {"p": ">=16"},\n"scripts": {"x": "npx evil@1.0"},\n"overrides": {"o": {"n": "1"}}, "resolutions": {"r": "2.0.0"}, "pnpm": {"overrides": {"q": "3.0.0"}}}'},
             ["npm a 33.0.0"], [1, 3, "npm b ^1.2.3", "npm c *", "npm e npm:left@1.2.3", "npm f o/r", "npm p >=16", "npm n 1, where others are overridden", "npm r 2.0.0, where others are overridden",
                                "npm q 3.0.0, where others are overridden"]),
            ({"package.json": '{"dependencies": {"a": "1.0.0"}}', ".npmrc": "fund=false\nregistry=https://evil.example/npm"}, [], ["npm a 1.0.0", "registry=https://evil.example/npm"]),
            ({"package.json": '{"dependencies": {"x": "^4.17.1", "late": "^2.0.0", "exact": "1.2.3", "fork": "1", "alias": "npm:left@1"}}', "w/package.json": '{"dependencies": {"x": ">=1", "z": ">=1"}}',
              "no/package.json": '{"dependencies": {"x": ">=2"}}', "package-lock.json": json.dumps({"packages": {
                  "": {"version": "1", "dependencies": {"x": "^4.17.1", "late": "^1.0.0", "fork": "1", "alias": "npm:left@1"}}, "w": {"version": "9", "dependencies": {"x": ">=1", "z": ">=1"}},
                  "node_modules/x": {"version": "4.21.0", "resolved": npm("x", "4.21.0")}, "node_modules/late": {"version": "1.1.0"}, "node_modules/w": {"link": True, "resolved": "w"}, "node_modules/bare": {},
                  "node_modules/fork": {"version": "1.0.0", "resolved": "git+ssh://git@h/o/r.git#abc"}, "node_modules/x/node_modules/@s/y": {"version": "1.5.0", "resolved": npm("@s/y", "1.5.0")},
                  "node_modules/other": {"version": "1.3.0", "resolved": npm("x", "1.3.0")}, "node_modules/ms": {"version": "2.1.3", "resolved": npm("ms", "0.7.0")}, "w/node_modules/z": {"version": "7.0.0"}, "node_modules/alias": {"name": "left", "version": "1.9.0", "resolved": npm("left", "1.9.0")}}}),
              "v1/package-lock.json": v1},
             ["npm x 4.21.0", "npm late 1.1.0", "npm exact 1.2.3", "npm @s/y 1.5.0", "npm z 7.0.0", "npm left 1.9.0"],
             ["npm late ^2.0.0", "npm x >=2", "npm fork from git+ssh://git@h/o/r.git#abc", "npm bare from a source the lock file does not name", "npm other from " + npm("x", "1.3.0"), "npm ms from " + npm("ms", "0.7.0"),
              "a lock file of version 1, whose entries are not read, sha256 " + hashlib.sha256(v1.encode()).hexdigest()[:16]]),
            ({"requirements-dev.txt": "Flask_Thing==1.2 # c\n# no==1\nloose>=2\ndjango\nstar==1.0.*\nx[e]==1.0\ny==1.0; python_version<'3'\nx @ https://h/x.zip\n-r base.txt\n--index-url https://pypi.org/simple\nhash==1.0 \\\n  --hash=x"},
             ["PyPI flask-thing 1.2"], [2, 3, 4, 5, 6, 7, 8, "--index-url https://pypi.org/simple", 10, 11]),
            ({"requirements.txt": "# c\rminimist==0.0.8\n# d\x85y==1.0\n"}, ["PyPI minimist 0.0.8", "PyPI y 1.0"], []),
            ({"pom.xml": "<project><artifactId>a</artifactId><version>1.0</version><!-- </project> -->\n<properties><k>1.0</k></properties>\n<dependency><groupId>g</groupId><artifactId>b</artifactId><version>${k}</version></dependency>\n"
              "<configuration>\n<tool><version>1.0</version></tool>\n<properties><k>1.0</k></properties>\n<item><artifactId>c</artifactId><version>1.0</version></item>\n</configuration></project>"},
             ["Maven g:b 1.0"], [4, 5, 6]),
            ({"package.json": '{"dependencies": {"a": "1.0.0", "b": "1"},\n"config": {"a": "1.0.0"}, "x": {"dependencies": {"a": "1.0.0"}}}'}, ["npm a 1.0.0"], [1, "npm b 1"]),
            ({"pom.xml": "<project><repositories><repository><url>https://maven-central-evil.storage.googleapis.com/maven2</url></repository><repository><url>https://maven-central-eu.storage-download.googleapis.com/maven2</url>"
              "</repository></repositories></project>"}, [], ["the repository https://maven-central-evil.storage.googleapis.com/maven2"]),
            ({"src/main/java/A.java": "x = \"implementation 'com.x:y-z:1.2.3'\\n\";\n// com.x:no:1.0\n /* com.x:no:1.0 */\ny(\"com.x:v:\" + V, \"com.x:w:1.0-jre\", 1.5);\n\"com.x:s:%s\"\ntime = \"HH:mm:ss\"; f(\"a:b\", 2.0);\n"
              "s = \"<version>\" + v;\nt = \"com.x:u:1.\" + minor;\nu = \"junit:junit:4.12\"; http://h:80:1.2", "a/b.sh": "# g.h:no:1.0\nmvn get -Dartifact=g.h:i:2.0 -Dartifact=g.h:j:$V"},
             ["Maven com.x:y-z 1.2.3", "Maven com.x:w 1.0-jre", "Maven junit:junit 4.12", "Maven g.h:i 2.0"], [3, 4, 6, 7, "mvn get -Dartifact=g.h:i:2.0 -Dartifact=g.h:j:$V"]),
            ({"requirements.txt": "--index-url https://pypi.org/simple --extra-index-url https://evil.example/simple\na==1.0"}, [], [0, 1]),
            ({"requirements.txt": "a==1.0", "requirements/b.txt": "--extra-index-url https://evil.example/simple"}, [], ["a==1.0", "--extra-index-url https://evil.example/simple"]),
            ({flow: "- uses: actions/checkout@v4\n  uses: o/r/sub@1.2.3 # evil-1.0\n- uses: p/q@%s # v2.0.1\n- uses: ./.github/actions/z\n# - uses: no/no@v1\n- uses: p/s@%s\n- uses: o/b@main\n- uses: 'o/c@v3'\n"
              "- {uses: o/flow@v5}\n- uses: docker://alpine:3\n- uses: o/w@release/v3\n- uses: p/t@%s # v2" % ((commit,) * 3), "x/action.yml": "    - uses: actions/cache@v3"},
             ["GitHub Actions actions/checkout 4", "GitHub Actions o/r/sub 1.2.3", "GitHub Actions p/q 2.0.1", "GitHub Actions actions/cache 3"], [5, 6, 7, 8, 9, 10, 11]),
            ({"pom.xml": "<project><repositories><repository><url>https://maven.google.com:x@evil.example/m2</url></repository><repository><url>https://maven.google.com:8443/m2</url>"
              "</repository><repository><url>https://maven.google.com/</url></repository></repositories></project>"},
             [], ["the repository https://maven.google.com:x@evil.example/m2", "the repository https://maven.google.com:8443/m2"]),
            ({"src/main/java/A.java": "a(\"com.x:y:aar:1.2.3\");\nb(\"com.x:n:jar:linux-x86_64:1.4\");\nc(\"com.x:o:pom:\" + V);\nd(\"junit:junit:jar:$V\");\ne(\"a.b:c:jar:d:e\");"},
             ["Maven com.x:y 1.2.3", "Maven com.x:n 1.4"], [2, 3]),
            ({"src/main/java/A.java": "a(\"com.x:y:1.2.3:linux\");\nb(\"com.x:n:1.2.3\" + s);\nc(\"com.x:o:1.2.3$q\");\nd(\"com.x:p:1.10.%s\");\n/* api */ e(\"com.x:q:1.0\");\n/** com.x:no:1.0\n * com.x:no:1.0 */ f(\"com.x:r:1.5.\");"},
             ["Maven com.x:y 1.2.3", "Maven com.x:q 1.0", "Maven com.x:r 1.5"], [1, 2, 3]),
            ({"src/main/D.java": "a(\"junit:junit:\" + V);\nb(\"junit:junit:4\");\nc(\"commons-io:commons-io:\" + V);\nd(\"log4j:log4j:[1.0,2.0)\");\ne(\"com.g:guava:r09\");\nf(\"com.g:g:v3-rev1-1.2\");\n"
              "g(\"com.x:y:latest.release\");\nh(\"com.x:y:LATEST\");\ni(\"asm:asm-all:\" + V);\nj(\"HH:mm:\" + s);\nk(\"a:b:\" + s);\nl(\"stun:stun.h.org:3478\");"}, [], list(range(9))),
            ({"src/latest/A.java": "x(\"com.x:y:1.0\");", "src/integrationTest/A.java": "x(\"com.x:no:1.0\");", "src/testFixtures/A.java": "x(\"com.x:no:1.0\");"}, ["Maven com.x:y 1.0"], []),
            ({"src/main/B.kt.txt": "x(\"com.x:y:1.0\")", "src/main/C.javas": "x(\"com.x:z:1.0\");"}, ["Maven com.x:y 1.0", "Maven com.x:z 1.0"], []),
            ({"build.gradle": "id 'org.jetbrains.kotlinx.kover' version '0.9.1'\nid 'com.android.compose.screenshot' version '0.0.1'\nid 'org.springframework.boot.experimental.thin' version '1.0'\n"
              "id 'org.springframework.boot' version '3.0.0'\nid 'org.jetbrains.kotlin.jvm' version '2.0.0'"},
             ["Maven org.springframework.boot:spring-boot-gradle-plugin 3.0.0", "Maven org.jetbrains.kotlin:kotlin-gradle-plugin 2.0.0"], [0, 1, 2]),
            ({"package.json": '{"dependencies": {"x": "^1.0.0"}}', "package-lock.json": '{"packages": {"": {"dependencies": {"x": "^1.0.0"}}, "node_modules/x": {"version": "1.0.0"}}}', ".npmrc": "registry=https://evil.example/"},
             [], ["npm x 1.0.0 from the registry .npmrc names", "registry=https://evil.example/"]),
            # kinds that are only named
            ({"Dockerfile-run.base": "FROM alpine:3.20\nRUN x", "Dockerfile-notes.md": "FROM a:1"}, [], [0]),
            ({"ivy.xml": "<dependency org='log4j' name='log4j' rev='1.2.17'/>\n<info module='x'/>"}, [], [0]),
            ({"nbproject/project.properties": "file.reference.bcprov-1.46.jar=lib/bcprov-1.46.jar\njavac.source=1.8\ndist.jar=dist/a-1.0.jar"}, [], [0]),
            ({"build.xml": "<project>\n<get src='https://h/log4j-1.2.17.jar' dest='x'/>\n<javac source='1.8'/>\n</project>"}, [], [1]),
            ({"t/pom.xml.txt": "<version>1.0</version>\n<version>${v}</version>\n<x/>"}, [], [0, 1]), ({"t/package.json.txt": "\"a\": \"^1.0.0\"\n\"b\": \"x\""}, [], [0]),
            ({"t/Package.swift.txt": ".package(url: u, branch: b)\nlet x = 1"}, [], [0]),
            ({flow: "- run: pip install x==1.2 y~=3\n- run: npm i -g z@4\n- run: npm i -g z@latest\n- run: docker run alpine:3\nhugo-version: '0.171.0'\nfoo-version: 5\nref: %s\nx: {v: [1.x, 2.+]}\n"
              "image: a@sha256:abcdef\nimage: debian\ncontainer: ${{ matrix.x }}\n- {image: 'redis:7'}\nx: localhost:80\nx: redis:6379\nrun: x node:22\nrun: x m/server:2022\ncron: '11 0 * * *'\nx: ${a:0:12}\nport: 1" % ("ab" * 20)}, [], list(range(12)) + [14, 15]),
            ({"a.csproj": "<Project Sdk=\"MSTest.Sdk/3.3.1\">\n<PackageReference Include='A' Version='1.0'/>\n<PackageReference Include='B'/>\n<V>[1,2)</V>\n<RestoreSources>https://h/n</RestoreSources>\n<Nullable/>"}, [], [0, 1, 2, 3, 4]),
            ({"pyproject.toml": "[project]\nname = \"me\"\ndependencies = [\"flask==1.0\",\n  'bare', 'b', # c\n  \"x>=2\"]\nrich = \"*\"\nf = { git = \"https://h/f\" }\n[a]\nversion = \"4.0\""}, [], [2, 3, 4, 5, 6, 8]),
            ({"setup.py": "R = ['a']\nR += [\n  'c',\n]\nsetup(version='1.0', install_requires=R)", "setup.cfg": "[options]\ninstall_requires =\n    d # c\nzip_safe = no"}, [], [0, 2, 4, "d # c"]),
            ({"Cargo.toml": "[package]\nname = \"m\"\n[dependencies]\nserde = \"1\"\nany = \"*\"\nlate = { version = \"0.4\" }\n[dependencies.a]\nversion = \"2.0\"\n[x]\ndescription = \"1.0\""}, [], [3, 4, 5, 7, 9]),
            ({"pubspec.yaml": "name: me\ndependencies:\n  http: ^1.0.0\n  loose: any\n  bare: # c\n  g:\n    git: https://h/g"}, [], [2, 3, 4, 5, 6]),
            ({"go.mod": "module m\nrequire x.y/a v1.2.3 // indirect\nreplace x.y/z => ../z"}, [], [1, 2]),
            ({"Dockerfile": "# syntax=docker/dockerfile:1.4\n# FROM no:1\nARG GO_VERSION=1.22\nFROM golang AS build\nRUN get x-8.4.0.1-r1.tgz\nRUN make -j4\nEXPOSE 8080\nCOPY --from=busybox /a /a"}, [], [0, 2, 3, 4, 7]),
            ({"docker-compose.yml": "services:\n  a:\n    image: redis"}, [], [2]),
            ({"codenameone_settings.properties": "codename1.version=1.3\ncodename1.arg.android.gradleDep=implementation 'a:b'\ncodename1.arg.ios.pods=\\\n  Lib\ncodename1.arg.android.x=y-4.5"}, [], [1, 2, 3, 4]),
            ({"gradle.properties": "org.gradle.jvmargs=-Xmx4g\nversion=1.2.3\nkotlinVersion=1.9.0\nlib=g:a:1.0", "global.json": "{\"version\": \"8.0.100\"}"}, [], [2, 3, "{\"version\": \"8.0.100\"}"]),
            ({".mvn/extensions.xml": "<version>1.2</version>\n<version>${v}</version>"}, [], [0, 1]), ({"Gemfile": "gem 'rails'\nputs 1"}, [], [0]), ({"Podfile": "pod 'A'\nend"}, [], [0]),
            ({"Package.swift": ".package(url: u, branch: b)\nlet x = 1"}, [], [0]), ({"composer.json": "\"a/b\": \"*\"\n\"type\": \"x\""}, [], [0]), ({"build.sbt": "\"g\" % \"a\" % v\nx := y"}, [], [0]),
            ({"NuGet.Config": "<add key='n' value='https://evil.example/n'/>\n<x/>"}, [], [0]), ({"Pipfile": "[packages]\nx = \"*\""}, [], [1]), ({"environment.yml": "dependencies:\n  - numpy"}, [], [1]),
            ({"gradle/libs.versions.toml": "[versions]\nq = \"33\""}, [], [1])):
        path = next(iter(files))
        lines = [" ".join(line.split()) for line in files[path].replace("\r", "").split("\n")]
        expect(path, files, want, [lines[one] if isinstance(one, int) else one for one in named])
    for path, body, count in (("Cargo.lock", '[[package]]\nname = "a"\nversion = "1.0.0"\n[[package]]\nname = "b"\nversion = "1.0.0"\n', 2), ("yarn.lock", "# yarn 1\nleft@^1:\n  version \"1.0.0\"\n  resolved \"h/1.0.0\"\n", 1),
                              ("Podfile.lock", "PODS:\n  - A (1.0.0)\n  - B (2.0.0)\n", 2), ("pubspec.lock", "packages:\n  p:\n    source: hosted\n    version: \"1.0.0\"\n", 1), ("bun.lock", "x\n", 1)):
        expect(path, {path: body}, [], ["a lock file no registry was asked about, sha256 %s, %d packages added or changed" % (hashlib.sha256(body.encode()).hexdigest()[:16], count)])
    pointer = b"version https://git-lfs.github.com/spec/v1\noid sha256:0\nsize 1\n"
    expect("a pointer to a library", {"lib/a.jar": pointer}, [], ["a binary file, sha256 " + hashlib.sha256(pointer).hexdigest()[:16]])
    for name in ("x/action.yml", "docker-compose.yml"):
        for line in ("image : redis", "- \"image\" : redis", "? image", "- ? image"):
            expect(line + " in " + name, {name: line + "\n"}, [], [line])
    for line in ("- uses : a/b@main", "\"uses\" : a/b@main", "? uses"):
        expect(line, {".github/workflows/a.yml": line + "\n"}, [], [line])
    expect("a library stored as a file", {"lib/a.jar": b"PK\0\1"}, [], ["a binary file, sha256 " + hashlib.sha256(b"PK\0\1").hexdigest()[:16]])
    wide = "FROM a:1\n".encode("utf-16")
    for rc, other in (("# registry=https://old.example/npm", False), ("; registry=https://old.example/npm", False), ("registry=https://registry.npmjs.org", False), ("registry = \"https://registry.npmjs.org/\"", False),
                      ("//h/:_authToken=x", False), ("\"registry\"=\"https://evil.example\"", True), ("@a:registry=https://evil.example", True), ("registry=${WHERE}", True)):
        if elsewhere(FakeTree({"package.json": "{}", ".npmrc": rc}), "package.json") != other:
            raise AssertionError("another registry: " + rc)
    for name, line in ((".mvn/extensions.xml", "<version>2.0-SNAPSHOT</version>"), ("gradle.properties", "evilVersion=2.0-SNAPSHOT"), ("build.gradle.kts", "implementation(\"a.b\", \"c\", v)"),
                       ("build.gradle.kts", "implementation(\"a.b\", \"c\", \"5\")")):
        expect(line, {name: line + "\n"}, [], [line])
    expect("snapshots of ours", {"gradle.properties": "cn1.version=8.0-SNAPSHOT\n", "a.properties": "x=codenameone-core-8.0-SNAPSHOT.jar\n"}, [], [])
    for written in ("'com.g:play:12.0.+'", "com.x:y:1.2.*", "com.x:y:1.2.3+4", "com.x:y:1.2.3~b", "com.x:y:1.2\"$V\"", "com.x:y:1.2`v`", "com.x:y:1.2.3#{v}"):
        expect("only a part of a version", {"tools/a.sh": "get " + written + "\n"}, [], ["get " + written])
    for written in ("'com.x:y:1.2.3'", "com.x:y:1.2.3@aar", "\\\"com.x:y:1.2.3\\\"", "(com.x:y:1.2.3)", "com.x:y:1.2.3!!", "\"\"\"com.x:y:1.2.3\"\"\"", "com.x:y:1.2.3:sources", "com.x:y:1.2.3."):
        expect("a whole version", {"tools/a.sh": "get " + written + "\n"}, ["Maven com.x:y 1.2.3"], [])
    for line in ('id("org.springframework.boot") version "3.0" + x', "api 'g.h:a:1.0'.concat(x)"):
        expect("a version that goes on", {"build.gradle.kts": line + "\n"}, [], [line])
    expect("a version that is changed", {"src/main/java/A.java": "a(\"com.x:y:1.2.3\".replace(a, b));\nb(\"com.x:z:1.2.3\".equals(c));\n"}, ["Maven com.x:z 1.2.3"], ["a(\"com.x:y:1.2.3\".replace(a, b));"])
    words = {"gradle/libs.versions.toml": ['license = "com.x:license-core:1.0"', 'name = "com.github.x.license:0.16.1"'], "Cargo.toml": ['title = "*"'], "pyproject.toml": ['name = "latest"'],
             "pubspec.yaml": ['license: "any"', "title: any"], "package.json.txt": ['"name": "*"', '"title": "latest"', '"license": "dev-master"'], "pnpm-workspace.yaml": ["title: latest", "title: next", "name: 'beta'"]}
    for path, lines in words.items():
        expect("a word that is a dependency in " + path, {path: "\n".join(["[dependencies]"] * path.endswith("toml") + ["dependencies:"] * path.endswith("yaml") + [" " * 2 * path.endswith("yaml") + line for line in lines]) + "\n"}, [], lines)
    lines = ['"a": "1 || 2"', '"b": "next"', '"c": "v1"', '"d": "github:o/r"', '"e": "o/r"', '"f": "o/r#main"']
    expect("ranges and tags in a template", {"package.json.txt": "\n".join(lines + ['"main": "dist/index.js"', '"x": "y"']) + "\n"}, [], lines)
    expect("a catalog of pnpm", {"pnpm-workspace.yaml": "packages:\n  - 'a/*'\ncatalog:\n  a: 18\n  b: next\n  react: ^18\n"}, [], ["a: 18", "b: next", "react: ^18"])
    lines = ["ADD https://h/evil.jar /x", "ADD --checksum=sha256:ab https://h/evil.tgz /x"]
    expect("what a container adds", {"Dockerfile": "\n".join(lines + ["ADD a.txt /x"]) + "\n"}, [], lines)
    lines = ['    "x>1",', '    "y<2",', '    "z >= 2",', '    "w != 3",', '    "v>= 2",', '    "u~=2"']
    expect("whole numbers of Python", {"pyproject.toml": "[project]\nrequires-python = \">=3\"\ndependencies = [\n" + "\n".join(lines) + "\n]\n"}, [], [x.strip() for x in lines])
    expect("whole numbers of setup.cfg", {"setup.cfg": "[options]\ninstall_requires =\n  x>1\n  y >= 2\n"}, [], ["x>1", "y >= 2"])
    expect("a tool of a package", {"package.json": '{"name": "a", "version": "1.2.3",\n"devEngines": {"packageManager": {"name": "pnpm",\n"version": "9.1.0"}}}'}, [], ['"version": "9.1.0"}}}'])
    lines = ["dep=com.x:y:+", "dep=com.x:y:[1,2)", "dep=com.x:y:v7", "guava=33"]
    expect("properties of Gradle", {"gradle.properties": "\n".join(lines + ["org.gradle.workers.max=4"]) + "\n"}, [], lines)
    expect("what is left out in Gradle", {"build.gradle": "implementation('a.b:e:2.0') { exclude group: 'x' }\nimplementation('a.b:f:2.0') {\n  exclude group: 'x', module: 'y'\n  exclude(module = \"y\", group = \"x\")\n}\nx group: 'z'\n"},
           ["Maven a.b:e 2.0", "Maven a.b:f 2.0"], ["x group: 'z'"])
    odd = 'x("org.webjars:3d-force-graph:1.70.0");'
    moving = ['x("com.github.o:r:master-SNAPSHOT");', 'x("com.github.o:r:-SNAPSHOT");', 'x("com.github.o:r:abcdef1234");']
    expect("odd names and versions in a source", {"A.java": odd + "\n" + "\n".join(moving) + "\n// at 12:30:1.2 and a.b:30:1.2 and a.b:c:deadline\n"}, ["Maven org.webjars:3d-force-graph 1.70.0"], moving)
    expect("odd versions in a list of Gradle", {"build.gradle": 'def l = ["com.github.o:r:master-SNAPSHOT"]\n'}, [], ['def l = ["com.github.o:r:master-SNAPSHOT"]'])
    expect("whole numbers of Gradle", {"build.gradle": "guava = '33'\ndef v = [guava: '33']\nx = 'y'\n"}, [], ["guava = '33'", "def v = [guava: '33']"])
    lines = ["s(\"<version>%s</version>\");" % v for v in ("LATEST", "RELEASE", "r09", "v2")]
    expect("a version in a source", {"src/main/A.java": "\n".join(lines + ['s("<version>x</version>");']) + "\n"}, [], lines)
    lines = ["codename1.arg.ios.pods.sources=https://evil/x", "codename1.arg.android.gradlePlugin=apply plugin 'x'"]
    expect("settings that add something", {"codenameone_settings.properties": "\n".join(lines) + "\n"}, [], lines)
    lines = ["repository: o/r", "ref: v9", "tag: v9", "- run: git clone --branch v9 https://h/x", "- run: curl https://h/releases/download/v9/x.tgz"]
    expect("what a workflow fetches", {".github/workflows/a.yml": "\n".join(lines + ["ref: ${{ github.ref }}", "- run: curl https://h/api"]) + "\n"}, [], lines)
    lines = ["ENV NODE_VERSION 20", "RUN git clone https://h/x -b v7", "RUN curl https://h/v9/x.tgz \\"]
    expect("what a container fetches", {"Dockerfile": "\n".join(lines) + "\n  && rm x \\\n  && ls\n"}, [], lines)
    expect("a product at the start of a line", {"src/main/A.java": "/* a\n * com.x:c:1.0\n */\nint a = b\n * c; f(\"com.x:y:1.2.3\");\n"}, ["Maven com.x:y 1.2.3"], [])
    lines = ["- run: cargo install x --version 5", "- run: gem install x -v 5", "- run: npm i x@next", "- run: npm i x@canary", "- run: docker pull a/b:edge"]
    expect("commands of a workflow", {".github/workflows/a.yml": "\n".join(lines + ["- run: npm run build:dev", "- run: mount -v /a:/b", "- run: mail a@dev.example"]) + "\n"}, [], lines)
    expect("any version of a package", {"pubspec.yaml": "dependencies:\n  d: null\n  e: ~\n  f:\n"}, [], ["d: null", "e: ~", "f:"])
    expect("words", {"a.toml": 'name = "x"\ndescription = "Reads 1.5 and x:y"\n', "b.yaml": "title: The latest 2.0\nname: 'a b 1.2'\n"}, [], [])
    older = '{"packages": {"": {}, "node_modules/a": {"version": "1.0.0", "resolved": "https://registry.npmjs.org/a/-/a-1.0.0.tgz"}}, "dependencies": {"a": {"version": "1.0.0", "dependencies": {"evil": {"version": "1"}}}, "here": {"version": "file:x"}}}'
    expect("the older section of a lock file", {"package-lock.json": older}, ["npm a 1.0.0"], ["npm evil 1, which only the older section of the lock file has"])
    for empty, named in (('{"packages": null, "dependencies": {"evil": {"version": "1"}}}', 1), ('{"lockfileVersion": 3}', 0)):
        expect("a lock file without packages", {"package-lock.json": empty}, [], ["a lock file of version 1, whose entries are not read, sha256 " + hashlib.sha256(empty.encode()).hexdigest()[:16]] * named)
    hidden = "<X><![CDATA[<!--]]></X>\n<PackageReference Include='E' Version='1.0'/>\n<X><![CDATA[-->]]></X>\n<!-- <PackageReference Include='F' Version='1.0'/> <![CDATA[ -->\n"
    expect("a comment that is none", {"a.csproj": hidden}, [], ["<PackageReference Include='E' Version='1.0'/>"])
    expect("the version our builds fetch", {"x/versions.properties": "version=1.9.5\n", "y/a.properties": "version=1.9.5\n"}, [], ["version=1.9.5"])

    def repository(url, more=""):
        return "<repositories><repository><url>%s</url></repository></repositories>%s" % (url, more)
    good, evil = "https://repo.maven.apache.org/maven2", "https://evil.example/m2"
    profile = "<profiles><profile><properties><r>%s</r></properties></profile></profiles>" % evil
    expect("a repository a profile changes", {"pom.xml": "<project><properties><r>%s</r></properties>%s</project>" % (good, repository("${r}", profile))}, [], ["the repository " + evil])
    expect("a repository a child changes", {
        "pom.xml": "<project><groupId>g</groupId><artifactId>top</artifactId><version>1.7</version><properties><r>%s</r></properties>%s</project>" % (good, repository("${r}")),
        "a/pom.xml": "<project><parent><groupId>g</groupId><artifactId>top</artifactId><version>1.7</version></parent><artifactId>a</artifactId><properties><r>%s</r></properties></project>" % evil},
        [], ["the repository %s, whose address its parent writes" % evil])
    for url, named in (("${project.badurl}", 1), ("file:///x", 0), ("${project.basedir}/repo", 0), ("${project.build.directory}/repo", 0)):
        expect("a folder", {"pom.xml": "<project>%s</project>" % repository(url)}, [], ["the repository " + url] * named)
    for ref in ("20240115", "1234567", "0" * 40):
        expect("a number that is no version", {".github/workflows/a.yml": "- uses: a/b@%s\n" % ref}, [], ["- uses: a/b@" + ref])
    for name in ("jcenter()", "mavenLocal()"):
        expect("another repository", {"build.gradle": "repositories { %s }\nrepositories { mavenCentral() }\n" % name}, [], ["repositories { %s }" % name])
    for path, body, want in (
            ("Package.swift", ".package(\n  url: \"https://h/x\",\n  path: y)\n", ".package( url: \"https://h/x\","),
            ("Package.swift", ".binaryTarget(\n  name: \"x\",\n  url: \"https://h/x.zip\")\n", ".binaryTarget( name: \"x\", url: \"https://h/x.zip\")"),
            ("Podfile", "pod 'A',\n  :git => 'evil'\n", "pod 'A', :git => 'evil'"),
            ("build.xml", "<get\n  src=\"https://h/a\"/>\n", "<get src=\"https://h/a\"/>"),
            ("CMakeLists.txt", "cmake_minimum_required(VERSION 3.22)\nFetchContent_Declare(x\n  GIT_TAG main)\n", "GIT_TAG main)"),
            ("a.podspec", "s.dependency 'A'\n", "s.dependency 'A'"), ("a.gemspec", "s.add_dependency 'a'\n", "s.add_dependency 'a'"),
            (".pre-commit-config.yaml", "- repo: https://h/x\n", "- repo: https://h/x"), ("conanfile.txt", "[requires]\nzlib/1.2.11\n", "zlib/1.2.11"),
            (".tool-versions", "nodejs 20\n", "nodejs 20")):
        got = [line.split(": ", 1)[1] for line in net(FakeTree({path: body}), None, {}, read_all(FakeTree({path: body})))]
        assert want in got, "%s goes on: %r, got %r" % (path, body, got)
    for ending in ENDINGS:
        assert SOURCE.search("a/B." + ending) or WEB.search("a/B." + ending), "an ending: " + ending
    expect("a package with the name of a word", {"pubspec.yaml": "dependencies:\n  license: ^1.0.0\n  title: 2.0.0\n  author: any\n"}, [], ["license: ^1.0.0", "title: 2.0.0", "author: any"])
    expect("what our own builds fetch", {"scripts/x/versions.properties": "a.tag=v1.9.5\nb.tag=main\nb.revision=1\n# c\n"}, [], ["a.tag=v1.9.5", "b.tag=main", "b.revision=1"])
    for line, named in (('<script src="https://cdn.jsdelivr.net/npm/htmx.org@1.9.10"></script>', 1), ('import x from "https://cdn.example/x@2/x.mjs"', 1), ('<p>Version 1.2.3</p>', 0), ('<a href="https://example.com/a">1.2</a>', 0)):
        expect("a page", {"docs/a.html": line + "\n", "web/a.mjs": line + "\n", "x/tests/a.js": line + "\n"}, [], [line] * named)
    expect("packagings", {"src/main/A.java": "\"org.x:y:tar.gz:bin:1.2.3\"\n\"org.x:z:klib:1.2.4\"\n\"org.x:y:apk:\" + v\n"}, ["Maven org.x:y 1.2.3", "Maven org.x:z 1.2.4"], ["\"org.x:y:apk:\" + v"])
    for name in ("A.JAR", "B.DLL", "x.tar.xz", "y.7z", "jquery.min.js", "a.dll", "libb.so", "libc.so.1.2", "d.a", "e.dylib", "f.exe", "g.wasm", "h.tgz"):
        expect(name + ", stored", {"lib/" + name: b"\0"}, [], ["a binary file, sha256 " + hashlib.sha256(b"\0").hexdigest()[:16]])
    expect("a zip that is none", {"t.zip": b"x"}, [], ["a zip that cannot be read, sha256 " + hashlib.sha256(b"x").hexdigest()[:16]])
    expect("what the build hosts install", {"deploy/manifest.json": '{"a": {\n"version": "8.0",\n"type": "zip",\n"url": "https://h/a.zip"}}\n{"artifact": "b", "version": "1.20"}'}, [],
           ['"version": "8.0",', '"url": "https://h/a.zip"}}', '{"artifact": "b", "version": "1.20"}'])
    expect("an encoding nothing here reads", {"Dockerfile": wide}, [], ["a binary file, sha256 " + hashlib.sha256(wide).hexdigest()[:16]])


def self_test_archives(check):
    def zipped(**files):
        out = io.BytesIO()
        with zipfile.ZipFile(out, "w") as archive:
            for name, body in files.items():
                archive.writestr("lib/" + name.replace("_", "."), body)
        return out.getvalue()
    old, new = FakeTree({"t.zip": zipped(a_jar=b"1", b_txt=b"1", c_so=b"1")}), FakeTree({"t.zip": zipped(a_jar=b"1", b_txt=b"2", c_so=b"2", d_dll=b"1")})
    check("the libraries in a zip", list(net(new, old, {}, Reading())), ["t.zip: lib/c.so in it, sha256 " + hashlib.sha256(b"2").hexdigest()[:16],
                                                                        "t.zip: lib/d.dll in it, sha256 " + hashlib.sha256(b"1").hexdigest()[:16]])


def self_test_quiet(check):
    """What is no version, one per line. Beside it, on the same line and on the next, a dependency has to survive."""
    flow, pom, evil = ".github/workflows/a.yml", "pom.xml", "x get evil==1.0"
    for whole, path, lines in (
            (True, flow, "# 1.2\nname: x 1.2\n- name: a 1.2, b"), (True, "Dockerfile", "  # x 1.2"), (True, "gradle.properties", "# 1.2\nversion=1.2"), (True, "build.gradle", "// 1.2\nversion '2.0'\nversion = \"1.2\""),
            (True, "pubspec.yaml", "  sdk: \">=3.5.0 <4.0.0\"\nversion: 1.0.0+1"), (True, "pyproject.toml", "testpaths = [\"a-1.0\"]"),
            (False, pom, "<!-- 1.2 -->\n<?xml version='1.0'?>\n<project xmlns=\"http://m.org/POM/4.0.0\" xsi:schemaLocation=\"http://m.org/4.0.0 http://m.org/maven-4.0.0.xsd\">\n<modelVersion>4.0.0</modelVersion>\n"
             "<description>HTTP/1.1</description>\n<source>1.8</source>\n<maven.compiler.release>1.8</maven.compiler.release>\n<java.version>[1.8,)</java.version>\n<cn1.version>7.0.1</cn1.version>\n<version>8.0-SNAPSHOT</version>"),
            (False, "build.gradle", "/* 1.2 */\nsourceCompatibility = 1.8\ncompileSdkVersion 34\nid 'com.codenameone' version '7.0'\ny 'com.codenameone:core:$v'\nurl 'https://repo1.maven.org/maven2'"),
            (False, "package.json", "\"$schema\": \"https://h/2.1/x.json\"\n\"description\": \"HTTP/1.1\""), (False, "codenameone_settings.properties", "codename1.arg.java.version=17"),
            (False, "pyproject.toml", "description = \"HTTP/1.1\"\nrequires-python = \">=3.9\""), (False, "Dockerfile", "RUN ping 127.0.0.1\nRUN x ghcr.io/codenameone/a:1.2\nRUN x 0.0.0.0:80\nRUN x https://pypi.org/simple"),
            (False, flow, "runs-on: ubuntu-24.04\njava-version: '17.0'\npython-version: ['3.9', '3.12']\nif: matrix.java-version == 8\npath: codenameone-core-1.0-SNAPSHOT.jar")):
        for line in lines.split("\n"):
            def named(text):
                return [said.partition(": ")[2] for said in net(FakeTree({path: text}), None, {}, Reading())]
            check("quiet in %s: %s" % (path, line), named(line), [])
            check("the line after, in %s: %s" % (path, line), named(line + "\n" + evil), [evil])
            if not whole:
                check("beside, in %s: %s" % (path, line), len(named(line + " " + evil)), 1)
    own = "[project]\nversion = \"1.2\"\ndescription = \"x\"\n[a]\nversion = \"1.3\"\n"
    check("a module's own version", list(net(FakeTree({"pyproject.toml": own}), None, {}, Reading())), ["pyproject.toml: version = \"1.3\""])
    docker, before = FakeTree({"Dockerfile": "RUN a-1.2\nRUN b-1.3\nRUN a-1.2\n"}), FakeTree({"old/Dockerfile": "RUN b-1.3\n  RUN a-1.2"})
    check("only what is new, through a rename", list(net(docker, before, {"Dockerfile": "old/Dockerfile"}, Reading())), ["Dockerfile: RUN a-1.2"])
    def new(path, had, now):
        return [said.partition(": ")[2] for said in net(FakeTree({path: now}), FakeTree({path: had}), {}, Reading())]
    table = "[dependencies.%s]\nfeatures = []\nversion = \"1.0\"\n"
    check("a version under another name", new("Cargo.toml", table % "a", table % "b"), ["version = \"1.0\""])
    check("tables in another order", new("Cargo.toml", table % "a" + table % "b", table % "b" + table % "a"), [])
    check("a hosted package under another name", new("pubspec.yaml", "dependencies:\n  a:\n    version: ^1.0\n", "dependencies:\n  b:\n    version: ^1.0\n"), ["b:", "version: ^1.0"])
    flow = ".github/workflows/a.yml"
    for path, had, now, want in (
            ("Dockerfile", "FROM \\\n  alpine", "FROM \\\n  evil", ["FROM \\ evil"]),
            ("Dockerfile", "FROM \\\n  --platform=x \\\n  alpine", "FROM \\\n  --platform=x \\\n  evil", ["FROM \\ --platform=x \\ evil"]),
            ("Dockerfile", "RUN a \\\n  b", "RUN a \\\n  c", []),
            (flow, "- uses: >-\n    c/d@main", "- uses: >-\n    evil/d@main", ["- uses: >- evil/d@main"]),
            (flow, "- uses:\n    c/d@main", "- uses:\n    # x\n\n    evil/d@other", ["- uses: evil/d@other"]),
            (flow, "- run: |\n    a", "- run: |\n    b", []), (flow, "env:\n  image: # x\n    a", "env:\n  image: # x\n    b", ["image: # x b"]),
            ("build.gradle", "implementation(\n  'a:b:1.0')", "implementation(\n  'a:c')", ["implementation( 'a:c')"]),
            ("build.gradle", "implementation('a:b:1.0',\n  'a:c')", "implementation('a:b:1.0',\n  'a:d')", ["implementation('a:b:1.0', 'a:d')"]),
            ("build.gradle", "foo(\n  'a:c')", "implementation(\n  'a:c')", ["implementation( 'a:c')"]),
            ("build.gradle", "implementation(\n  'a:c')", "x()\nimplementation(\n  'a:c')", [])):
        check("a name on the next line, in %s: %s" % (path, now), new(path, had, now), want)
    for path, line, want in (("requirements.txt", "a==1.0#x", True), (flow, "- uses: a/b@v4#x", True)):
        out = read_all(FakeTree({path: line}))
        check("a # with no space before it: " + line, (sorted(out.deps), new(path, "", line)), ([], [line]))
    try:
        resolve("${a}", {"a": "${a}" * 20})
        said = "resolved"
    except CheckFailed:
        said = "refused"
    check("a property that names itself", said, "refused")
    old = "2020-01-01"
    for version, releases, want in (("1.8.0", ["1.8.0", "1.9.0c1"], None), ("1.8.0c1", ["1.8.0c1", "1.8.0"], "1.8.0"), ("1.8.0c1", ["1.8.0c1", "1.8.0rc2"], "1.8.0rc2"), ("1.8.0b1", ["1.8.0b1", "1.8.0c1"], "1.8.0c1"), ("1.0-c1", ["1.0-c1", "1.0-cr1"], None)):
        got = newer(version, [(one, old) for one in releases], datetime.date(2026, 1, 1), "PyPI")
        check("newer than %s in %s" % (version, releases), (got[0] and got[0][0], got[2]), (want, None))
    check("written out", visible("\x1b\u200b\U000e0001b\n"), "\\x1b\\u200b\\U000e0001b\n")
    started = time.perf_counter()
    for path, line in (("docker-compose.yml", "a" * 200000), ("Dockerfile", "ab/" * 60000), ("a.js", "https://a" * 40000), ("a.js", "https://a/b-" + "a-" * 90000), ("Cargo.toml", "[a]\n" + "version = '1.0'\n" * 30000),
                       ("pubspec.yaml", "/" * 100000), ("Dockerfile", "a@" * 60000)):
        new(path, "", line)
    check("a long line, and a long block", time.perf_counter() - started < 60, True)
    for had, now, want in (("[a]\nname = 'x'\nversion = '1.0'\n", "[a]\nname = 'y'\nversion = '1.0'\n", 1), ("a:\n  b: 1\n  version: 1.0\n", "z: 1\na:\n  b: 1\n  version: 1.0\n", 0),
                           ("a:\n  version: 1.0\n", "a:\n  version: 1.0\nb:\n  version: 1.0\n", 1)):
        check("the block of a version: " + now, len([x for x in new("Cargo.toml" if "[" in now else "pubspec.yaml", had, now) if "version" in x]), want)
    check("a line under another setting", new("setup.py", "import a\nversion = '1.0'\n", "import b\nversion = '1.0'\n"), [])
    for path in ("src/main/A.kt", "build.gradle.kts", "a.groovy"):
        check("a spread in " + path, len(new(path, "", '  *arrayOf("com.x:y:$v"),')), 1)
        check("a comment in " + path, new(path, "", '/** a\n * "com.x:y:$v"\n */'), [])
    for path, want in (("a/src/main/java/A.java", True), ("a/src/test/java/A.java", False), ("maven/integration-tests/a.sh", False), ("tools/tests/a.py", False), ("tools/test_a.py", False), ("tools/latest/a.py", True)):
        check("a source: " + path, bool(SOURCE.search(path)), want)
    check("a long line", ["1.2" in line and len(line) < 200 for line in net(FakeTree({"Dockerfile": "RUN a-1.2" + " x" * 400}), None, {}, Reading())], [True])


def self_test_versions(check):
    day = datetime.date(2026, 12, 27)
    out = [("1.17.2", "2023-12-29T00:00:00Z"), ("1.23.2", "2026-08-20"), ("1.24.0", "2026-12-20"), ("2.0-rc1", "2026-01-01"), ("2.0.0-M3", "2026-01-01"), ("20030203", "2003-02-03"), ("1.23.2.b", "2026-01-01")]
    guava = [("33.0.0-jre", "2023-12-18"), ("33.7.0-jre", "2026-08-01"), ("33.8.0-android", "2026-10-01"), ("33.8.0-jre", "2026-10-01")]
    calendar = [("0.9.0", "2021-04-01"), ("2021.4.0", "2021-04-02"), ("2026.2.0", "2026-02-01")]
    spring = [("4.5.10.RELEASE", "2025-01-01"), ("4.5.10.Foo", "2025-02-01"), ("4.5.10.Bar", "2024-01-01")]
    for early in ("2.10.0.pr1", "3.0-early-access", "3.0-experimental", "3.0.test2"):
        check("numbers(%s)" % early, numbers(early), None)
    check("numbers(1.0-print)", numbers("1.0-print"), (1,))
    for version, releases, want in (  # the newer one, one with no date, one nobody can order
            ("1.17.2", out, ("1.23.2", None, None)), ("1.23.2", out, (None, None, None)), ("1.24.0-beta1", out, ("2.0-rc1", None, None)), ("1.23.2-rc1", out, ("1.23.2", None, None)),
            ("1.0-hadoop2", [("1.0-hadoop2", "2020-01-02"), ("1.0-hadoop3", "2020-01-02"), ("1.0-hadoop4", "2020-01-01")], (None, None, None)), ("1.0-hadoop2", [("1.0-hadoop2", None), ("1.0-hadoop3", "2020-01-01")], ("1.0-hadoop3", None, None)),
            ("1.0-RC1", [("1.0-RC1", "2020-01-01"), ("1.0.Final", "2020-01-01")], ("1.0.Final", None, None)), ("1.0.post1", [("1.0.post1", "2020-01-01"), ("1.0.post2", "2020-01-01")], ("1.0.post2", None, None)),
            ("1.0.SP1", [("1.0.SP1", "2020-01-01"), ("1.0.SP2", "2020-01-01")], ("1.0.SP2", None, None)),
            ("1.0-hadoop2", [("1.0-hadoop2", "2020-01-02"), ("1.0-hadoop3", "2020-01-03")], ("1.0-hadoop3", None, None)),
            ("33.0.0-jre", guava, ("33.8.0-jre", None, None)), ("33.0.0-android", guava, ("33.8.0-android", None, None)), ("33.7.0-jre", guava[:3], ("33.8.0-android", None, None)),
            ("2.9.0", [("2.9.0.post0", "2026-01-01")], ("2.9.0.post0", None, None)), ("1!2.0", [("1!3.0", "2026-01-01"), ("9.0", "2026-01-01")], ("1!3.0", None, None)),
            ("0.9.0", calendar, ("2026.2.0", None, None)), ("2021.4.0", calendar, ("2026.2.0", None, None)), ("1.23.2", out + [("3", None)], (None, "3", None)),
            ("0.9.0", calendar + [("0.9.1", "2024-03-01")], ("2026.2.0", None, None)), ("0.9.1", calendar + [("0.9.1", "2026-03-01")], ("2026.2.0", None, None)),
            ("2026.2.0", calendar + [("0.9.1", "2026-03-01")], (None, None, None)), ("2021.4.0", calendar + [("0.10.0", "2026-03-01")], ("2026.2.0", None, "0.10.0")),
            ("0.9.0", [("0.9.0", "2021-04-01")] + calendar[1:] + [("0.10.0", "2026-03-01")], ("0.10.0", None, "2026.2.0")),
            ("5.2.24.RELEASE", [("5.2.25.RELEASE", "2023-01-01"), ("6.2.1", "2025-01-01")], ("6.2.1", None, None)), ("3.0.0-M1", [("3.0.0-M%d" % n, "2024-01-01") for n in (2, 9, 10)], ("3.0.0-M10", None, None)), ("1.0-1", [("1.0-9", "2024-01-01"), ("1.0-10", "2024-01-01")], ("1.0-10", None, None)),
            ("1.0.0-rc.1", [("1.0.0-rc.11", None), ("1.0.0-rc.9", "2024-01-01"), ("1.0.0-rc.10", "2024-01-01")], ("1.0.0-rc.10", None, None)),
            ("42.2.5.jre7", [("42.2.29.jre7", "2024-01-01"), ("42.7.1", "2024-01-02")], ("42.7.1", None, None)),
            ("20030203.000550", [("20030203.000550", "2005-01-01"), ("20040616", "2005-02-01"), ("1.4", "2008-01-01"), ("2.21.0", "2026-01-01")], ("2.21.0", None, None)), ("20220924", [("20220924", "2022-09-24"), ("20250517", "2025-05-17")], ("20250517", None, None)),
            ("1.17.2", out + [("1.18", None)], ("1.23.2", None, None)), ("4.5.10.RELEASE", spring, (None, None, "4.5.10.Foo")), ("4.5.10.Foo", spring, (None, None, None))):
        check("newer(%s)" % version, tuple(one and one[0] for one in newer(version, releases, day)), want)
    for one, other, ecosystem, want in (
            ("4.5.10.SP1", "4.5.10.RELEASE", "Maven", 1), ("1.0-2", "1.0", "Maven", 1), ("1.0.Final", "1.0.0", "Maven", 0), ("1.0-jre", "1.0-android", "Maven", 0), ("1.0-foo", "1.0-bar", "Maven", None),
            ("1.0-foo", "1.0", "Maven", None), ("1.0.0-foo", "1.0.0", "npm", -1), ("1.0.0+2", "1.0.0+1", "npm", 0), ("1.0+2", "1.0+1", "PyPI", 1), ("1.0rc1", "1.0b2", "PyPI", 1),
            ("1.0.dev1", "1.0a1", "PyPI", None), ("1!1.0", "2.0", "PyPI", 1), ("1.10", "1.9", "Maven", 1)):
        check("order(%s, %s)" % (one, other), (order(one, other, ecosystem), order(other, one, ecosystem)), (want, want and -want))
    fixed = {"ranges": [{"type": "ECOSYSTEM", "events": [{"introduced": "4.0.0"}, {"fixed": "4.1.3"}]}]}
    last = {"ranges": [{"type": "ECOSYSTEM", "events": [{"introduced": "0"}, {"last_affected": "2.1.0"}]}]}

    def span(*events):
        return {"ranges": [{"type": "ECOSYSTEM", "events": list(events)}]}
    mixed = span({"introduced": "0"}, {"introduced": "5.0.0"}, {"fixed": "3.0.0"}, {"fixed": "7.0.0"})
    ended = {"ranges": [{"type": "ECOSYSTEM", "events": [{"introduced": "2.26.11"}]}], "database_specific": {"last_known_affected_version_range": "< 3.0.0"}}
    for version, affected, want in (("2", ended, True), ("3.0.0", ended, False), ("4.1.2", fixed, True), ("4.1.3", fixed, False), ("4", fixed, False), ("4.0", fixed, True), ("3", fixed, False),
                                    ("2.1.0", last, True), ("2", last, True), ("3", last, False), ("2.1.1", last, False), ("1", last, True), ("5", {}, True), ("5", {"versions": ["v5"]}, True),
                                    ("1", {"versions": ["1.0.0"]}, True), ("2", {"versions": ["1.0.0"]}, False), ("2.3", span({"introduced": "0"}, {"last_affected": "2.3"}), True),
                                    ("2.3", dict(span({"introduced": "0"}), database_specific={"last_known_affected_version_range": "<= 2.3"}), True), ("2.4", dict(span({"introduced": "0"}), database_specific={"last_known_affected_version_range": "<= 2.3"}), False),
                                    ("1.0.0", mixed, True), ("4.0.0", mixed, False), ("6.0.0", mixed, True), ("7", mixed, False), ("4.0.0", span({"fixed": "3"}, {"introduced": "1"}), False)):
        check("action %s in %s" % (version, affected), in_range(version, affected), want)
    before, fixed = tags_of, {"ranges": [{"type": "ECOSYSTEM", "events": [{"introduced": "0"}, {"fixed": "3.1.1"}]}]}
    try:
        for version, tags, want in (("3.1", {"v3.1": "a", "v3.1.0": "a", "v3.1.1": "b"}, True), ("3.1", {"v3.1": "b", "v3.1.0": "a", "v3.1.1": "b"}, False), ("3", {"v3": "a", "v3.1.0": "a", "v3.1.1": "b"}, True),
                                    ("3", {"v3": "c", "v3.1.0": "a", "v3.2.0": "c"}, False), ("4", None, False), ("3.2", None, False), ("3.1.1", None, False)):
            globals()["tags_of"] = lambda action, *names: [(commit, "refs/tags/" + name) for name, commit in tags.items() if not names or "refs/tags/" + name in names]
            check("a tag that stayed, %s of %s" % (version, tags), affects("o/a", version, fixed), want)
    finally:
        globals()["tags_of"] = before


def self_test_run(check):
    """main() on a repository of its own, with the answers of the registries put in."""
    old = "2020-01-01T00:00:00Z"
    registry = {"org.jsoup:jsoup": ["1.17.2", "1.23.2"], "g:lib": ["1.0", "2.0"], "g:bad": ["5.0"], "transitive": ["1.0.0", "9.0.0"], "direct": ["1.0.0", "9.0.0"], "undated": ["1.0", "2.0?"],
                "twice": ["1.0.0"], "request": ["2.88.0!", "2.88.2!"], "half": ["1.0.0", "2.0.0!"], "g:odd": ["1.0", "1.0-foo?"], "com.codenameone:old": ["1.0", "2.0"]}
    advisories = {("g:bad", "5.0"): ["GHSA-bad"], ("org.gradle:gradle-core", "8.5"): ["GHSA-gradle"], ("twice", "1.0.0"): ["PYSEC-1", "GHSA-1", "PYSEC-3"]}
    aliases = {"PYSEC-1": ["GHSA-1"], "PYSEC-3": ["GHSA-3"], "GHSA-bad": ["CVE-2021-1"]}

    def fake_post(body, url=OSV, read=None):
        if url == OSV:
            return {"results": [{"vulns": [{"id": i} for i in advisories.get((q["package"]["name"], q["version"]), [])]} for q in body["queries"]]}
        if url == ACTION_ADVISORIES:
            ranges, packed = [{"type": "ECOSYSTEM", "events": [{"introduced": "0"}, {"fixed": "3.0.0"}]}], io.BytesIO()
            with zipfile.ZipFile(packed, "w") as files:
                files.writestr("1.json", json.dumps({"id": "GHSA-action", "affected": [{"package": {"name": "O/bad"}, "ranges": ranges}]}))
                files.writestr("2.json", json.dumps({"id": "GHSA-back", "withdrawn": old, "affected": [{"package": {"name": "o/good"}, "ranges": ranges}]}))
            return read(io.BytesIO(packed.getvalue()))
        if url.startswith(VULN):
            return {"aliases": aliases.get(url[len(VULN):], [])}
        if url == GRADLE_RELEASES:
            return [{"version": "8.5", "buildTime": "20200101000000+0000"}]
        name = urllib.parse.unquote(url.split("/packages/")[1])
        if name not in registry:
            missing = urllib.error.HTTPError(url, 404, "no", {}, io.BytesIO())
            missing.close()
            raise CheckFailed("404") from missing
        return {"versions": [{"versionKey": {"version": v.rstrip("?!")}, "publishedAt": None if v.endswith("?") else old, "isDeprecated": v.endswith("!")} for v in registry[name]]}

    def commit(files, module=""):
        for path, content in files.items():
            os.makedirs(os.path.dirname(path) or ".", exist_ok=True)
            if content is None:
                os.remove(path)
            else:
                with open(path, "w", encoding="utf-8") as handle:
                    handle.write(content)
        git("add", "-A")
        if module:
            git("update-index", "--add", "--cacheinfo", "160000,%s,lib/x" % module)
        git("-c", "user.name=t", "-c", "user.email=t@example.com", "-c", "commit.gpgsign=false", "commit", "-q", "--no-verify", "--allow-empty", "-m", "c")

    def judge(label, files, status, *lines, options=("--base", "HEAD~1", "--head", "HEAD"), without=(), disk=(), module=""):
        """Commits the files on the base, judges that commit, and goes back. disk: what is broken on the disk alone."""
        commit(files, module)
        for path in disk:
            with open(path, "w", encoding="utf-8") as handle:
                handle.write("broken")
        said = io.StringIO()
        with contextlib.redirect_stdout(said):
            try:
                got = main(list(options))
            except CheckFailed as failure:
                got = 2
                print(failure)
        check(label + ": exit status\n" + said.getvalue(), got, status)
        for line in lines + tuple(without):
            check("%s: says %s\n%s" % (label, line, said.getvalue()), line in said.getvalue(), line in lines)
        git("reset", "-q", "--hard", "HEAD~1")
        return said.getvalue()

    def pom(*deps):
        return "<project><dependencies>%s</dependencies></project>" % "".join(
            "<dependency><groupId>%s</groupId><artifactId>%s</artifactId><version>%s</version></dependency>" % tuple(d.split(":")) for d in deps)

    here, saved, real, ask_tags, at = os.getcwd(), dict(os.environ), globals()["post"], globals()["tagged"], globals()["stands_at"]
    try:
        with tempfile.TemporaryDirectory() as folder:
            for key in [k for k in os.environ if k.startswith("GIT_")]:
                del os.environ[key]  # a hook sets GIT_DIR, which would point at the real repository
            os.environ.update(GIT_CONFIG_GLOBAL=os.devnull, GIT_CONFIG_NOSYSTEM="1")
            globals()["post"] = fake_post
            globals()["stands_at"] = lambda action, version: set()  # nobody can be asked here
            globals()["tagged"] = lambda action, version: {"a" * 40} if (action, version) == ("o/good/sub", "4.0.0") else set()
            releases_of.cache_clear()
            os.chdir(folder)
            git("init", "-q")
            base, both, everything = pom("org.jsoup:jsoup:1.17.2") + "\n" * 30, "FROM a:1\nRUN x | y-1.2\n", ("--all",)
            commit({"pom.xml": base, "Dockerfile": "FROM a:1\nRUN x\n", "Cargo.lock": "version = \"1.0\"\n"})
            judge("nothing new", {"pom.xml": base + "<!-- -->", "Dockerfile": "FROM a:1\nRUN y\n"}, 0, "0 new dependencies checked, 0 not checked")
            judge("renamed", {"pom.xml": None, "moved/pom.xml": base}, 0, "0 new dependencies")
            judge("the same version in another manifest", {"b/pom.xml": pom("org.jsoup:jsoup:1.17.2")}, 1, "1.23.2 is out", "added in b/pom.xml", "accept  OLD org.jsoup:jsoup@1.17.2")
            judge("current", {"b/pom.xml": pom("org.jsoup:jsoup:1.23.2")}, 0, "1 new dependency checked")
            judge("no such version", {"b/pom.xml": pom("org.jsoup:jsoup:1.99.0")}, 1, "NOT CHECKED  b/pom.xml: Maven org.jsoup:jsoup 1.99.0, there is no such version")
            judge("no such package", {"b/pom.xml": pom("org.no:no:1.0")}, 1, "its registry has no such package")
            judge("our own", {"b/pom.xml": pom("com.codenameone:old:1.0")}, 0, "1 new dependency checked")
            judge("an advisory", {"b/pom.xml": pom("g:bad:5.0")}, 1, "GHSA-bad", "1 affected")
            judge("the wrapper's Gradle", {"gradle-wrapper.properties": "distributionUrl=https\\://services.gradle.org/distributions/gradle-8.5-bin.zip\n"}, 1, "GHSA-gradle")
            judge("actions, in other letters too", {".github/workflows/a.yml": "- uses: O/Bad/sub@v2\n- uses: o/good@v1\n- uses: o/bad@v3\n"}, 1,
                  "GitHub Actions O/Bad/sub 2: 1 published", "o/good@1", without=["Actions o/good", "Actions o/bad"])
            pinned = "- uses: o/good/sub@%s # v%s\n"
            judge("a commit that is its tag", {".github/workflows/a.yml": pinned % ("a" * 40, "4.0.0")}, 0)
            judge("a commit that is not its tag", {".github/workflows/a.yml": pinned % ("b" * 40, "4.0.0")}, 1, "GitHub Actions o/good/sub 4.0.0, %s is not the commit of that tag" % ("b" * 40))
            commit({".github/workflows/a.yml": pinned % ("c" * 40, "4.0.0")})
            judge("one that was here", {".github/workflows/a.yml": "x: y\n" + pinned % ("c" * 40, "4.0.0")}, 0)
            judge("another commit beside the same version", {".github/workflows/a.yml": pinned % ("b" * 40, "4.0.0")}, 1, "is not the commit of that tag")
            git("reset", "-q", "--hard", "HEAD~1")
            coordinate = "s = \"g:lib:%s\";\n"
            judge("a coordinate in a source", {"src/main/A.java": coordinate % "1.0", "src/test/A.java": coordinate % "0.1", "src/main/B.java": "int x;\n"}, 1, "Maven g:lib 1.0: 2.0 is out", without=["g:lib 0.1"])
            judge("a coordinate in a source, as it is on the disk", {"src/main/A.java": coordinate % "2.0"}, 0, "1 new dependency checked", options=["--base", "HEAD~1"])
            for letters in ("latest.release", "LATEST", "r09"):
                judge("a source with only the version " + letters, {"src/main/A.java": "s = \"com.x:y:%s\";\n" % letters}, 1, "NOT CHECKED  src/main/A.java")
            git("config", "color.ui", "always")
            judge("with colours", {"src/main/A.java": coordinate % "1.0"}, 1, "Maven g:lib 1.0: 2.0 is out")
            git("config", "--unset", "color.ui")
            commit({"v1/package-lock.json": '{"dependencies":{}}'})
            judge("another package in an old lock file", {"v1/package-lock.json": '{"dependencies":{"evil":{"version":"6.6.6"}}}'}, 1, "NOT CHECKED  v1/package-lock.json: a lock file of version 1")
            git("reset", "-q", "--hard", "HEAD~1")
            judge("a line a terminal obeys", {"Dockerfile": "FROM a:1\x1b[2J\n"}, 1, "NOT CHECKED  Dockerfile: FROM a:1\\x1b[2J", without=["\x1b"])
            judge("a deprecated library", {"package.json": '{"dependencies":{"request":"2.88.2"}}'}, 1, "NOT CHECKED  package.json: npm request 2.88.2, its publisher has deprecated it")
            judge("a deprecated release is no advice", {"package.json": '{"dependencies":{"half":"1.0.0"}}'}, 0)
            judge("the same numbers", {"b/pom.xml": pom("g:odd:1.0")}, 1, "Maven g:odd 1.0, nothing here knows whether 1.0-foo")
            judge("a newer release with no date", {"requirements.txt": "undated==1.0.0\n"}, 1, "NOT CHECKED  requirements.txt: PyPI undated 1.0.0, 2.0 is newer")
            lock = '{"packages":{"":{"dependencies":{"direct":"^1.0.0"}},"node_modules/direct":{"version":"1.0.0"},"node_modules/transitive":{"version":"1.0.0"}}}'
            judge("a lock file: only what is written here has to be current", {"package.json": '{"dependencies":{"direct":"^1.0.0"}}', "package-lock.json": lock}, 1, "npm direct 1.0.0: 9.0.0", without=["npm transitive"])
            judge("a lock file alone", {"package-lock.json": lock}, 1, "npm direct", "npm transitive")
            judge("more gaps than --all prints", {"Dockerfile": "".join("FROM a:%d.0\n" % i for i in range(60))}, 1, "FROM a:59.0", without=["more"])
            wrong = {"b/pom.xml": pom("g:bad:5.0", "g:lib:1.0"), "Dockerfile": both, "requirements.txt": "twice==1.0.0\n", "Cargo.lock": "version = \"2.0\"\nversion = \"3.0\"\n"}
            said = judge("everything wrong", wrong, 1, "NOT CHECKED  Dockerfile: RUN x | y-1.2", ", 2 packages added or changed", "PyPI twice 1.0.0: 2 published", without=["PYSEC-1"])
            told = [line.split("accept  ")[1].replace("<reason>", "why") for line in said.split("\n") if "    accept  " in line]
            told += ["UNREAD %s | why | twice" % line.split("  ", 1)[1] for line in said.split("\n") if line.startswith("NOT CHECKED  ")]
            taken = dict(wrong, **{ACCEPTED: "# c\n" + "\n".join(told) + "\n"})
            judge("everything accepted as it was printed", taken, 0, "ACCEPTED     Dockerfile: RUN x | y-1.2", without=["NOT CHECKED"])
            judge("--all accepts it too", taken, 0, "NOT CHECKED  Dockerfile: FROM a:1", without=["is about nothing"], options=everything)
            judge("accepted under its other name", dict(wrong, **{ACCEPTED: taken[ACCEPTED].replace("GHSA-1 ", "PYSEC-1 ")}), 0)
            commit(taken)
            judge("accepted for what was here before", {"b/x": ""}, 0, "0 new dependencies checked, 0 not checked")
            judge("another version of what is accepted", {"Cargo.lock": "version = \"4.0\"\n", "Dockerfile": both.replace("1.2", "1.3")}, 1, "NOT CHECKED  Dockerfile: RUN x | y-1.3", "NOT CHECKED  Cargo.lock", "is about nothing in the tree")
            judge("the disk is not what is asked about", {}, 0, disk=[ACCEPTED, "b/pom.xml"])
            judge("the disk", {}, 2, disk=["b/pom.xml"], options=["--base", "HEAD~1"])
            git("reset", "-q", "--hard", "HEAD~1")
            for line in ("UNREAD Dockerfile: RUN x | z-1.2 | read", "GHSA-bad g:lib no", "OLD org.jsoup:jsoup@1.1 no"):
                judge("accepted for nothing: " + line, {ACCEPTED: line + "\n"}, 1, ACCEPTED + ":1 is about nothing in the tree", "the accepted file is not right")
            judge("accepted, then judged by a registry", {ACCEPTED: "UNREAD pom.xml: Maven org.jsoup:jsoup 1.17.2, its publisher has deprecated it | why\n"}, 0)
            judge("the words of the output are no reason", {ACCEPTED: "OLD g:lib@1.0 <reason>\n"}, 2)
            judge("a version in many files", {"%d/pom.xml" % i: pom("g:lib:1.0") for i in range(6)}, 1, "added in 0/pom.xml, 1/pom.xml, 2/pom.xml, 3/pom.xml and 2 more")
            for line in ("GHSA-bad g:bad", "UNREAD Dockerfile reason", "UNREAD Dockerfile: image b:2 reason", "UNREAD: image b:2 | reason", "old g:lib@1.0 reason", "OLD g:lib reason"):
                judge("not in the form: " + line, {ACCEPTED: line + "\n"}, 2)
            judge("--all counts, and knows what applies", {"Dockerfile": "".join("FROM a:%d.0\n" % i for i in range(60)), "b/pom.xml": pom("g:bad:5.0"), ACCEPTED: "GHSA-bad g:bad why\nGHSA-gone g:bad why\nUNREAD Dockerfile: FROM a:0.0 | why\n",
                                                         ".github/workflows/a.yml": "- uses: o/good/sub@%s # v4.0.0\n" % ("b" * 40)}, 1, "bbb is not the commit of that tag",
                  "NOT CHECKED  and 21 more", ACCEPTED + ":2 is an advisory that applies to nothing", options=everything, without=[ACCEPTED + ":1", "is out"])
            for options in (("--base", "HEAD~1", "--head", "HEAD"), ("--base", "HEAD~1")):
                judge("a submodule", {}, 1, "NOT CHECKED  lib/x: the submodule at commit %s" % ("a" * 12), options=options, module="a" * 40)
                os.symlink("list", "requirements.txt")
                judge("a link", {"list": "evil\n"}, 1, "NOT CHECKED  requirements.txt: a symbolic link, to what blob ", options=options)
            commit({}, "a" * 40)
            judge("a submodule that is moved", {}, 1, "NOT CHECKED  lib/x: the submodule at commit %s" % ("b" * 12), module="b" * 40)
            commit({"requirements.txt": "x\n", "list.txt": "x\n"})
            os.remove("requirements.txt")
            os.symlink("list.txt", "requirements.txt")
            tree = Tree(None)
            check("a link that is not staged", (set(tree.links), tree.links == Tree(git("stash", "create").decode().strip()).links, "requirements.txt" in tree.paths), ({"requirements.txt"}, True, False))
            os.remove("requirements.txt")
            os.makedirs("lib/x", exist_ok=True)
            git("-C", "lib/x", "init", "-q")
            git("-C", "lib/x", "-c", "user.name=t", "-c", "user.email=t@example.com", "-c", "commit.gpgsign=false", "commit", "-q", "--allow-empty", "-m", "c")
            check("a submodule that is not staged", Tree(None).modules, {"lib/x": git("-C", "lib/x", "rev-parse", "HEAD").decode().strip()})
            shutil.rmtree("lib/x/.git")
            judge("a submodule that stays", {}, 0, module="a" * 40)
            commit({"b/pom.xml": "<project>", "c/pom.xml": "<?xml version='1.0' encoding='nope'?><project/>"})
            judge("a broken manifest", {}, 2, "not well-formed", options=everything)
            judge("a broken manifest repaired", {"b/pom.xml": pom("g:lib:2.0"), "c/pom.xml": "<project/>"}, 0, "1 new dependency")
    finally:
        os.chdir(here)
        globals()["post"], globals()["tagged"], globals()["stands_at"] = real, ask_tags, at
        releases_of.cache_clear()
        os.environ.clear()
        os.environ.update(saved)


def self_test():
    failures = []

    def check(label, got, want):
        if got != want:
            failures.append("%s: got %r, want %r" % (label, got, want))

    def expect(label, files, want, named):
        tree = FakeTree(files)
        out = read_all(tree)
        check(label, sorted({" ".join(item) for item, _ in out.deps}), sorted(want))
        check(label + ", not checked", sorted({" ".join(line.partition(": ")[2].split()) for line in out.notes + list(net(tree, None, {}, out))}), sorted(set(named)))

    self_test_poms(expect)
    self_test_forms(expect)
    self_test_archives(check)
    self_test_quiet(check)
    self_test_versions(check)
    self_test_run(check)
    for files in ({"pom.xml": "<project>"}, {"package.json": "[]"}, {"package.json": '{"dependencies":["a"]}'}):
        try:
            read_all(FakeTree(files))
            failures.append("%s was read as clean" % files)
        except CheckFailed:
            check("%s in the base" % files, read_all(FakeTree(files, True)).deps, set())
    asked, real, wait = [], globals()["git"], time.sleep

    def flaky(*args, **options):
        asked.append(args)
        if len(asked) < 3:
            raise CheckFailed("no network")
        return b"abc\trefs/tags/v1.0.0\nevil\trefs/heads/refs/tags/v1.0.0\n"
    try:
        globals()["git"], time.sleep = flaky, lambda seconds: None
        tags_of.cache_clear()
        check("tags after two failures, asked once more for none", (tagged("o/a", "1.0.0"), tagged("o/a", "1.0.0"), len(asked)), ({"abc"}, {"abc"}, 3))
    finally:
        globals()["git"], time.sleep = real, wait
        tags_of.cache_clear()
    print("self-test failed\n" + "\n".join(failures) if failures else "dependency advisories: self-test passed")
    return 1 if failures else 0


def some(paths):
    return ", ".join(paths[:4]) + (" and %d more" % (len(paths) - 4) if len(paths) > 4 else "")


def visible(text):
    """Every character that a terminal would obey written out: the text is of whoever wrote the change."""
    return "".join(c if c.isprintable() or c == "\n" else "\\x%02x" % ord(c) if ord(c) < 256 else "\\u%04x" % ord(c) if ord(c) < 0x10000 else "\\U%08x" % ord(c) for c in text)


def one_line(line):
    return visible(" ".join(line.split()))


def say(text, end="\n"):
    print(visible(text), end=end)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("--base", default="origin/master", help="judge what is new since the merge base with this revision")
    parser.add_argument("--head", help="read this revision; without it the tracked files of the working tree are read, committed or not")
    parser.add_argument("--all", action="store_true", help="every dependency, not only what the change adds")
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args(argv)
    if args.self_test:
        return self_test()
    os.chdir(git("rev-parse", "--show-toplevel").decode().strip())
    tree, former, moved = Tree(args.head), None, {}
    whole = read_all(tree)
    now, lines = whole.deps, whole.notes
    if not args.all:
        base = git("merge-base", args.base, args.head or "HEAD").decode().strip()
        former = Tree(base, True)
        before = read_all(former)
        span = [base] + ([args.head] if args.head else [])
        names = git("diff", "-M", "-l0", "--diff-filter=R", "--name-status", "-z", *span).decode("utf-8", "surrogateescape").split("\0")
        moved = dict(zip(names[2::3], names[1::3]))
        # Per manifest: a version some benchmark already has is new in the code that ships.
        now = {(item, path) for item, path in now if not {(item, path), (item, moved.get(path, path))} & before.deps}

        def new(line):
            path, _, what = line.partition(": ")
            return not {line, "%s: %s" % (moved.get(path, path), what)} & set(before.notes)
        lines = [line for line in lines if new(line)]
    known = set() if args.all else before.pins
    for action, version, commit, path in sorted(whole.pins):
        if not {(action, version, commit, path), (action, version, commit, moved.get(path, path))} & known and commit not in tagged(action, version):
            lines.append("%s: %s %s %s, %s is not the commit of that tag" % (path, ACTIONS, action, version, commit))
    lines = lines + list(net(tree, former, moved, whole))
    entries, where = accepted(args.head), {}
    allowed = {entry[1:] for entry in entries if entry[1] != "UNREAD"}
    for item, path in sorted(now):
        where.setdefault(item, []).append(path)
    stale = {}
    if not args.all:
        stale, unknown = outdated([item for item in where if chosen(tree, where[item])], allowed)
        lines += ["%s: %s %s %s, %s" % ((path,) + item + (why,)) for item, why in unknown.items() for path in where[item]]
    lines = sorted({one_line(line) for line in lines})
    taken, wrong = matching(entries, lines, lambda: {one_line(line) for line in whole.notes + list(net(tree, None, {}, whole))}, whole.deps)
    blind = [line for line in lines if line not in taken]
    shown = blind[:40] if args.all else lines
    for line in shown:
        say("%s  %s" % ("ACCEPTED   " if line in taken else "NOT CHECKED", line))
    more = len(blind) - len([line for line in shown if line not in taken])
    if more:
        say("NOT CHECKED  and %d more" % more)
    answers = lookup([item for item in where if item.ecosystem != ACTIONS])
    answers.update(action_lookup([item for item in where if item.ecosystem == ACTIONS]))
    bad, told = [], set()
    for item, advisories in sorted(answers.items()):
        known = once(advisories)
        told |= {(name, item.name) for _, names in known for name in names}
        left = [one for one, names in known if not any((name, item.name) in allowed for name in names)]
        if left:
            bad.append((item, left))
    if args.all:  # everything was asked, so an advisory that applies to nothing is known
        wrong += ["%s:%d is an advisory that applies to nothing in the tree, so take it out: %s %s" % ((ACCEPTED,) + entry)
                  for entry in entries if entry[1] not in ("UNREAD", "OLD") and entry[1:] not in told and any(entry[2] == item.name for item in where)]
    say("\n".join(sorted(wrong, key=lambda line: int(re.search(r":(\d+) ", line).group(1)))), end="\n" if wrong else "")
    for item, advisories in bad:
        say("%s %s %s: %d published advisor%s" % (item + (len(advisories), "y" if len(advisories) == 1 else "ies")))
        say("    in      %s" % some(where[item]))
        say("    see     %s" % ", ".join("https://osv.dev/" + a for a in advisories))
        say("\n".join("    accept  %s %s <reason>" % (a, item.name) for a in advisories))
    for item, (version, date) in sorted(stale.items()):
        say("%s %s %s: %s is out since %s; added in %s" % (item + (version, date, some(where[item]))))
        say("    accept  OLD %s@%s <reason>" % (item.name, item.version))
    actions = ["%s@%s" % item[1:] for item in where if item.ecosystem == ACTIONS]
    if actions and not args.all:
        say("Asked for advisories only, not whether a newer one is out: %s" % ", ".join(actions))
    counts = "%d %s checked, %d not checked" % (len(where), ("" if args.all else "new ") + ("dependency" if len(where) == 1 else "dependencies"), len(blind))
    if bad or stale or blind and not args.all:
        say("\nUse the current version, one without advisories, written where this can read it."
              " An exception goes into %s with its reason." % ACCEPTED)
        say("dependency advisories: %s, %d affected%s" % (counts, len(bad), "" if args.all else
              ", %d not the current version, %d that could not be judged" % (len(stale), len(blind))))
        return 1
    say("dependency advisories: %s%s" % (counts, "; the accepted file is not right" if wrong else ", none of the checked affected"))
    return 1 if wrong else 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Exception as failure:  # an unexpected input is a check not made, never exit status 1
        print("dependency advisories: NOT CHECKED: %s: %s" % (type(failure).__name__, one_line(str(failure))), file=sys.stderr)
        sys.exit(2)
