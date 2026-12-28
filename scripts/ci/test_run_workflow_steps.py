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
"""Tests of run-workflow-steps.py, on workflows made up here (run by check-workflows.yml)."""
import glob
import importlib.util
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(HERE, "run-workflow-steps.py")
spec = importlib.util.spec_from_file_location("runner", SCRIPT)
runner = importlib.util.module_from_spec(spec)
spec.loader.exec_module(runner)
JDK = "      - uses: actions/setup-java@v5\n        with: {java-version: '%s'}\n"


def step(name, run, more=""):
    return "      - name: %s\n%s        run: |\n          %s\n" % (name, more, run.replace("\n", "\n          "))


class RunnerTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.temp = temp.name

    def run_steps(self, steps, *args, env=None, more=""):
        """(exit status, what it printed) of a job with these steps."""
        path = os.path.join(self.temp, "w.yml")
        with open(path, "w", encoding="utf-8") as handle:
            handle.write("env: {FLAG: true, NUMBER: 3}\njobs:\n  j:\n" + more + "    steps:\n" + steps)
        done = subprocess.run([sys.executable, SCRIPT, path, "--job", "j", "--base", "HEAD"] + list(args), capture_output=True,
                              text=True, cwd=HERE, env=dict(os.environ, TMPDIR=self.temp, **(env or {})))
        return done.returncode, done.stdout + done.stderr

    def test_steps_have_to_be_named(self):
        for env in ({}, {"CN1_RUN_WORKFLOW_VALIDATE_ONLY": "1"}):
            code, text = self.run_steps(step("a", "true"), env=env)
            self.assertEqual(2, code)
            self.assertIn("--all-run-steps", text)
        self.assertEqual(1, self.run_steps(step("a", "true"), "--step", "b")[0])

    def test_both_steps_of_one_name_run(self):
        self.assertEqual(1, self.run_steps(step("a", "true") + step("b", "true") + step("a", "false"), "--step", "a")[0])
        self.assertEqual(0, self.run_steps(step("a", "true") + step("b", "false"), "--step", "a")[0])

    def test_a_missing_jdk_counts_when_a_step_runs_on_it(self):
        here = {"JAVA98_HOME": self.temp}
        self.assertEqual(0, self.run_steps(step("a", "true") + JDK % 99, "--step", "a")[0])
        self.assertEqual(0, self.run_steps(step("a", "true") + JDK % 99, "--all-run-steps")[0])
        self.assertEqual(0, self.run_steps(JDK % 99 + JDK % 98 + step("a", 'test "$JAVA_HOME" = "$JAVA98_HOME"'), "--step", "a", env=here)[0])
        code, text = self.run_steps(JDK % 98 + JDK % 99 + step("a", "true"), "--step", "a", env=here)
        self.assertEqual(1, code)
        self.assertIn("no local JDK 99", text)

    def test_what_a_step_gets(self):
        self.assertEqual(0, self.run_steps(step("a", 'test "$FLAG$NUMBER" = true3'), "--step", "a")[0])
        self.assertEqual(1, self.run_steps(step("a", "false | true"), "--step", "a")[0])
        steps = step("a", 'echo "$RUNNER_TEMP/mine" >> "$GITHUB_PATH"\necho "K=v" >> "$GITHUB_ENV"') + step("b", 'case "$PATH" in "$RUNNER_TEMP/mine:"*) test "$K" = v ;; *) false ;; esac')
        self.assertEqual((0, ""), (lambda got: (got[0], "" if got[0] == 0 else got[1]))(self.run_steps(steps, "--all-run-steps")))
        self.assertEqual(1, self.run_steps(step("a", "true", "        shell: python\n"), "--step", "a")[0])

    def test_an_expression_without_a_value_is_no_pass(self):
        steps = step("a", "echo ${{ steps.gone.outputs.url }}")
        code, text = self.run_steps(steps, "--step", "a")
        self.assertEqual(1, code)
        self.assertIn("steps.gone.outputs.url", text)
        self.assertEqual(0, self.run_steps(steps, "--step", "a", "--allow-empty", "steps.gone.")[0])
        self.assertEqual(1, self.run_steps(steps, "--step", "a", "--allow-empty", "steps.other.")[0])

    def test_default_shells(self):
        python = "        shell: python\n"
        for more, top in (("    defaults: {run: {shell: pwsh}}\n", ""), ("", "defaults: {run: {shell: pwsh}}\n")):
            self.assertIn("shell pwsh", self.run_steps(step("a", "true") + top, "--step", "a", more=more)[1])
        code, text = self.run_steps(step("a", "true", python) + step("b", "echo it ran"), "--all-run-steps")
        self.assertEqual((1, False), (code, "it ran" in text))
        self.assertIn("it ran", self.run_steps(step("a", "true", python) + step("b", "echo it ran"), "--all-run-steps", "--keep-going")[1])

    def test_the_version_of_a_jdk_nothing_runs_on(self):
        jdk = JDK % "${{ matrix.java }}"
        self.assertEqual(0, self.run_steps(step("a", "true") + jdk, "--step", "a")[0])
        self.assertIn("matrix.java", self.run_steps(jdk + step("a", "true"), "--step", "a")[1])

    def test_validation_runs_nothing_and_misses_no_value(self):
        env = {"CN1_RUN_WORKFLOW_VALIDATE_ONLY": "1"}
        steps = step("a", "echo it ran", "        id: one\n") + step("b", "echo ${{ steps.one.outputs.x }}") + step("c", "echo ${{ secrets.KEY }}")
        self.assertEqual((0, ""), self.run_steps(steps, "--step", "a", "--step", "b", env=env))
        self.assertIn("secrets.KEY", self.run_steps(steps, "--step", "c", env=env)[1])
        self.assertEqual(0, self.run_steps(steps, "--step", "a", "--step", "b")[0], "an output that was not written")

    def test_yaml_is_read_as_the_runner_reads_it(self):
        text = "a: yes\nb: 1.0\nc: 010\nd: 12:30\ne: '010'\nf: true\ng: ~\nh:\non: 0x10\ni: 2026-01-02\nj: 1.25\n"
        read = runner.yaml.load(text, runner.Loader)
        self.assertEqual("yes 1 10 12:30 010 true   16 2026-01-02 1.25", " ".join(map(runner.written, read.values())))

    def test_a_run_that_is_stopped_leaves_nothing(self):
        path = os.path.join(self.temp, "w.yml")
        with open(path, "w", encoding="utf-8") as handle:
            handle.write("jobs:\n  j:\n    steps:\n" + step("a", "echo begun; exec sleep 30"))
        with subprocess.Popen([sys.executable, SCRIPT, path, "--job", "j", "--base", "HEAD", "--step", "a"], stdout=subprocess.PIPE, text=True,
                              cwd=HERE, env=dict(os.environ, TMPDIR=self.temp)) as process:
            while "begun" not in process.stdout.readline():
                self.assertIsNone(process.poll())
            process.terminate()
            self.assertEqual(143, process.wait(20))
        self.assertEqual([], glob.glob(os.path.join(self.temp, "cn1-local-ci-*")))

    def test_nothing_is_left_behind(self):
        self.run_steps(step("a", "touch $RUNNER_TEMP/x; false"), "--step", "a")
        self.assertEqual([], glob.glob(os.path.join(self.temp, "cn1-local-ci-*")))

    def test_expressions(self):
        values = {"event": "pull_request", "empty": "", "a.b": "x"}
        for text, want in (("a.b", "x"), ("empty || a.b", "x"), ("gone || 'it''s'", "it's"), ("event == 'pull_request' && 'true' || 'false'", "true"),
                           ("event != 'pull_request' && 'true' || 'false'", "false"), ("event == 'PULL_REQUEST'", "true"), ("!empty", "true"),
                           ("(empty || event) == 'push' || 'z'", "z"), ("empty && gone", ""), ("event == 'push' && 1 || 2", "2"), ("true", "true"), ("empty ||\n 'x'", "x"),
                           ("'true' == true", "false"), ("false == ''", "true"), ("null == 0", "true"), ("1 == true", "true"), ("'1' == 1", "true"),
                           ("gone", None), ("gone && 'a' || 'b'", None), ("gone == 'a' || 'b'", None), ("!gone", None), ("hashFiles('x')", None), ("(event", None), ("", None)):
            context = runner.Context.__new__(runner.Context)
            context.values, context.unresolved, context.ran = values, set(), ()
            self.assertEqual("-" + (want or "") + "-", context.resolve("-${{ %s }}-" % text), text)
            self.assertEqual(want is None, bool(context.unresolved), text)


if __name__ == "__main__":
    unittest.main()
