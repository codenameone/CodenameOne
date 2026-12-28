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
"""Run the ``run:`` blocks of a GitHub workflow job on this machine.

The local pre-push gate (scripts/pre-push-gates.sh) used to be a set of
hand-copied commands, and every copy drifted from the workflow it imitated:
Vale was run without the issue-count rule, the copyright check without a base,
the guide lint without the final step that turns findings into a failure. So
nothing is copied any more. This script reads the workflow YAML and executes
the job's own step scripts, in order, with the job's env, a real GITHUB_ENV
(so a step that records a status feeds the step that judges it, exactly as on
the runner), and GITHUB_OUTPUT / GITHUB_STEP_SUMMARY files.

Steps are chosen BY NAME with --step. A name that no longer exists in the
workflow is an error, never a silent skip: renaming a CI step breaks the local
gate loudly instead of quietly dropping a check. ``uses:`` steps (setup
actions) are not run; the developer's machine supplies the tools, and
scripts/pre-push-gates.sh checks their versions against the workflow pins.

``${{ ... }}`` expressions are resolved for the few contexts a local pull
request run has (github.event_name, base/head SHAs, runner.temp, matrix
values given with --matrix); anything else resolves to an empty string and
fails the run, unless --allow-empty names it.

Stricter than the runner where the two differ: step ``if:`` conditions are
ignored (a named step always runs), and every step runs under ``bash -eo
pipefail``, which GitHub uses for an explicit ``shell: bash``; a step without
``shell:`` gets ``bash -e`` there. What still differs is the machine: its
system, its tools and what earlier ``uses:`` steps would have left behind.

  scripts/ci/run-workflow-steps.py .github/workflows/source-gates.yml \
      --job source-gates --all-run-steps --base origin/master
  scripts/ci/run-workflow-steps.py .github/workflows/developer-guide-docs.yml \
      --job build --step "Run Asciidoctor lint" --step "Fail build on ..."
"""
import argparse
import atexit
import os
import re
import shutil
import signal
import subprocess
import sys
import tempfile
from shutil import which as shutil_which

try:
    import yaml
except ImportError:  # pragma: no cover
    sys.exit("run-workflow-steps: PyYAML is required (pip install pyyaml)")

EXPR = re.compile(r"(?s)\$\{\{\s*(.*?)\s*\}\}")


class Loader(yaml.SafeLoader):
    """YAML 1.2, as the runner reads it: `yes` and 12:30 are text there, and 010 is ten."""


Loader.yaml_implicit_resolvers = {}
for kind, form, first in (("bool", r"true|True|TRUE|false|False|FALSE", "tTfF"), ("int", r"[-+]?[0-9]+|0o[0-7]+|0x[0-9a-fA-F]+", "-+0123456789"),
                          ("float", r"[-+]?(?:\.[0-9]+|[0-9]+(?:\.[0-9]*)?)(?:[eE][-+]?[0-9]+)?", "-+.0123456789"), ("null", r"~|null|Null|NULL|", ["~", "n", "N", ""]), ("merge", "<<", "<")):
    Loader.add_implicit_resolver("tag:yaml.org,2002:" + kind, re.compile("(?:%s)$" % form), list(first))
Loader.add_constructor("tag:yaml.org,2002:int", lambda loader, node: int(node.value, {"0o": 8, "0x": 16}.get(node.value[:2], 10)))


def written(value):
    """A value of YAML or of an expression as the runner writes it into text."""
    return "" if value is None else str(value).lower() if isinstance(value, bool) else "%.15g" % value if isinstance(value, float) else str(value)


def git(*args):
    return subprocess.check_output(("git",) + args, text=True).strip()


class Context:
    def __init__(self, base, head, temp, matrix):
        self.values = {
            "github.event_name": "pull_request",
            "github.event.pull_request.base.sha": base,
            "github.event.pull_request.head.sha": head,
            "github.event.before": "",
            "github.sha": head,
            "github.base_ref": "master",
            "github.head_ref": git("rev-parse", "--abbrev-ref", "HEAD"),
            "github.ref_name": git("rev-parse", "--abbrev-ref", "HEAD"),
            "github.workspace": os.getcwd(),
            "github.repository": "codenameone/CodenameOne",
            "github.server_url": "https://github.com",
            "runner.temp": temp,
            "runner.os": "macOS" if sys.platform == "darwin" else "Linux",
        }
        for key, value in matrix.items():
            self.values["matrix." + key] = value
        self.unresolved = set()
        self.ran = ()  # "steps.<id>.outputs." of those that ran: what they did not write is empty on the runner as well

    def resolve(self, text):
        if not isinstance(text, str):
            return written(text)

        def sub(match):
            value, known = Expression(match.group(1), self.values, self.ran).value()
            if not known:
                self.unresolved.add(match.group(1))
                return ""
            return written(value)

        return EXPR.sub(sub, text)


