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

"""The JDK the build runs on.

A Python developer should not have to know what a JDK is. ``cn1`` downloads
the current Eclipse Temurin build of one LTS release into its own cache,
verifies it against Adoptium's SHA-256, and uses it for every build. The
Adoptium API names the build; while that is down, Adoptium's GitHub releases
do. It never touches ``JAVA_HOME`` or a system JDK.

``CN1_JAVA_HOME`` points ``cn1`` at a JDK of your own instead (17 or newer:
the Python transpiler and Gradle both need it).
"""
import json
import os
import platform
import re
import subprocess
import sys
import urllib.parse

from . import download, home

# The LTS release builds run on: the current one. The simulator and the build
# tools support 17 through 25; one constant to bump.
FEATURE_RELEASE = 25
MINIMUM_RELEASE = 17

API = "https://api.adoptium.net/v3/assets/latest/%d/hotspot?image_type=jdk&vendor=eclipse&os=%s&architecture=%s"
RELEASES = "https://github.com/adoptium/temurin%d-binaries/releases"


def host_os():
    if sys.platform == "darwin":
        return "mac"
    if sys.platform.startswith("win"):
        return "windows"
    if sys.platform.startswith("linux"):
        return "linux"
    raise download.DownloadError("No JDK download for this operating system (%s); set CN1_JAVA_HOME "
                                 "to a JDK %d or newer" % (sys.platform, MINIMUM_RELEASE))


def host_arch():
    machine = platform.machine().lower()
    if machine in ("x86_64", "amd64", "x64"):
        return "x64"
    if machine in ("arm64", "aarch64"):
        return "aarch64"
    raise download.DownloadError("No JDK download for this processor (%s); set CN1_JAVA_HOME "
                                 "to a JDK %d or newer" % (machine, MINIMUM_RELEASE))


def java_executable(java_home):
    return os.path.join(java_home, "bin", "java.exe" if os.name == "nt" else "java")


def find_java_home(root):
    """The JDK home inside an unpacked archive: ``Contents/Home`` on macOS."""
    for dirpath, dirnames, _ in os.walk(root):
        if os.path.isfile(java_executable(dirpath)):
            return dirpath
        dirnames.sort()
    return None


def java_release(java_home):
    """The feature release of the JDK at ``java_home``, or None."""
    release = os.path.join(java_home, "release")
    if os.path.isfile(release):
        with open(release, encoding="utf-8", errors="replace") as f:
            m = re.search(r'^JAVA_VERSION="(\d+)(?:\.(\d+))?', f.read(), re.M)
        if m:
            major = int(m.group(1))
            return int(m.group(2)) if major == 1 and m.group(2) else major
    try:
        out = subprocess.run([java_executable(java_home), "-version"], capture_output=True, text=True).stderr
    except OSError:
        return None
    m = re.search(r'version "(\d+)(?:\.(\d+))?', out)
    if not m:
        return None
    major = int(m.group(1))
    return int(m.group(2)) if major == 1 and m.group(2) else major


def _version_key(name):
    # jdk-21.0.10+7 sorts after jdk-21.0.9+11.
    return [int(p) for p in re.findall(r"\d+", name)]


def _installed():
    base = home.path("jdk")
    if not os.path.isdir(base):
        return []
    found = []
    for name in sorted(os.listdir(base), key=_version_key):
        if name.startswith(".") or not name.startswith("jdk-%d" % FEATURE_RELEASE):
            continue
        java_home = find_java_home(os.path.join(base, name))
        if java_home:
            found.append((name, java_home))
    return found


def latest_release():
    """``(release_name, url, sha256)`` of the current build for this host."""
    try:
        return _release_from_api()
    except download.DownloadError as api_error:
        try:
            return _release_from_github()
        except download.DownloadError as e:
            raise download.DownloadError("%s; %s" % (api_error, e))


def _release_from_github():
    """The same build from the place the API links to.

    The API is one service in front of files that live on GitHub: when it is
    down, the latest release's tag gives the names of the archive and of the
    checksum Adoptium publishes beside it. Nothing new is trusted here: the
    API's own checksum is read from that same release (its digest, metadata
    or checksum file), so either way the archive and its SHA-256 come from it.
    """
    releases = RELEASES % FEATURE_RELEASE
    tag = urllib.parse.unquote(download.redirect_target(releases + "/latest").rstrip("/").rsplit("/", 1)[-1])
    m = re.match(r"jdk-(%d[0-9.]*\+[0-9]+)$" % FEATURE_RELEASE, tag)
    if not m:
        raise download.DownloadError("%s/latest names no JDK %d release: %s" % (releases, FEATURE_RELEASE, tag))
    url = "%s/download/%s/OpenJDK%dU-jdk_%s_%s_hotspot_%s.%s" % (
        releases, urllib.parse.quote(tag), FEATURE_RELEASE, host_arch(), host_os(),
        m.group(1).replace("+", "_"), "zip" if host_os() == "windows" else "tar.gz")
    checksum = re.match(r"[0-9a-fA-F]{64}\b", download.read_text(url + ".sha256.txt"))
    if not checksum:
        raise download.DownloadError("%s.sha256.txt has no SHA-256" % url)
    return tag, url, checksum.group(0)


def _release_from_api():
    url = API % (FEATURE_RELEASE, host_os(), host_arch())
    try:
        assets = json.loads(download.read_text(url))
    except ValueError as e:
        raise download.DownloadError("Could not read %s: %s" % (url, e))
    if not assets:
        raise download.DownloadError("Adoptium lists no JDK %d for %s/%s"
                                     % (FEATURE_RELEASE, host_os(), host_arch()))
    try:
        package = assets[0]["binary"]["package"]
        return assets[0]["release_name"], package["link"], package["checksum"]
    except (KeyError, TypeError, IndexError) as e:
        raise download.DownloadError("Unexpected answer from %s: %r" % (url, e))


def install(update=False, quiet=False):
    """Returns the managed JDK's home, downloading it the first time.

    With ``update``, asks Adoptium for the current build and installs it if
    it is newer than what is in the cache.
    """
    have = _installed()
    if have and not update:
        return have[-1][1]
    with home.lock("jdk-install"):
        return _install(update, quiet)


def _install(update, quiet):
    # Read again under the lock: another cn1 may have installed it meanwhile.
    have = _installed()
    if have and not update:
        return have[-1][1]
    name, url, sha256 = latest_release()
    for installed_name, java_home in have:
        if installed_name == name:
            return java_home
    dest = os.path.join(home.path("jdk"), name)
    archive = download.fetch(url, home.path("downloads"), sha256, label="JDK " + name, quiet=quiet)
    try:
        download.extract(archive, dest)
    finally:
        os.remove(archive)
    java_home = find_java_home(dest)
    if not java_home:
        raise download.DownloadError("The JDK archive %s has no bin/java" % url)
    return java_home


def resolve(update=False, quiet=False):
    """The JDK builds use: ``CN1_JAVA_HOME``, else the managed one."""
    configured = os.environ.get("CN1_JAVA_HOME")
    if configured:
        release = java_release(configured)
        if release is None:
            raise download.DownloadError("CN1_JAVA_HOME=%s is not a JDK" % configured)
        if release < MINIMUM_RELEASE:
            raise download.DownloadError("CN1_JAVA_HOME=%s is Java %d; Codename One needs %d or newer"
                                         % (configured, release, MINIMUM_RELEASE))
        return configured
    return install(update=update, quiet=quiet)
