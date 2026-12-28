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
the agent. A push behind a commit, a checkout or the like in the same command is
blocked: it is judged before that has run. Anything this hook cannot understand is allowed, not blocked: it is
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


HEREDOC = re.compile(r"<<-?[ \t]*(['\"]?)([A-Za-z_][A-Za-z0-9_]*)\1[^\n]*\n.*?\n[ \t]*\2[ \t]*(?=\n|$)", re.S)


def strip_heredocs(command):
    """Drop heredoc bodies: a script or commit message fed on stdin is data."""
    return HEREDOC.sub(lambda m: m.group(0).split("\n", 1)[0], command)


# A $ and a ` that the shell does not expand, as segments() hands them on.
LITERAL = {"$": "\x01", "`": "\x02"}


def literal(command):
    """The command with every $ and ` behind a backslash or in single quotes replaced: '$(git push)' runs nothing."""
    result, quote, k = [], "", 0
    while k < len(command):
        c = command[k]
        if c == "\\" and quote != "'":
            result.append(c + LITERAL.get(command[k + 1:k + 2], command[k + 1:k + 2]))
            k += 2
            continue
        if c in "'\"" and quote in ("", c):
            quote = "" if quote else c
        result.append(LITERAL.get(c, c) if quote == "'" else c)
        k += 1
    return "".join(result)


def as_written(word):
    return word.replace(LITERAL["$"], "$").replace(LITERAL["`"], "`")


def segments(command):
    """Split a shell command line into simple commands at ; && || | and newlines."""
    command = literal(strip_heredocs(command))
    try:
        lexer = shlex.shlex(command, posix=True, punctuation_chars=";&|\n")
        lexer.whitespace = " \t\r"  # a newline separates commands, as ; does
        lexer.whitespace_split = True
        # No comment handling: shlex would also cut `a#b` mid-word, hiding a
        # later `; git push`. A push named in a comment is checked, harmlessly.
        lexer.commenters = ""
        tokens = list(lexer)
    except ValueError:
        return None
    result, current = [], []
    for token in tokens:
        if token and set(token) <= set(";&|\n"):
            if current:
                result.append(current)
            current = []
        else:
            current.append(token)
    if current:
        result.append(current)
    return result


# Words that run the rest of the line as a command: `env git push`, `time git push`.
WRAPPERS = {"env", "command", "time", "sudo", "nice", "nohup", "exec", "xargs", "builtin"}
SHELLS = {"bash", "sh", "zsh", "dash"}
# git push options that take a separate value; the value is not the remote.
VALUED = {"-o", "--push-option", "--repo", "--receive-pack", "--exec"}
# `git [global options] push` or `gh pr create`, as words; `pre-push-gates.sh`
# or a commit message saying "push" is not one.
# Used only when the line cannot be tokenized (an unterminated quote).
RAW_PUSH = re.compile(r"(?<![\w./-])git(?:\s+-[-\w]+(?:[ =](?:\"[^\"]*\"|'[^']*'|[^\s;&|\"'-][^\s;&|]*))?)*\s+push(?![\w-])"
                      r"|(?<![\w./-])gh\s+pr\s+create(?![\w-])")
LOOSE_PUSH = re.compile(r"\bpush\b|\bgh\b[\s\S]*\bcreate\b")
# Shell keywords that may precede a command in a compound: `do git push`.
KEYWORDS = {"do", "then", "else", "elif", "while", "until", "!", "{", "time"}


# What makes a commit or moves a branch. This hook is asked before the command runs, so a push behind one of these
# in the same command would be judged by the commit from before it.
MOVERS = {"commit", "merge", "rebase", "pull", "cherry-pick", "revert", "am", "reset", "checkout", "switch", "update-ref", "symbolic-ref"}
BRANCH_MOVED = re.compile(r"-[a-zA-Z]*[fmMC][a-zA-Z]*|--(force|move|copy)")
MOVED = "\n"  # among the refs: one of these stands before the push. No ref has such a name


def repository(where):
    return git(where, "rev-parse", "--path-format=absolute", "--git-common-dir") or os.path.realpath(where)


def outer_too(split):
    """The one inside a $( ), and then the command around it as well: gh pr create --body $(cat file)."""
    for words in split:
        yield words
        if any(k and re.match(r"^(\$\(|`)+", w) for k, w in enumerate(words)):
            yield [w for w in words if not re.match(r"^(\$\(|`)+", w)]


