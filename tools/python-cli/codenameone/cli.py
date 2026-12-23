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

"""The ``cn1`` command.

Each command maps onto a task of Codename One's Gradle plugin, run on the
JDK and Gradle ``cn1`` manages, against the build it generates from
``pyproject.toml``. See ``cn1 --help``.
"""
import argparse
import hashlib
import json
import os
import re
import shutil
import sys

from . import download, fullstack, gradle, home, jdk, project
from ._version import CODENAMEONE_VERSION

# target -> (cloud task, local task or None, release task or None)
BUILD_TARGETS = {
    "android": ("buildAndroid", "buildAndroidGradleProject", None),
    "ios": ("buildIos", "buildIosXcodeProject", "buildIosRelease"),
    "web": ("buildJavascript", "buildJavascriptLocal", None),
    "mac": ("buildMacNative", None, None),
    "windows": ("buildWindowsNative", None, None),
    "linux": ("buildLinuxDevice", "buildLinuxLocal", None),
}

DEPS_STAMP = "python-dependencies.sha256"


def _repository():
    # A Maven repository searched before repo.codenameone.com, for a locally
    # built Codename One (file:///path/to/repository) or a mirror.
    return os.environ.get("CN1_REPOSITORY") or None


def _dependency_digest(root):
    h = hashlib.sha256()
    for name in ("pyproject.toml", "requirements.txt"):
        p = os.path.join(root, name)
        if os.path.isfile(p):
            if name == "pyproject.toml":
                with open(p, "rb") as f:
                    data = project.tomllib.load(f).get("project", {})
                h.update(json.dumps([data.get("dependencies", [])], sort_keys=True).encode("utf-8"))
            else:
                with open(p, "rb") as f:
                    h.update(f.read())
    return h.hexdigest()


def _has_dependencies(root):
    with open(os.path.join(root, "pyproject.toml"), "rb") as f:
        deps = project.tomllib.load(f).get("project", {}).get("dependencies", [])
    return bool(deps) or os.path.isfile(os.path.join(root, "requirements.txt"))


def run_tasks(tasks, args, properties=None, resolve_dependencies=True, environment=None):
    proj = project.Project(project.find_root())
    out = proj.generate(_repository())
    java_home = jdk.resolve(quiet=args.quiet)
    props = dict(properties or {})
    for item in args.property or []:
        key, _, value = item.partition("=")
        props[key] = value
    stamp = os.path.join(out, DEPS_STAMP)
    digest = _dependency_digest(proj.root)
    previous = None
    if os.path.isfile(stamp):
        with open(stamp) as f:
            previous = f.read().strip()
    installed = os.path.isdir(os.path.join(proj.root, "python-packages"))
    # A list that shrank to nothing still has packages on disk to remove.
    if resolve_dependencies and previous != digest and (_has_dependencies(proj.root) or installed):
        # The dependency list changed since the last build: download first.
        tasks = ["resolvePythonPackages"] + [t for t in tasks if t != "resolvePythonPackages"]
        # Forget the old list first: a resolution that fails half way (after
        # removing packages, say) must not leave a stamp that says the tree
        # matches, or restoring that list would skip the repair.
        if os.path.isfile(stamp):
            os.remove(stamp)
    status = gradle.run(out, java_home, tasks, props, quiet=args.quiet, extra_args=args.gradle_args,
                        environment=environment)
    # Gradle succeeds without running anything under --dry-run, and skips a
    # task -x names: neither has resolved the packages.
    skipped = any(a in ("--dry-run", "-m", "-x", "--exclude-task") or a.startswith("--exclude-task=")
                  for a in (args.gradle_args or []) + list(tasks))
    if status == 0 and not skipped and ("resolvePythonPackages" in tasks
                                        or not (_has_dependencies(proj.root) or installed)):
        with open(stamp, "w") as f:
            f.write(digest + "\n")
    return status


