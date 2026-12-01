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
values given with --matrix); anything else resolves to an empty string and is
reported, so a step that silently depends on one is visible.

Deliberately stricter than the runner, never looser: step ``if:`` conditions
are ignored (a named step always runs), and every step runs under
``bash -eo pipefail`` (GitHub's default for a step without ``shell:`` is the
same since it uses ``bash -e {0}`` only for an explicit ``shell: bash``).
A local failure CI would not have is possible; a local pass CI fails is not.

  scripts/ci/run-workflow-steps.py .github/workflows/source-gates.yml \
      --job source-gates --all-run-steps --base origin/master
  scripts/ci/run-workflow-steps.py .github/workflows/developer-guide-docs.yml \
      --job build --step "Run Asciidoctor lint" --step "Fail build on ..."
"""
import argparse
import os
import re
import subprocess
import sys
import tempfile
from shutil import which as shutil_which

try:
    import yaml
except ImportError:  # pragma: no cover
    sys.exit("run-workflow-steps: PyYAML is required (pip install pyyaml)")

EXPR = re.compile(r"\$\{\{\s*(.*?)\s*\}\}")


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
            "runner.temp": temp,
            "runner.os": "macOS" if sys.platform == "darwin" else "Linux",
        }
        for key, value in matrix.items():
            self.values["matrix." + key] = value
        self.unresolved = set()

    def resolve(self, text):
        if not isinstance(text, str):
            return "" if text is None else str(text)

        def sub(match):
            expr = match.group(1)
            if expr in self.values:
                return self.values[expr]
            # `a || b` picks the first resolvable operand, as Actions does.
            for part in (p.strip() for p in expr.split("||")):
                if part in self.values and self.values[part]:
                    return self.values[part]
                if part.startswith("'") and part.endswith("'"):
                    return part[1:-1]
            self.unresolved.add(expr)
            return ""

        return EXPR.sub(sub, text)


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
                return found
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
    parser.add_argument("--keep-going", action="store_true",
                        help="run the remaining steps after a failure, as `!cancelled()` steps do")
    args = parser.parse_args()

    with open(args.workflow, encoding="utf-8") as handle:
        workflow = yaml.safe_load(handle)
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
    for name in args.step:
        step = steps[names.index(name)]
        if "run" not in step:
            sys.exit("run-workflow-steps: step %r is a `uses:` step and cannot run locally" % name)

    if os.environ.get("CN1_RUN_WORKFLOW_VALIDATE_ONLY") == "1":
        # scripts/pre-push-gates.sh --validate-steps: names checked, nothing run.
        return 0

    base = git("merge-base", args.base, "HEAD")
    head = git("rev-parse", "HEAD")
    temp = tempfile.mkdtemp(prefix="cn1-local-ci-")
    matrix = dict(m.split("=", 1) for m in args.matrix)
    ctx = Context(base, head, temp, matrix)

    env = dict(os.environ)
    env.update({"CI": "true", "GITHUB_ACTIONS": "", "GITHUB_EVENT_NAME": "pull_request",
                "GITHUB_BASE_REF": "master", "GITHUB_HEAD_REF": ctx.values["github.head_ref"],
                "GITHUB_SHA": head, "GITHUB_WORKSPACE": os.getcwd(), "RUNNER_TEMP": temp})
    env_file = os.path.join(temp, "github_env")
    out_file = os.path.join(temp, "github_output")
    summary = os.path.join(temp, "step_summary")
    for path in (env_file, out_file, summary):
        open(path, "w").close()
    env.update({"GITHUB_ENV": env_file, "GITHUB_OUTPUT": out_file, "GITHUB_STEP_SUMMARY": summary})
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
    missing_jdks = set()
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
            version = ctx.resolve(str(raw or "")).strip()
            if not version:
                missing_jdks.add("? (java-version empty or from a file)")
                continue
            home = find_jdk(version)
            if home:
                env["JAVA_HOME"] = home
                env["PATH"] = os.path.join(home, "bin") + os.pathsep + env.get("PATH", "")
            else:
                missing_jdks.add(version)
            continue
        if "run" not in step:
            continue
        if args.all_run_steps:
            if name in args.skip:
                continue
        elif name not in args.step:
            continue
        step_env = dict(env)
        for key, value in (step.get("env") or {}).items():
            step_env[key] = ctx.resolve(value)
        script = ctx.resolve(step["run"])
        print("\n::: [%s] %s" % (os.path.basename(args.workflow), name), flush=True)
        cwd = os.path.join(os.getcwd(), ctx.resolve(step.get("working-directory") or
                                                    (job.get("defaults") or {}).get("run", {}).get("working-directory") or "."))
        result = subprocess.run(["bash", "--noprofile", "--norc", "-eo", "pipefail", "-c", script],
                                env=step_env, cwd=cwd)
        read_env_file(env_file, env)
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

    if missing_jdks:
        # Not a pass: those steps ran on a JDK CI does not use.
        for version in sorted(missing_jdks):
            failures.append(("no local JDK %s for the job's setup-java (set JAVA<N>_HOME)" % version, 1))
    if ctx.unresolved:
        print("\nrun-workflow-steps: expressions with no local value (resolved empty): %s"
              % ", ".join(sorted(ctx.unresolved)), file=sys.stderr)
    if failures:
        print("\nrun-workflow-steps: %d step(s) failed in %s:" % (len(failures), args.workflow),
              file=sys.stderr)
        for name, code in failures:
            print("  - %s (exit %d)" % (name, code), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
