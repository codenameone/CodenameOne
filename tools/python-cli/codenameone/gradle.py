# Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
# DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
#
# This code is free software; you can redistribute it and/or modify it
# under the terms of the GNU General Public License version 2 only, as
# published by the Free Software Foundation.  Codename One designates this
# particular file as subject to the "Classpath" exception as provided
# by Oracle in the LICENSE file that accompanied this code.
#
# This code is distributed in the hope that it will be useful, but WITHOUT
# ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
# FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
# version 2 for more details (a copy is included in the LICENSE file that
# accompanied this code).
#
# Please contact Codename One through http://www.codenameone.com/ if you
# need additional information or have any questions.

"""The Gradle that runs the build.

Codename One's Gradle plugin does the actual work: transpiling the Python,
running the simulator, sending builds. ``cn1`` downloads one pinned Gradle
distribution (verified against the SHA-256 Gradle publishes beside it) into
its cache and runs it on the managed JDK, against the build it generates in
the project's ``.cn1`` directory. The developer never sees a build script.
"""
import os
import shlex
import shutil
import subprocess

from . import download, home

# The release the plugin's own project template pins.
VERSION = "9.6.0"
URL = "https://services.gradle.org/distributions/gradle-%s-bin.zip"


def gradle_home():
    return home.path("gradle", "gradle-" + VERSION)


def launcher(gradle_dir):
    """The jar bin/gradle runs. cn1 runs it with java itself rather than
    through bin/gradle.bat, because cmd.exe re-parses a .bat's arguments and
    a -P value holding & or % would be read as a command."""
    return os.path.join(gradle_dir, "lib", "gradle-gradle-cli-main-%s.jar" % VERSION)


def install(quiet=False):
    target = gradle_home()
    if os.path.isfile(launcher(target)):
        return target
    unpacked = target + ".unpack"
    # What an interrupted install left behind.
    for leftover in (target, unpacked):
        if os.path.isdir(leftover):
            shutil.rmtree(leftover)
    url = URL % VERSION
    sha256 = download.read_text(url + ".sha256").split()[0]
    archive = download.fetch(url, home.path("downloads"), sha256, label="Gradle " + VERSION, quiet=quiet)
    try:
        download.extract(archive, unpacked)
    finally:
        os.remove(archive)
    # The zip holds a single gradle-<version>/ directory.
    inner = os.path.join(unpacked, "gradle-" + VERSION)
    os.replace(inner if os.path.isdir(inner) else unpacked, target)
    if os.path.isdir(unpacked):
        os.rmdir(unpacked)
    return target


def run(project_dir, java_home, tasks, properties=None, quiet=False, extra_args=None):
    """Runs ``tasks`` in the generated build; returns the exit status."""
    gradle_dir = install(quiet=quiet)
    env = dict(os.environ)
    env["JAVA_HOME"] = java_home
    # Gradle's own caches live with the rest of cn1's downloads, not in the
    # developer's ~/.gradle, unless they point GRADLE_USER_HOME elsewhere.
    env.setdefault("GRADLE_USER_HOME", home.path("gradle-home"))
    java = os.path.join(java_home, "bin", "java.exe" if os.name == "nt" else "java")
    # The options bin/gradle starts its client with.
    agent = os.path.join(gradle_dir, "lib", "agents", "gradle-instrumentation-agent-%s.jar" % VERSION)
    cmd = [java, "-Xmx64m", "-Xms64m"]
    # JAVA_OPTS and GRADLE_OPTS reach the client JVM, as bin/gradle passes
    # them: a proxy set there must hold for the download it makes.
    for name in ("JAVA_OPTS", "GRADLE_OPTS"):
        for token in shlex.split(env.get(name, ""), posix=os.name != "nt"):
            # Windows' shlex keeps quotes, which the Java launcher would strip.
            if os.name == "nt" and len(token) > 1 and token[0] == token[-1] and token[0] in "\"'":
                token = token[1:-1]
            cmd.append(token)
    cmd += ["-Dorg.gradle.appname=gradle"]
    if os.path.isfile(agent):
        cmd.append("-javaagent:" + agent)
    cmd += ["-jar", launcher(gradle_dir), "--project-dir", project_dir, "--console=plain"]
    if quiet:
        cmd.append("--quiet")
    for key, value in sorted((properties or {}).items()):
        cmd.append("-P%s=%s" % (key, value))
    cmd.extend(extra_args or [])
    cmd.extend(tasks)
    return subprocess.call(cmd, env=env)