def cmd_new(args):
    if args.list_templates:
        print(fullstack.describe())
        return 0
    if not args.name:
        raise project.ProjectError("cn1 new needs a project name (or --list-templates)")
    name = args.name
    if args.template:
        fullstack.check(args.template)
    target = os.path.abspath(args.directory or name)
    if os.path.exists(target) and os.listdir(target):
        raise project.ProjectError("%s already exists and is not empty" % target)
    # A PyPI project name (PEP 508), which also needs no escaping in TOML.
    if not re.match(r"^[A-Za-z0-9]([A-Za-z0-9._-]*[A-Za-z0-9])?$", os.path.basename(name)):
        raise project.ProjectError("%r is not a valid project name: use letters, digits and . _ -, "
                                   "starting and ending with a letter or digit" % os.path.basename(name))
    package = args.package or "com.example." + project.identifier(os.path.basename(name))
    if not project.valid_package(package):
        raise project.ProjectError("%r is not a valid Java package name" % package)
    if args.template:
        return _new_full_stack(args, target, package)
    values = {
        "__NAME__": os.path.basename(name),
        "__PACKAGE__": package,
        "__DISPLAY_NAME__": project.class_name(os.path.basename(name)),
    }
    sources = [os.path.join(project.TEMPLATES, {"app": "new"}.get(args.kind, args.kind))]
    for source in sources:
        _copy_template(source, target, values)
    if args.kind == "app":
        shutil.copyfile(os.path.join(project.TEMPLATES, "icon.png"), os.path.join(target, "icon.png"))
    print("Created %s" % target)
    print("")
    shown = os.path.relpath(target)
    print("  cd %s" % (target if shown.startswith("..") else shown))
    if args.kind == "app":
        print("  cn1 run              # run it in the simulator")
        print("  cn1 build android    # build it for a device")
    elif args.kind == "server":
        print("  cn1 run              # serve it on http://localhost:8080 from this JVM")
        print("  cn1 build            # build the native server executable")
    else:
        print("  cn1 run -- World     # run it on this JVM")
        print("  cn1 build            # build the native executable")
    return 0


def _new_full_stack(args, target, package):
    """The Python edition of a full-stack template: an app, its server and the
    contract they share. pip projects (the app, and its server in server/) when
    the site's generator writes them, a Maven project when it writes only that."""
    layout = fullstack.create(args.template, project.class_name(os.path.basename(args.name)), package, target,
                              quiet=args.quiet)
    print("Created %s" % target)
    print("")
    shown = os.path.relpath(target)
    shown = target if shown.startswith("..") else shown
    if layout == "pip":
        # The server first, as the project's README and the Initializr's steps
        # have it: the app's first screen asks it for something.
        print("  cd %s" % os.path.join(shown, "server"))
        print("  cn1 run              # the server")
        print("")
        print("  cd %s" % shown)
        print("  cn1 run              # the app, in the simulator, in a second terminal")
        return 0
    print("  cd %s" % shown)
    print("  ./run-server.sh      # the server (.\\run-server.bat on Windows)")
    print("  ./run.sh             # the app, in the simulator, in a second terminal (.\\run.bat on Windows)")
    if os.path.isdir(os.path.join(target, "python-backend")):
        print("")
        porting = os.path.isfile(os.path.join(target, "python-backend", "PORTING.md"))
        print("  python-backend/ is the same server written in Python"
              + ("; see its PORTING.md." if porting else "."))
    return 0


def _copy_template(source, target, values):
    for dirpath, dirnames, files in os.walk(source):
        dirnames[:] = [d for d in dirnames if d != "__pycache__"]
        rel = os.path.relpath(dirpath, source)
        for f in files:
            dest_name = f[:-len(".txt")] if f.endswith(".txt") else f
            dest_name = {"gitignore": ".gitignore"}.get(dest_name, dest_name)
            dest = os.path.normpath(os.path.join(target, rel, dest_name))
            os.makedirs(os.path.dirname(dest), exist_ok=True)
            with open(os.path.join(dirpath, f), "rb") as fh:
                data = fh.read()
            if f.endswith(".txt"):
                text = data.decode("utf-8")
                for k, v in values.items():
                    text = text.replace(k, v)
                data = text.encode("utf-8")
            with open(dest, "wb") as fh:
                fh.write(data)


def _shell_quote(argv):
    # cn1.backend.args is split by BackendSupport.split, which honours POSIX
    # single quotes, double quotes and backslashes, so every argument survives
    # whatever it holds.
    out = []
    for a in argv:
        if a and all(c.isalnum() or c in "-_./=:,@%+" for c in a):
            out.append(a)
        else:
            out.append("'" + a.replace("'", "'\\''") + "'")
    return " ".join(out)


