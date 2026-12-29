# Copyright (c) 2026, Codename One and/or its affiliates.
#
# Permission is hereby granted, free of charge, to any person obtaining a copy
# of this software and associated documentation files (the "Software"), to
# deal in the Software without restriction, including without limitation the
# rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
# sell copies of the Software, and to permit persons to whom the Software is
# furnished to do so.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
# FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
# IN THE SOFTWARE.
#
"""Runs the server under CPython with Flask's test client.

The token signing and the stores' HTTP client are Codename One's Java (the
backend's crypto and ``Web``), imported under
``java.`` as Codename One does; ``scripts/python-backend/javabridge.py``
starts a JVM in the process for them (``pip install JPype1``). The jars
come from ``SKIRMISH_CLASSPATH`` (colon separated), else from the Maven
repository in ``M2_REPO`` (default ``~/.m2/repository``)::

    M2_REPO=... pytest scripts/skirmish/python-backend/tests

``CN1_TEST_DATABASE_URL`` runs them against a real database instead of
SQLite in memory, written as the Java server takes it
(``postgres://cn1:secret@localhost:5432/cn1?sslmode=disable`` or
``mysql://...``); it needs ``psycopg2-binary`` or ``PyMySQL``.

Every test starts from an empty database with the demo accounts seeded, as
each Java test class starts from a new application.
"""
import os
import sys

import pytest

HERE = os.path.dirname(os.path.abspath(__file__))
SERVER = os.path.dirname(HERE)
SKIRMISH = os.path.dirname(SERVER)
REPO = os.path.dirname(os.path.dirname(SKIRMISH))

sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(SERVER, "src"))
sys.path.insert(0, os.path.join(REPO, "scripts", "python-backend"))

os.environ["CN1_PROFILE"] = "test"

import javabridge  # noqa: E402


def _classpath():
    given = os.environ.get("SKIRMISH_CLASSPATH")
    if given:
        return given.split(os.pathsep)
    m2 = os.environ.get("M2_REPO", os.path.expanduser("~/.m2/repository"))
    # The rules are the app's own shared module: the build's jar when there
    # is one, else the one in the repository.
    shared = os.path.join(SKIRMISH, "shared", "target", "skirmish-shared-1.0-SNAPSHOT.jar")
    if not os.path.exists(shared):
        shared = javabridge.maven_jar(m2, "com.codenameone.examples.skirmish", "skirmish-shared", "1.0-SNAPSHOT")
    # The backend signs tokens and calls the stores; the app kit sends push.
    return [shared,
            javabridge.maven_jar(m2, "com.codenameone", "codenameone-core", "8.0-SNAPSHOT"),
            javabridge.maven_jar(m2, "com.codenameone", "codenameone-backend", "8.0-SNAPSHOT"),
            javabridge.maven_jar(m2, "com.codenameone", "cn1-app-kit-backend", "8.0-SNAPSHOT")]


javabridge.install(_classpath())

from skirmish import config  # noqa: E402

# Tokens are minted outside a request, so the issuer is fixed to what the
# test client's requests carry as their Host.
config.set_for_tests("cn1.security.authorizationserver.issuer", "http://localhost")
if os.environ.get("CN1_TEST_DATABASE_URL"):
    config.set_for_tests("cn1.datasource.url", os.environ["CN1_TEST_DATABASE_URL"])

from skirmish import db, web  # noqa: E402
from skirmish.game import challenges, rooms  # noqa: E402
from skirmish.app import create_app, seed_demo, seed_official  # noqa: E402


@pytest.fixture(scope="session")
def app():
    return create_app()


@pytest.fixture(autouse=True)
def fresh(app):
    db.reset_for_tests()
    web.reset_for_tests()
    rooms.reset_for_tests()
    challenges.reset_for_tests()
    seed_official()
    seed_demo()
    yield


@pytest.fixture(autouse=True)
def no_session_under_the_room_lock(monkeypatch):
    """A request may have the only connection and be waiting for that lock."""
    session = db.session

    def checked():
        assert not rooms._lock._is_owned(), "a database session opened with the room lock held"
        return session()

    monkeypatch.setattr(db, "session", checked)


@pytest.fixture
def client(app):
    return app.test_client()
