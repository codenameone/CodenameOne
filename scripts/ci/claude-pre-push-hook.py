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
"""Claude Code PreToolUse hook: no agent `git push` without a local gate pass.

Wired in .claude/settings.json for the Bash tool. It reads the hook's JSON on
stdin, and when the command pushes from a Codename One checkout it requires
every commit being pushed to be recorded in <git common dir>/cn1-pre-push-gates,
which scripts/pre-push-gates.sh appends to after a clean pass over a clean
tree. A commit whose branch changes Java (CI's `pr` member) needs a --full pass.

Exit 0 allows the call; exit 2 blocks it and the message on stderr is shown to
the agent. Anything this hook cannot understand is allowed, not blocked: it is
a guard against forgetting the gate, and a hook that wedges every push would be
switched off. A human pushing from a terminal is not affected.
"""
import json
import os
import re
import shlex
import subprocess
import sys

STAMP = "cn1-pre-push-gates"
GATE = "scripts/pre-push-gates.sh"


def git(cwd, *args):
    result = subprocess.run(("git", "-C", cwd) + args, capture_output=True, text=True)
    return result.stdout.strip() if result.returncode == 0 else None


def segments(command):
    """Split a shell command line into simple commands at ; && || | and newlines."""
    try:
        lexer = shlex.shlex(command, posix=True, punctuation_chars=";&|\n")
        lexer.whitespace_split = True
        lexer.commenters = ""
        tokens = list(lexer)
    except ValueError:
        return None
    current = []
    for token in tokens:
        if token and set(token) <= set(";&|\n"):
            if current:
                yield current
            current = []
        else:
            current.append(token)
    if current:
        yield current


def pushes(command, cwd):
    """Yield (directory, refs) for every `git push` in the command line."""
    split = segments(command)
    if split is None:
        return
    for words in split:
        while words and re.match(r"^[A-Za-z_][A-Za-z0-9_]*=", words[0]):
            words = words[1:]  # VAR=value prefixes
        if words and words[0] in ("cd", "pushd") and len(words) > 1:
            cwd = os.path.join(cwd, os.path.expanduser(words[1]))
            continue
        if not words or os.path.basename(words[0]) != "git":
            continue
        i, where = 1, cwd
        while i < len(words) and words[i].startswith("-"):
            if words[i] == "-C" and i + 1 < len(words):
                where = os.path.join(where, os.path.expanduser(words[i + 1]))
                i += 2
            elif words[i] in ("-c", "--git-dir", "--work-tree") and i + 1 < len(words):
                i += 2
            else:
                i += 1
        if i >= len(words) or words[i] != "push":
            continue
        args = words[i + 1:]
        if any(a in ("--delete", "-d", "--dry-run", "-n", "--help", "-h") for a in args):
            continue
        if any(a in ("--all", "--mirror", "--branches") for a in args):
            yield where, None  # every branch: require all local branch tips
            continue
        positional = [a for a in args if not a.startswith("-")]
        refspecs = positional[1:]  # the first is the remote
        yield where, refspecs or ["HEAD"]


def main():
    try:
        data = json.load(sys.stdin)
    except ValueError:
        return 0
    if data.get("tool_name") != "Bash":
        return 0
    command = (data.get("tool_input") or {}).get("command") or ""
    if "push" not in command:
        return 0
    problems = []
    for where, refs in pushes(command, data.get("cwd") or os.getcwd()):
        top = git(where, "rev-parse", "--show-toplevel")
        if not top or not os.path.exists(os.path.join(top, GATE)):
            continue  # not a Codename One checkout (or one from before the gate)
        common = git(where, "rev-parse", "--path-format=absolute", "--git-common-dir")
        recorded = {}
        try:
            with open(os.path.join(common, STAMP), encoding="utf-8") as handle:
                for line in handle:
                    parts = line.split()
                    if len(parts) == 3:
                        prev = recorded.get(parts[0])
                        # a full pass anywhere in the file outranks a quick one
                        if prev is None or parts[1] == "full":
                            recorded[parts[0]] = (parts[1], parts[2])
        except OSError:
            pass
        if refs is None:
            refs = (git(where, "for-each-ref", "--format=%(refname)", "refs/heads") or "").split()
        for ref in refs:
            src = ref.lstrip("+").split(":", 1)[0]
            if not src:
                continue  # `:branch` deletes
            if src.startswith("refs/tags/") or git(where, "rev-parse", "-q", "--verify", "refs/tags/" + src):
                continue  # tags are cut from commits that were already gated
            sha = git(where, "rev-parse", "-q", "--verify", src + "^{commit}")
            if not sha:
                continue  # not a local revision; let git report it
            entry = recorded.get(sha)
            if entry is None and git(where, "merge-base", "--is-ancestor", sha, "origin/master") is not None:
                continue  # already on master: nothing of this branch's own to gate
            if entry is None:
                problems.append("%s (%s) has no passing %s run" % (src, sha[:10], GATE))
            elif entry[1] == "1" and entry[0] != "full":
                problems.append("%s (%s) changes Java and passed without --full" % (src, sha[:10]))
    if not problems:
        return 0
    sys.stderr.write(
        "Push blocked: CI is the final gate, not the QA.\n  - " + "\n  - ".join(problems) +
        "\nCommit, then run `%s` (add --full when Java changed) until it reports no FAILED line;"
        " a clean pass records HEAD and the push is allowed. See \"Before every push\" in CLAUDE.md.\n"
        % GATE)
    return 2


if __name__ == "__main__":
    sys.exit(main())