def cmd_run(args):
    proj = project.Project(project.find_root())
    if not proj.is_backend:
        return run_tasks(["debug" if args.debug else "run"], args)
    # A server or a command runs on this JVM; what follows `--` is its command
    # line, not Gradle's.
    props = {}
    program_args, args.gradle_args = args.gradle_args, []
    if program_args:
        props["cn1.backend.args"] = _shell_quote(program_args)
    if args.debug:
        props["cn1.backend.jvmArgs"] = "-agentlib:jdwp=transport=dt_socket,server=y,suspend=y,address=*:5005"
    environment = server_environment(os.environ) if proj.kind == "server" else {}
    return run_tasks(["runBackend"], args, props, environment=environment)


def server_environment(environ):
    """What ``cn1 run`` adds for a server: the dev profile, unless CN1_PROFILE
    names one. A server's settings are its profile, and a template's server
    without one starts as a deployment and refuses the keys it ships with;
    dev needs nothing installed. The Maven edition's run-server.sh defaults
    to it the same way. ``cn1 build`` makes what is deployed and sets none."""
    return {} if environ.get("CN1_PROFILE", "").strip() else {"CN1_PROFILE": "dev"}


def cmd_build(args):
    proj = project.Project(project.find_root())
    if proj.is_backend:
        if args.target or args.local or args.release or args.open:
            raise project.ProjectError("a %s project builds one native executable for this machine; "
                                       "run cn1 build with no target" % proj.kind)
        status = run_tasks(["backendPackage"], args)
        if status == 0:
            built = proj.built_binary
            if built is None:
                raise project.ProjectError("the build reported success but wrote no executable in %s"
                                           % os.path.join(proj.build_dir, "build"))
            os.makedirs(os.path.dirname(proj.binary), exist_ok=True)
            shutil.copy2(built, proj.binary)
            print("Built %s" % os.path.relpath(proj.binary))
        return status
    if not args.target:
        raise project.ProjectError("name a target: %s" % ", ".join(sorted(BUILD_TARGETS)))
    cloud, local, release = BUILD_TARGETS[args.target]
    if args.local and args.release:
        raise project.ProjectError("--local and --release cannot be combined")
    if args.local:
        if not local:
            raise project.ProjectError("%s has no local build; drop --local to use the build server" % args.target)
        task = local
    elif args.release:
        if not release:
            raise project.ProjectError("%s has no separate release build" % args.target)
        task = release
    else:
        task = cloud
    props = {}
    if args.board:
        if not (args.target == "linux" and args.local):
            raise project.ProjectError("--board is for cn1 build linux --local")
        props["cn1.board"] = args.board
    if args.local and args.target in ("ios", "android"):
        # Never pop an IDE open from a command line build.
        props["codename1.open"] = "true" if args.open else "false"
    return run_tasks([task], args, props)


def cmd_device(args):
    # Builds for the board on this machine, installs it on the device over ssh
    # as a service, and follows its log.
    props = {"cn1.board": args.board, "cn1.device.host": args.host}
    if args.user:
        props["cn1.device.user"] = args.user
    return run_tasks(["cn1RunOnDevice"], args, props)


def cmd_install(args):
    return run_tasks(["resolvePythonPackages"], args)


def cmd_css(args):
    if project.Project(project.find_root()).is_backend:
        raise project.ProjectError("a server or command has no theme")
    return run_tasks(["cn1Css"], args)


def cmd_gradle(args):
    return run_tasks(list(args.tasks), args)


def cmd_clean(args):
    proj = project.Project(project.find_root())
    if os.path.isdir(proj.build_dir):
        shutil.rmtree(proj.build_dir)
        print("Removed %s" % proj.build_dir)
    return 0


def cmd_upgrade(args):
    java_home = jdk.install(update=True, quiet=args.quiet)
    gradle.install(quiet=args.quiet)
    print("JDK: %s" % java_home)
    return 0


def cmd_doctor(args):
    print("codenameone package: Codename One %s" % CODENAMEONE_VERSION)
    print("Python: %s" % sys.version.split()[0])
    print("Cache: %s" % home.root())
    configured = os.environ.get("CN1_JAVA_HOME")
    if configured:
        print("JDK: %s (CN1_JAVA_HOME, Java %s)" % (configured, jdk.java_release(configured)))
    else:
        installed = jdk._installed()
        print("JDK: %s" % (installed[-1][1] if installed else
                             "not downloaded yet (Temurin %d, on first build)" % jdk.FEATURE_RELEASE))
    g = gradle.gradle_home()
    print("Gradle: %s" % (g if os.path.isdir(g) else "not downloaded yet (%s, on first build)" % gradle.VERSION))
    if _repository():
        print("Extra repository: %s" % _repository())
    try:
        proj = project.Project(project.find_root())
    except project.ProjectError as e:
        print("Project: none (%s)" % e)
        return 0
    print("Project: %s (%s.%s, Codename One %s, main module %s)"
          % (proj.root, proj.package, proj.main_class, proj.codenameone_version, proj.main_module))
    return 0


