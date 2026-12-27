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
"""The database: one engine for the process, a session per request.

``cn1.datasource.url`` (``DATABASE_URL`` in production) names it as the
Java server takes it: ``:memory:`` for the test and dev profiles, a file
path for SQLite, or a ``postgresql://`` / ``mysql://`` URL. An in-memory
database must be one connection for every session, and sessions on two
threads must take it in turn, or one's rollback undoes the other's work: a
pool of one says both.
"""
import sys
import threading

from sqlalchemy import create_engine
from sqlalchemy.orm import Session
from sqlalchemy.pool import QueuePool

from parley import config
from parley.domain import Base

_engine = [None]


def url_of(value):
    v = (value or "").strip()
    if v == "" or v == ":memory:":
        return "sqlite://"
    if "://" not in v:
        return "sqlite:///" + v
    if sys.implementation.name == "codenameone":
        # The backend's own drivers read the Java server's URL as it is,
        # sslmode included.
        return v
    # CPython's SQLAlchemy needs a driver: psycopg2 and PyMySQL, and the
    # Java URL's "postgres" scheme spelled out. PyMySQL takes no sslmode.
    scheme, rest = v.split("://", 1)
    if scheme in ("postgres", "postgresql"):
        return "postgresql+psycopg2://" + rest
    if scheme in ("mysql", "mariadb"):
        base, _, query = rest.partition("?")
        kept = [q for q in query.split("&") if q and not q.startswith("sslmode=")]
        return "mysql+pymysql://" + base + ("?" + "&".join(kept) if kept else "")
    return v


def engine():
    if _engine[0] is None:
        url = url_of(config.get("cn1.datasource.url"))
        if url.startswith("sqlite"):
            e = create_engine(url, poolclass=QueuePool, pool_size=1, max_overflow=0,
                              connect_args={"check_same_thread": False})
        else:
            e = create_engine(url)
        Base.metadata.create_all(e)
        _engine[0] = e
    return _engine[0]


def reset_for_tests():
    """Drops every row: a fresh database for the next test."""
    e = engine()
    Base.metadata.drop_all(e)
    Base.metadata.create_all(e)


def session():
    return Session(engine())


def hold(s, model, key):
    """The Java repositories' hold: an update that sets the key column to
    itself. It answers 0 when the row is gone and otherwise keeps the row
    locked until the transaction ends."""
    from sqlalchemy import update
    column = list(model.__table__.primary_key.columns)[0]
    return s.execute(update(model).where(column == key).values({column.name: key})).rowcount


# SQLite here is one shared connection, so two transactions on
# two threads would interleave on it: a request's reads would see another's
# uncommitted rows and both would pass a check (a slot, a card cap) that only
# one should. SQLite's own lock serializes writers on a file of its own; this
# does the same for the one connection. PostgreSQL and MySQL lock rows.
_sqlite = threading.Lock()


def begin_exclusive():
    """Takes the SQLite writer's turn; answers whether one was taken, to
    hand to ``end_exclusive``."""
    if engine().url.get_backend_name() != "sqlite":
        return False
    _sqlite.acquire()
    return True


def end_exclusive(taken):
    if taken:
        _sqlite.release()
