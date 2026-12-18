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

"""Runs the server under CPython with Flask's test client.

The token signing, the key checks and the stores' HTTP client are Codename
One's Java (the backend's crypto and ``Web``), imported under ``java.`` as
Codename One does; ``scripts/python-backend/javabridge.py`` starts a JVM in
the process for them (``pip install JPype1``). The jars come from
``PARLEY_CLASSPATH`` (colon separated), else from the Maven repository in
``M2_REPO`` (default ``~/.m2/repository``)::

    M2_REPO=... pytest scripts/parley/python-backend/tests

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
PARLEY = os.path.dirname(SERVER)
REPO = os.path.dirname(os.path.dirname(PARLEY))

sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(SERVER, "src"))
sys.path.insert(0, os.path.join(REPO, "scripts", "python-backend"))

os.environ["CN1_PROFILE"] = "test"

import javabridge  # noqa: E402


def _classpath():
    given = os.environ.get("PARLEY_CLASSPATH")
    if given:
        return given.split(os.pathsep)
    m2 = os.environ.get("M2_REPO", os.path.expanduser("~/.m2/repository"))
    # The backend signs tokens and checks keys; the app kit sends push.
    return [javabridge.maven_jar(m2, "com.codenameone", "codenameone-core", "8.0-SNAPSHOT"),
            javabridge.maven_jar(m2, "com.codenameone", "codenameone-backend", "8.0-SNAPSHOT"),
            javabridge.maven_jar(m2, "com.codenameone", "cn1-app-kit-backend", "8.0-SNAPSHOT")]


javabridge.install(_classpath())

from parley import config  # noqa: E402

# Tokens are minted outside a request, so the issuer is fixed to what the
# test client's requests carry as their Host.
config.set_for_tests("cn1.security.authorizationserver.issuer", "http://localhost")
if os.environ.get("CN1_TEST_DATABASE_URL"):
    config.set_for_tests("cn1.datasource.url", os.environ["CN1_TEST_DATABASE_URL"])

from parley import db, services, web  # noqa: E402
from parley.app import create_app, seed_demo  # noqa: E402
from parley.bridge import bridges  # noqa: E402
from parley.chat import demo_bot, relays  # noqa: E402
from parley.device import devices  # noqa: E402
from parley.live import live_hub  # noqa: E402


@pytest.fixture(scope="session")
def app():
    return create_app()


@pytest.fixture(autouse=True)
def fresh(app):
    db.reset_for_tests()
    web.reset_for_tests()
    services.reset_for_tests()
    live_hub.reset_for_tests()
    devices.reset_for_tests()
    relays.reset_for_tests()
    bridges.reset_for_tests()
    demo_bot.reset_for_tests()
    bridges.register()
    demo_bot.register()
    seed_demo()
    yield


@pytest.fixture
def client(app):
    return app.test_client()