def build_parser():
    p = argparse.ArgumentParser(prog="cn1", description="Build Codename One applications written in Python.")
    common = argparse.ArgumentParser(add_help=False)
    common.add_argument("-q", "--quiet", action="store_true", help="print errors only")
    common.add_argument("-P", dest="property", action="append", metavar="KEY=VALUE",
                        help="a Gradle property for this run, e.g. -Pcodename1.arg.<hint>=value")
    sub = p.add_subparsers(dest="command", metavar="command")
    sub.required = True

    s = sub.add_parser("new", parents=[common], help="create a project")
    s.add_argument("name", nargs="?")
    s.add_argument("--template", metavar="NAME",
                   help="a complete app with its server, written in Python: " + ", ".join(sorted(fullstack.TEMPLATES)))
    s.add_argument("--list-templates", action="store_true", help="list the --template choices")
    s.add_argument("--package", help="the Java package of the app id, com.example.<name> by default")
    s.add_argument("--directory", help="where to create it, ./<name> by default")
    s.add_argument("--kind", choices=project.KINDS, default="app",
                   help="app (mobile, desktop, web, embedded), server (Flask or FastAPI) or cli (a command)")
    s.set_defaults(func=cmd_new)

    s = sub.add_parser("run", parents=[common], help="run the app in the simulator")
    s.add_argument("--debug", action="store_true", help="wait for a Java debugger on port 5005")
    s.epilog = "For a server or command, arguments after -- are its command line."
    s.set_defaults(func=cmd_run)

    s = sub.add_parser("build", parents=[common], help="build for a platform")
    s.add_argument("target", nargs="?", choices=sorted(BUILD_TARGETS),
                   help="the platform of an app; a server or command builds for this machine")
    s.add_argument("--local", action="store_true",
                   help="build on this machine (Android Studio / Xcode project, or the web app)")
    s.add_argument("--release", action="store_true", help="an App Store build (ios)")
    s.add_argument("--open", action="store_true", help="open the generated IDE project (with --local)")
    s.add_argument("--board", help="an embedded board, e.g. rpi5 (with linux --local)")
    s.set_defaults(func=cmd_build)

    s = sub.add_parser("device", parents=[common],
                       help="build for an embedded Linux board, install it on the device and show its log")
    s.add_argument("--board", required=True, help="the board, e.g. rpi5")
    s.add_argument("--host", required=True, help="the device's host name or address")
    s.add_argument("--user", help="the ssh user on the device")
    s.set_defaults(func=cmd_device)

    for name, func, text in (("install", cmd_install, "download the PyPI packages pyproject.toml depends on"),
                             ("css", cmd_css, "compile css/theme.css"),
                             ("clean", cmd_clean, "remove the generated build in .cn1"),
                             ("upgrade", cmd_upgrade, "update the managed JDK to its current build"),
                             ("doctor", cmd_doctor, "show the JDK, Gradle and project cn1 uses")):
        s = sub.add_parser(name, parents=[common], help=text)
        s.set_defaults(func=func)

    s = sub.add_parser("gradle", parents=[common], help="run Gradle tasks of the generated build directly")
    s.add_argument("tasks", nargs="+")
    s.set_defaults(func=cmd_gradle)
    return p


def main(argv=None):
    parser = build_parser()
    args, extra = parser.parse_known_args(argv)
    if extra and args.command != "gradle":
        # Anything after `--` goes to Gradle unchanged.
        if extra[0] == "--":
            extra = extra[1:]
        else:
            parser.error("unrecognized arguments: " + " ".join(extra))
    args.gradle_args = extra
    if args.command == "gradle":
        # Gradle reads its own command line: a task option must stay right
        # after its task (`help --task cn1Css`), so pass it on as written.
        raw = list(sys.argv[1:] if argv is None else argv)
        args.tasks = raw[raw.index("gradle") + 1:]
        args.gradle_args = []
        args.property = None
    try:
        return args.func(args)
    except (project.ProjectError, download.DownloadError) as e:
        sys.stderr.write("cn1: %s\n" % e)
        return 1
    except KeyboardInterrupt:
        return 130


if __name__ == "__main__":
    sys.exit(main())
