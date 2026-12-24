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

"""``cn1 new --template``: a complete app with its server, written in Python.

The projects are the Python editions the Initializr offers (scripts/
python-template.py assembles them), so they are made by the Initializr's own
generator rather than by a second copy of it here: the generator and the
template it asks for are downloaded from the same place the agent kit's
``create-app.sh`` reads, run on the JDK ``cn1`` manages, and cached under
``~/.codenameone/python/templates``.

What the result is depends on the generator the site serves, which says in
the ``python.layouts`` key of its ``cn1-create.properties``. When that lists
``pip``, the result is ``pyproject.toml`` projects: the app at the top, its
server in ``server/``, and the Java contract they share in ``shared/``, each
run with ``cn1 run``. Otherwise it is an ordinary Maven project, run with
``./run-server.sh`` and ``./run.sh``.
"""
import os
import subprocess
import sys

from . import download, home, jdk, project

SITE = "https://www.codenameone.com/agents"
REPOSITORY = "https://repo.codenameone.com/maven2"

# The cn1-create.properties key listing the layouts the generator writes a
# Python edition in, comma separated: maven, pip.
LAYOUTS_KEY = "python.layouts"

# template name -> what it is. The names are scripts/python-template.py's
# EDITIONS, which the tests hold this table to.
TEMPLATES = {
    "bastion": "Mobile banking: accounts, transfers, cards, biometric sign-in",
    "dash": "Endless runner game with leaderboards the server re-simulates",
    "fieldline": "Field service: jobs, routes, signatures, offline sync",
    "ledge": "Platformer with a level editor, ghosts and replay-verified leaderboards",
    "lingo": "Language learning: lessons, streaks, signed certificates",
    "papercut": "Twin-stick arena shooter with daily seeds, boards and a shop",
    "parley": "End-to-end encrypted messaging: chats, groups, calls",
    "plaza": "Social network: feed, friends, a CDN-friendly server",
    "skirmish": "Real-time card battle game with matchmaking",
    "slate": "Appointment booking: providers, deposits, waitlist, calendar sync",
    "tells": "Texas Hold'em with friends: 3D table, poker face trainer, shop",
}


def describe():
    """The template list ``cn1 new --list-templates`` prints."""
    width = max(len(n) for n in TEMPLATES)
    lines = []
    for name in sorted(TEMPLATES):
        # Every edition ships python-backend/, Plaza's included.
        lines.append("%s  %s (Python app + Python server)" % (name.ljust(width), TEMPLATES[name]))
    return "\n".join(lines)


def check(name):
    if name not in TEMPLATES:
        raise project.ProjectError("unknown template %r; the choices are: %s (cn1 new --list-templates)"
                                   % (name, ", ".join(sorted(TEMPLATES))))


def _properties(text):
    out = {}
    for line in text.splitlines():
        key, sep, value = line.partition("=")
        if sep and not line.lstrip().startswith("#"):
            out[key.strip()] = value.strip()
    return out


def fetch_generator(quiet=False):
    """The generator's class path, downloaded once per release, and the properties naming the templates."""
    site = os.environ.get("CN1_AGENT_SITE") or SITE
    repo = os.environ.get("CN1_MAVEN_REPO") or REPOSITORY
    props = _properties(download.read_text(site + "/cn1-create.properties"))
    version = props.get("cn1.version")
    if not version:
        raise download.DownloadError("%s/cn1-create.properties names no cn1.version" % site)
    lib = home.path("templates", "lib", "%s-%s" % (version, props.get("kit.build", "0")))
    if not os.path.isfile(os.path.join(lib, ".complete")):
        download.fetch(site + "/cn1-create.jar", lib, label="the project generator", quiet=quiet)
        for artifact in ("codenameone-core", "codenameone-javase"):
            download.fetch("%s/com/codenameone/%s/%s/%s-%s.jar" % (repo, artifact, version, artifact, version),
                           lib, quiet=quiet)
        with open(os.path.join(lib, ".complete"), "w"):
            pass
    classpath = [os.path.join(lib, n) for n in ("cn1-create.jar", "codenameone-core-%s.jar" % version,
                                                "codenameone-javase-%s.jar" % version)]
    return site, props, classpath


def fetch_template(site, props, name, quiet=False):
    """The jar holding template ``name`` (the Python edition is in its Java template's jar), or None."""
    digest = props.get("template." + name)
    if not digest:
        return None
    directory = home.path("templates", "jars")
    cached = os.path.join(directory, "%s-%s.jar" % (name, digest))
    if not os.path.isfile(cached):
        fetched = download.fetch("%s/templates/%s.jar" % (site, name), directory,
                                 label="the %s template" % name, quiet=quiet)
        os.replace(fetched, cached)
    return cached


def layout(props):
    """``pip`` when the generator writes pip projects, else ``maven``: a
    generator older than the key writes Maven projects alone."""
    layouts = [s.strip() for s in props.get(LAYOUTS_KEY, "").split(",")]
    return "pip" if "pip" in layouts else "maven"


def command(java_home, classpath, name, class_name, package, target, build="maven"):
    return [jdk.java_executable(java_home), "-Djava.awt.headless=true", "-cp", os.pathsep.join(classpath),
            "com.codename1.initializr.model.CreateProject", "--name", class_name, "--package", package,
            "--template", name.upper() + "_PYTHON", "--build", build, "--dir", target]


def create(name, class_name, package, target, quiet=False):
    """Generates the Python edition of template ``name`` into ``target``, and
    returns the layout it was written in, ``pip`` or ``maven``."""
    check(name)
    java_home = jdk.resolve(quiet=quiet)
    site, props, classpath = fetch_generator(quiet=quiet)
    jar = fetch_template(site, props, name, quiet=quiet)
    if jar:
        classpath = classpath + [jar]
    build = layout(props)
    env = dict(os.environ, CN1_TELEMETRY="0")
    status = subprocess.call(command(java_home, classpath, name, class_name, package, target, build), env=env,
                             stdout=sys.stderr if quiet else None)
    if status != 0:
        raise project.ProjectError("the project generator failed (exit %d)" % status)
    return build
