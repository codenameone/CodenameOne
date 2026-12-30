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

from fieldline import config
from fieldline.domain import Base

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
            # What another request stored while this one waited for a row must be
            # seen after the wait. MySQL shows the data as it was before it otherwise.
            e = create_engine(url, isolation_level="READ COMMITTED")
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


# SQLite here is one connection. A request that has it and then waits for the
# planner's lock would hold up the request that has the lock and needs the
# connection, so each takes this before either. PostgreSQL and MySQL have a
# connection for each.
_sqlite = threading.Lock()
_turn_of = [None]


def begin_exclusive():
    """Takes the request's turn on SQLite; answers whether one was taken, to
    hand to ``end_exclusive``."""
    if engine().url.get_backend_name() != "sqlite":
        return False
    _sqlite.acquire()
    _turn_of[0] = threading.get_ident()
    return True


def end_exclusive(taken):
    if taken:
        _turn_of[0] = None
        _sqlite.release()


def while_away(s, call):
    """Answers ``call()``, a request to another service, with ``s`` committed
    and no connection or turn kept from the other requests meanwhile: a
    model may take a minute to answer."""
    s.commit()
    taken = _turn_of[0] == threading.get_ident()
    end_exclusive(taken)
    try:
        return call()
    finally:
        if taken:
            begin_exclusive()
