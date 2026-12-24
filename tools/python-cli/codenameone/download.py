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

"""Verified downloads and safe archive extraction.

Everything the ``cn1`` command fetches -- the JDK, Gradle -- comes through
here: downloaded to a temporary file beside its destination, checked against
a SHA-256 published by the same vendor, and only then unpacked. An archive
member that would land outside the destination directory (an absolute path,
``..``, or a link pointing out) fails the extraction instead of being written.
"""
import hashlib
import os
import shutil
import sys
import tarfile
import tempfile
import urllib.request
import zipfile

USER_AGENT = "codenameone-python-cli"


class DownloadError(Exception):
    pass


def open_url(url, timeout=60):
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    return urllib.request.urlopen(request, timeout=timeout)


def read_text(url):
    try:
        with open_url(url) as response:
            return response.read().decode("utf-8")
    except (OSError, ValueError) as e:
        raise DownloadError("Could not read %s: %s" % (url, e))


def redirect_target(url):
    """The address ``url`` leads to once its redirects are followed."""
    try:
        with open_url(url) as response:
            return response.geturl()
    except (OSError, ValueError) as e:
        raise DownloadError("Could not read %s: %s" % (url, e))


def fetch(url, dest_dir, sha256=None, label=None, quiet=False):
    """Downloads ``url`` into ``dest_dir`` and returns the file's path.

    ``sha256``, when given, must match or the file is deleted and
    DownloadError raised.
    """
    os.makedirs(dest_dir, exist_ok=True)
    name = url.rstrip("/").rsplit("/", 1)[-1] or "download"
    target = os.path.join(dest_dir, name)
    fd, partial = tempfile.mkstemp(prefix=".partial-", dir=dest_dir)
    digest = hashlib.sha256()
    try:
        with os.fdopen(fd, "wb") as out, open_url(url) as response:
            total = int(response.headers.get("Content-Length") or 0)
            done = 0
            last = -1
            while True:
                chunk = response.read(1 << 16)
                if not chunk:
                    break
                out.write(chunk)
                digest.update(chunk)
                done += len(chunk)
                if not quiet and total:
                    pct = done * 100 // total
                    if pct != last and pct % 5 == 0:
                        last = pct
                        sys.stderr.write("\rDownloading %s: %d%%" % (label or name, pct))
                        sys.stderr.flush()
        if not quiet and total:
            sys.stderr.write("\n")
        if sha256 and digest.hexdigest().lower() != sha256.strip().lower():
            raise DownloadError("Checksum mismatch for %s: expected %s, got %s"
                                % (url, sha256, digest.hexdigest()))
        os.replace(partial, target)
        partial = None
        return target
    except OSError as e:
        raise DownloadError("Cannot download %s: %s" % (url, e))
    finally:
        if partial and os.path.exists(partial):
            os.remove(partial)


def _inside(root, path):
    root = os.path.realpath(root)
    path = os.path.realpath(path)
    return path == root or path.startswith(root + os.sep)


def extract(archive, dest_dir):
    """Unpacks a .zip or .tar.gz into ``dest_dir`` (created fresh).

    Unpacks into a sibling temporary directory first, so an interrupted
    extraction never leaves a half-written ``dest_dir`` behind.
    """
    parent = os.path.dirname(os.path.abspath(dest_dir))
    os.makedirs(parent, exist_ok=True)
    work = tempfile.mkdtemp(prefix=".extract-", dir=parent)
    try:
        try:
            if archive.endswith(".zip"):
                _extract_zip(archive, work)
            else:
                _extract_tar(archive, work)
        except (tarfile.TarError, zipfile.BadZipFile, EOFError, OSError) as e:
            raise DownloadError("Could not unpack %s: %s" % (os.path.basename(archive), e))
        if os.path.exists(dest_dir):
            shutil.rmtree(dest_dir)
        os.replace(work, dest_dir)
        work = None
    finally:
        if work and os.path.exists(work):
            shutil.rmtree(work, ignore_errors=True)
    return dest_dir


def _extract_zip(archive, dest):
    with zipfile.ZipFile(archive) as z:
        for info in z.infolist():
            target = os.path.join(dest, info.filename)
            if os.path.isabs(info.filename) or not _inside(dest, target):
                raise DownloadError("Refusing archive entry outside the destination: " + info.filename)
            z.extract(info, dest)
            # zipfile drops the Unix mode; Gradle's launcher needs its exec bit.
            mode = (info.external_attr >> 16) & 0o777
            if mode and not info.is_dir():
                os.chmod(target, mode)


def _extract_tar(archive, dest):
    with tarfile.open(archive, "r:*") as t:
        members = t.getmembers()
        for m in members:
            target = os.path.join(dest, m.name)
            if os.path.isabs(m.name) or not _inside(dest, target):
                raise DownloadError("Refusing archive entry outside the destination: " + m.name)
            if m.issym() or m.islnk():
                link = m.linkname if m.issym() else os.path.join(dest, m.linkname)
                resolved = os.path.join(os.path.dirname(target), link) if m.issym() else link
                if os.path.isabs(m.linkname) or not _inside(dest, resolved):
                    raise DownloadError("Refusing link outside the destination: %s -> %s"
                                        % (m.name, m.linkname))
            elif not (m.isfile() or m.isdir()):
                raise DownloadError("Refusing special archive entry: " + m.name)
        # One member at a time, each checked against what is on disk by then:
        # a link an earlier member made can redirect a later path, which the
        # name checks above cannot see. tarfile's data filter, where Python has
        # it, checks the same thing again.
        for m in members:
            target = os.path.join(dest, m.name)
            parent = os.path.dirname(target)
            if not _inside(dest, parent):
                raise DownloadError("Refusing archive entry outside the destination: " + m.name)
            # A link an earlier member left at this very path would be written
            # through (a chain of links can point it anywhere): an archive of
            # a JDK or Gradle never writes one entry over another.
            if os.path.islink(target) or not _inside(dest, target):
                raise DownloadError("Refusing archive entry written through a link: " + m.name)
            if m.issym():
                if not _inside(dest, os.path.join(parent, m.linkname)):
                    raise DownloadError("Refusing link outside the destination: %s -> %s"
                                        % (m.name, m.linkname))
            if hasattr(tarfile, "data_filter"):
                t.extract(m, dest, filter="data")
            else:
                t.extract(m, dest)
