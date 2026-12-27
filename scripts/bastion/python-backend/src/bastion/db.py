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

from sqlalchemy import create_engine, text
from sqlalchemy.orm import Session
from sqlalchemy.pool import QueuePool

from bastion import config
from bastion.domain import Base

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


# SQLite here is one shared connection, so two transactions on
# two threads would interleave on it: a request's reads would see another's
# uncommitted rows and both would pass a check (the account cap, the audit
# chain's head) that only one should. SQLite's own lock serializes writers
# on a file of its own; this does the same for the one connection.
_sqlite = threading.Lock()


def begin_exclusive():
    """Takes the SQLite writer's turn; answers whether one was taken, to
    hand to ``end_exclusive``. PostgreSQL and MySQL lock rows themselves."""
    if engine().url.get_backend_name() != "sqlite":
        return False
    _sqlite.acquire()
    return True


def end_exclusive(taken):
    if taken:
        _sqlite.release()


def isolation_level(query):
    """``IsolationCheck.level``: MySQL's ``@@transaction_isolation``, or
    ``@@tx_isolation`` on a server that knows only the old name (MariaDB)."""
    try:
        return query("SELECT @@transaction_isolation AS level")
    except Exception:  # noqa: BLE001 - "unknown system variable", in each driver's words
        return query("SELECT @@tx_isolation AS level")


def check_isolation():
    """``IsolationCheck.check``: refuses to start on a MySQL server at
    REPEATABLE READ, its default. The ledger, the audit chain and the order
    book serialize writers on one row and then read what the writer before
    them committed; at REPEATABLE READ InnoDB answers from a snapshot older
    than the lock. PostgreSQL reads committed by default; SQLite serializes."""
    e = engine()
    if e.dialect.name != "mysql":
        return

    def query(sql):
        with e.connect() as c:
            return c.execute(text(sql)).scalar()
    level = isolation_level(query)
    if str(level) != "READ-COMMITTED":
        raise RuntimeError("Bastion needs MySQL at READ COMMITTED, and this server runs at %s: SET GLOBAL "
                           "transaction_isolation = 'READ-COMMITTED' (see IsolationCheck)" % level)
