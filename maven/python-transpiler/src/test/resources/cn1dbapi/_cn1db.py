"""Stands in for the backend bridge under CPython: enough of a server for test_pool.py.

As in the backend's ``Database``, a transaction belongs to the thread that began
it, any other waits for its end (here: fails at once), and one whose commit or
rollback failed is still open."""
import threading

fail = set()
opened = []
ran = []


class _Db:
    owner = None
    dead = False
    closed = False


def _use(db, op=None):
    if db.closed or db.dead:
        raise OSError("connection reset by server")
    if db.owner is not None and db.owner != threading.get_ident():
        raise AssertionError("waits forever for another thread's transaction")
    if op in fail:
        raise OSError(op + " refused")


def open(url):
    if "open" in fail:
        raise OSError("connection refused")
    opened.append(_Db())
    return opened[-1]


def dialect(db):
    return "postgresql"


def begin(db):
    _use(db, "begin")
    db.owner = threading.get_ident()


def commit(db):
    _use(db, "commit")
    db.owner = None


def rollback(db):
    _use(db, "rollback")
    db.owner = None


def close(db):
    db.closed = True
    db.owner = None


def run(db, sql, params, query):
    _use(db, "run")
    ran.append((db, sql))
    return (("one",), [(1,)], 0, 0, (None,)) if query else ((), [], 1, 0, ())