class Expression:
    """The part of the expression language our workflows use: names, literals, !, ==, !=, &&, || and parentheses.

    A value is (what it is, True when that is known here). A name that is not (None) counts as empty on the left
    of `||`, whose right side is there for that; anywhere else it makes the whole unknown (False)."""
    TOKEN = re.compile(r"\s*('(?:[^']|'')*'|&&|\|\||==|!=|[!()]|[\w.*-]+|\S)")

    def __init__(self, text, values, ran=()):
        self.tokens, self.values, self.ran = self.TOKEN.findall(text), values, tuple(ran)

    def value(self):
        result = self.either()
        return (None, False) if self.tokens else result

    def next_is(self, token):
        if self.tokens[:1] == [token]:
            return self.tokens.pop(0)
        return None

    def either(self):
        left = self.both()
        while self.next_is("||"):
            right = self.both()
            left = left if left[0] or left[1] is False else right
        return left

    def both(self):
        left = self.compared()
        while self.next_is("&&"):
            right = self.compared()
            left = (right if left[0] else left) if left[1] else (None, False)
        return left

    def compared(self):
        left = self.single()
        while self.tokens[:1] in (["=="], ["!="]):
            same = self.tokens.pop(0) == "=="
            right = self.single()
            one, other = left[0], right[0]
            if isinstance(one, str) and isinstance(other, str):
                one, other = one.lower(), other.lower()  # case is ignored
            elif type(one) is not type(other):
                one, other = self.number(one), self.number(other)
            left = ((one == other) == same, True) if left[1] and right[1] else (None, False)
        return left

    @staticmethod
    def number(value):
        """What == makes of two operands that are not of one type; text that is no number equals nothing."""
        try:
            return float(value or 0)
        except ValueError:
            return float("nan")

    def single(self):
        if self.next_is("!"):
            value, known = self.single()
            return (not value, True) if known else (None, False)
        if self.next_is("("):
            result = self.either()
            return result if self.next_is(")") else (None, False)
        token = self.tokens.pop(0) if self.tokens else ""
        if token.startswith("'") and len(token) > 1:
            return token[1:-1].replace("''", "'"), True
        if token in ("true", "false", "null"):
            return {"true": True, "false": False}.get(token), True
        if re.fullmatch(r"-?\d+", token):
            return int(token), True
        if self.ran and token.startswith(self.ran):
            return self.values.get(token, ""), True
        return self.values.get(token), True if token in self.values else None


def find_jdk(version):
    """A local JDK for a setup-java version: JAVA<N>_HOME, else macOS java_home."""
    major = version.split(".")[0]
    home = os.environ.get("JAVA%s_HOME" % major)
    if home and os.path.isdir(home):
        return home
    if os.path.exists("/usr/libexec/java_home"):
        result = subprocess.run(["/usr/libexec/java_home", "-v", "1." + major if major in ("6", "7", "8") else major], capture_output=True, text=True)
        found = result.stdout.strip()
        # java_home answers the nearest JDK when the exact one is absent; only take an exact match.
        if result.returncode == 0 and found:
            release = os.path.join(found, "release")
            try:
                with open(release, encoding="utf-8", errors="replace") as handle:
                    text = handle.read()
                match = re.search(r'JAVA_VERSION="(?:1\.)?(\d+)', text)
                if match and match.group(1) == major:
                    return found
            except OSError:
                pass  # nobody can say which one it is
    return None