def pushes(command, cwd, depth=0, moved=None):
    """Yield (directory, refs) for every `git push` (or `gh pr create`) in the line."""
    moved = [] if moved is None else moved  # the directories in which one of MOVERS ran

    def then(where, refs):
        return (refs or ["HEAD"]) + [MOVED] if moved and repository(where) in map(repository, moved) else refs
    split = segments(command)
    if split is None:
        if RAW_PUSH.search(strip_heredocs(command)):
            yield cwd, ["HEAD"]  # unparsable but looks like a push: check HEAD
        return
    for words in outer_too(split):
        for w in words:  # "said: $(git push)", quoted, is one word
            inner = re.search(r"(?s)\$\((.*\s.*)\)|`(.*\s.*)`", w)
            if inner and depth < 3:
                for found in pushes(inner.group(1) or inner.group(2), cwd, depth + 1, moved):
                    yield found
        words = [re.sub(r"^[A-Za-z_][A-Za-z0-9_]*=(?=\$\(|`)", "", words[0])] + words[1:] if words else words  # out=$(git push)
        if any("$(" in w or "`" in w for w in words):
            # a command substitution: judge the command inside it
            for k, w in enumerate(words):
                if k and re.match(r"^(\$\(|`)+", w):
                    words = words[k:]
                    break
        words = [w.replace("$(", "").strip("(){}`") for w in words]
        words = [w for w in words if w and w not in (")", "}")]
        changed = True
        while words and changed:
            changed = False
            while words and re.match(r"^[A-Za-z_][A-Za-z0-9_]*=", words[0]):
                words, changed = words[1:], True  # VAR=value prefixes
            if words and words[0] in KEYWORDS:
                words, changed = words[1:], True
            if words and os.path.basename(words[0]) in WRAPPERS:
                # The wrapper's own options may take values (`sudo -u bob`,
                # `nice -n 5`), so jump to the git it runs, if any.
                rest = words[1:]
                at = next((k for k, w in enumerate(rest) if os.path.basename(w) == "git"), None)
                words, changed = (rest[at:] if at is not None else rest), True
        if not words:
            continue
        name = os.path.basename(words[0])
        if name in SHELLS and "-c" in words[1:] and depth < 3:
            idx = words.index("-c")
            if idx + 1 < len(words):
                for found in pushes(as_written(words[idx + 1]), cwd, depth + 1, moved):
                    yield found
            continue
        if name == "gh" and words[1:3] == ["pr", "checkout"]:
            moved.append(cwd)
        if name == "gh" and words[1:3] == ["pr", "create"]:
            yield cwd, then(cwd, ["HEAD"])  # gh offers to push the current branch
            continue
        if name in ("cd", "pushd") and len(words) > 1:
            target = os.path.join(cwd, os.path.expanduser(words[1]))
            if os.path.isdir(target):
                cwd = target  # an unresolvable `cd "$DIR"` keeps the old directory
            continue
        if name != "git":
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
        args = words[i + 1:]
        if words[i:i + 1] and (words[i] in MOVERS or words[i] == "branch" and any(BRANCH_MOVED.fullmatch(a) for a in args)
                               or words[i] == "fetch" and any(":" in a and "://" not in a and "@" not in a for a in args)):
            moved.append(where)
        if i >= len(words) or words[i] != "push":
            continue
        args = words[i + 1:]
        positional, j = [], 0
        while j < len(args):
            if args[j] in VALUED:
                j += 2
                continue
            if not args[j].startswith("-"):
                positional.append(args[j])
            j += 1
        if any(a in ("--delete", "-d", "--dry-run", "-n", "--help", "-h") for a in args):
            continue
        if any(a in ("--all", "--mirror", "--branches") for a in args):
            yield where, then(where, None)  # every branch: require all local branch tips
            continue
        refspecs = positional[1:]  # the first is the remote
        if refspecs[:1] == ["tag"]:
            refspecs = ["refs/tags/" + t for t in refspecs[1:2]] + refspecs[2:]  # `push origin tag v1`
        yield where, then(where, refspecs or ["HEAD"])


def main():
    try:
        data = json.load(sys.stdin)
    except ValueError:
        return 0
    if data.get("tool_name") != "Bash":
        return 0
    command = (data.get("tool_input") or {}).get("command") or ""
    if not LOOSE_PUSH.search(strip_heredocs(command)):
        return 0  # cheap pre-filter; pushes() does the real parse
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
        if refs and MOVED in refs:
            if any(not ref.lstrip("+").startswith(":") for ref in refs if ref != MOVED):
                problems.append("this command commits or changes the branch before it pushes: push in a command of its own")
            continue
        if refs is None:
            refs = (git(where, "for-each-ref", "--format=%(refname)", "refs/heads") or "").split()
        checked = 0
        # HEAD is the fallback when no refspec names a local commit, and is
        # always checked when a refspec is a shell expansion (`origin $b`).
        expanded = any("$" in r or "`" in r for r in refs)
        candidates = list(refs) + ([] if "HEAD" in refs else ["HEAD"])
        for ref in candidates:
            if ref == "HEAD" and "HEAD" not in refs and checked and not expanded:
                break
            src = ref.lstrip("+").split(":", 1)[0]
            if not src:
                continue  # `:branch` deletes
            if src.startswith("refs/tags/") or git(where, "rev-parse", "-q", "--verify", "refs/tags/" + src):
                continue  # tags are cut from commits that were already gated
            sha = git(where, "rev-parse", "-q", "--verify", src + "^{commit}")
            if not sha:
                continue  # not a local revision; let git report it
            checked += 1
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
        "\nCommit, run `%s` (add --full when Java changed) until it prints \"Recorded ... as cleared to push\","
        " then push in a command of its own. See \"Before every push\" in CLAUDE.md.\n"
        % GATE)
    return 2


if __name__ == "__main__":
    sys.exit(main())