def read_env_file(path, env):
    """Apply a GITHUB_ENV file: KEY=VALUE lines and KEY<<EOF heredocs."""
    if not os.path.exists(path):
        return
    with open(path, encoding="utf-8", errors="replace") as handle:
        lines = handle.read().splitlines()
    i = 0
    while i < len(lines):
        line = lines[i]
        if "<<" in line and "=" not in line.split("<<", 1)[0]:
            key, marker = line.split("<<", 1)
            value = []
            i += 1
            while i < len(lines) and lines[i] != marker:
                value.append(lines[i])
                i += 1
            env[key] = "\n".join(value)
        elif "=" in line:
            key, value = line.split("=", 1)
            env[key] = value
        i += 1
    open(path, "w").close()


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("workflow")
    parser.add_argument("--job", required=True)
    parser.add_argument("--step", action="append", default=[],
                        help="exact step name to run (repeatable, run in workflow order)")
    parser.add_argument("--all-run-steps", action="store_true",
                        help="run every step that has a run: block")
    parser.add_argument("--skip", action="append", default=[],
                        help="exact step name to leave out of --all-run-steps")
    parser.add_argument("--base", default="origin/master",
                        help="revision a pull request would be based on")
    parser.add_argument("--matrix", action="append", default=[],
                        help="matrix value as key=value")
    parser.add_argument("--allow-empty", action="append", default=[],
                        help="expression, or the beginning of some, that may have no value here")
    parser.add_argument("--keep-going", action="store_true",
                        help="run the remaining steps after a failure, as `!cancelled()` steps do")
    args = parser.parse_args()
    if not args.step and not args.all_run_steps:
        parser.error("name the steps with --step, or use --all-run-steps")

    with open(args.workflow, encoding="utf-8") as handle:
        workflow = yaml.load(handle, Loader)  # a SafeLoader
    jobs = workflow.get("jobs", {})
    if args.job not in jobs:
        sys.exit("run-workflow-steps: %s has no job %r (jobs: %s)"
                 % (args.workflow, args.job, ", ".join(jobs)))
    job = jobs[args.job]
    steps = job.get("steps", [])
    names = [s.get("name", "") for s in steps]

    missing = [n for n in args.step + args.skip if n not in names]
    if missing:
        sys.exit("run-workflow-steps: %s job %s has no step named:\n  %s\n"
                 "The workflow changed; update scripts/pre-push-gates.sh to match."
                 % (args.workflow, args.job, "\n  ".join(missing)))
    for step, name in zip(steps, names):  # a name can stand there more than once
        if name in args.step and "run" not in step:
            sys.exit("run-workflow-steps: step %r is a `uses:` step and cannot run locally" % name)

    # scripts/pre-push-gates.sh --validate-steps: names and expressions are checked, and nothing runs.
    validate = os.environ.get("CN1_RUN_WORKFLOW_VALIDATE_ONLY") == "1"
    head = git("rev-parse", "HEAD")
    base = head if validate else git("merge-base", args.base, "HEAD")
    signal.signal(signal.SIGTERM, lambda number, frame: sys.exit(128 + number))  # so that what atexit has to remove is removed
    temp = tempfile.mkdtemp(prefix="cn1-local-ci-")
    atexit.register(shutil.rmtree, temp, ignore_errors=True)
    matrix = dict(m.split("=", 1) for m in args.matrix)
    ctx = Context(base, head, temp, matrix)

    env = dict(os.environ)
    env.update({"CI": "true", "GITHUB_ACTIONS": "", "GITHUB_EVENT_NAME": "pull_request",
                "GITHUB_BASE_REF": "master", "GITHUB_HEAD_REF": ctx.values["github.head_ref"],
                "GITHUB_SHA": head, "GITHUB_WORKSPACE": os.getcwd(), "RUNNER_TEMP": temp})
    env_file = os.path.join(temp, "github_env")
    out_file = os.path.join(temp, "github_output")
    summary = os.path.join(temp, "step_summary")
    path_file = os.path.join(temp, "github_path")
    for path in (env_file, out_file, summary, path_file):
        open(path, "w").close()
    env.update({"GITHUB_ENV": env_file, "GITHUB_OUTPUT": out_file, "GITHUB_STEP_SUMMARY": summary, "GITHUB_PATH": path_file})
    # Steps that start a display with `xvfb-run -a ...` run as they are where
    # there is no Xvfb (macOS): a shim that drops xvfb-run's own options.
    if not shutil_which("xvfb-run"):
        shim = os.path.join(temp, "shim")
        os.makedirs(shim)
        with open(os.path.join(shim, "xvfb-run"), "w") as handle:
            handle.write('#!/usr/bin/env bash\nwhile [ $# -gt 0 ]; do case "$1" in -a|--auto-servernum) shift ;;'
                         ' -s|--server-args|-n|--server-num) shift 2 ;; *) break ;; esac; done\nexec "$@"\n')
        os.chmod(os.path.join(shim, "xvfb-run"), 0o755)
        env["PATH"] = shim + os.pathsep + env.get("PATH", "")
    for source in (workflow.get("env") or {}, job.get("env") or {}):
        for key, value in source.items():
            env[key] = ctx.resolve(value)

    failures = []
    missing_jdks, absent = set(), ""  # absent: the JDK the job is on now, when this machine has none
    unsure = set()  # what has no value in the version of that JDK
    defaults = {}
    for source in (workflow, job):
        defaults.update((source.get("defaults") or {}).get("run") or {})
    for step in steps:
        name = step.get("name", "")
        uses = step.get("uses") or ""
        if uses.startswith("actions/setup-java@"):
            # The job's later steps run on that JDK; so do they here. Steps
            # compiled on the wrong one fail (or pass) for reasons CI never sees.
            # A conditional setup-java is applied as if its condition held, as
            # `if:` is for run steps. A version we cannot pin down (a matrix
            # value that resolved empty, java-version-file) is a failure, never
            # a silent run on whatever JDK is current.
            raw = (step.get("with") or {}).get("java-version")
            before, ctx.unresolved = ctx.unresolved, set()
            version = ctx.resolve(raw).strip()
            unsure, ctx.unresolved = ctx.unresolved, before
            if not version:
                absent = "? (java-version empty or from a file)"
                continue
            home = find_jdk(version)
            absent = "" if home else version
            if home:
                env["JAVA_HOME"] = home
                env["PATH"] = os.path.join(home, "bin") + os.pathsep + env.get("PATH", "")
            continue
        if "run" not in step:
            continue
        if args.all_run_steps:
            if name in args.skip:
                continue
        elif name not in args.step:
            continue
        ctx.unresolved |= unsure
        if absent:
            missing_jdks.add(absent)
        shell = step.get("shell") or defaults.get("shell") or "bash"
        if shell != "bash":
            failures.append(("%s: shell %s, and only bash is run here" % (name, shell), 1))
            if args.keep_going:
                continue
            break
        step_env = dict(env)
        for key, value in (step.get("env") or {}).items():
            step_env[key] = ctx.resolve(value)
        script = ctx.resolve(step["run"])
        cwd = os.path.join(os.getcwd(), ctx.resolve(step.get("working-directory") or defaults.get("working-directory") or "."))
        if step.get("id"):
            ctx.ran += ("steps.%s.outputs." % step["id"],)
        if validate:
            continue
        print("\n::: [%s] %s" % (os.path.basename(args.workflow), name), flush=True)
        result = subprocess.run(["bash", "--noprofile", "--norc", "-eo", "pipefail", "-c", script],
                                env=step_env, cwd=cwd)
        read_env_file(env_file, env)
        with open(path_file, "r+", encoding="utf-8", errors="replace") as handle:
            for line in handle.read().splitlines():
                env["PATH"] = line + os.pathsep + env.get("PATH", "") if line else env["PATH"]
            handle.truncate(0)
        outputs = {}
        read_env_file(out_file, outputs)
        if step.get("id"):
            for key, value in outputs.items():
                ctx.values["steps.%s.outputs.%s" % (step["id"], key)] = value
        if result.returncode != 0:
            failures.append((name, result.returncode))
            print("::: FAILED (%d): %s" % (result.returncode, name), flush=True)
            if not args.keep_going:
                break

    if missing_jdks and not validate:
        # Not a pass: those steps ran on a JDK CI does not use.
        for version in sorted(missing_jdks):
            failures.append(("no local JDK %s for the job's setup-java (set JAVA<N>_HOME)" % version, 1))
    for expression in sorted(ctx.unresolved):
        # Not a pass either: the step got nothing where the runner has a value.
        if not expression.startswith(tuple(args.allow_empty)):
            failures.append(("no local value for ${{ %s }}: give one here, or --allow-empty" % expression, 1))
    if failures:
        print("\nrun-workflow-steps: %d step(s) failed in %s:" % (len(failures), args.workflow),
              file=sys.stderr)
        for name, code in failures:
            print("  - %s (exit %d)" % (name, code), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
