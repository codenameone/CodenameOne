"""How the bundled SQLAlchemy hands out connections when something fails; run by
Cn1DbApiTest under CPython, with _cn1db.py as the server."""
import sqlite3
import sys
import tempfile
import threading

sys.path.insert(0, sys.argv[1] + "/..")
sys.path.insert(0, sys.argv[2])
import _cn1db as server  # noqa: E402
import sqlalchemy as sa  # noqa: E402
from sqlalchemy import exc  # noqa: E402
from sqlalchemy.orm import Session  # noqa: E402
from sqlalchemy.pool import NullPool, StaticPool  # noqa: E402

# The engine passes no check_same_thread: on the device there is no such check.
_connect = sqlite3.connect
MODES = hasattr(sqlite3, "LEGACY_TRANSACTION_CONTROL")


class Before312(sqlite3.Connection):
    """The device's sqlite3 has autocommit, CPython's only from 3.12."""
    autocommit = -1


sqlite3.connect = lambda *a: _connect(*a, check_same_thread=False,
                                      factory=sqlite3.Connection if MODES else Before312)

failures = []
ONE = sa.text("select 1")
PUT = sa.text("insert into x values (1)")


def check(label, got, want):
    if got != want:
        failures.append("%s: got %r, want %r" % (label, got, want))


def attempt(f):
    try:
        return f()
    except BaseException as e:
        return ("exc." if isinstance(e, exc.DBAPIError) else "") + type(e).__name__


def elsewhere(f):
    """What f answers, or the name of what it raises, on another thread."""
    out = []
    t = threading.Thread(target=lambda: out.append(attempt(f)))
    t.start()
    t.join(20)
    return out[0] if out else "still waiting"


def pg(**kw):
    return sa.create_engine("postgresql://h/d", pool_timeout=0.2, **kw)


def moves_on(engine, op):
    """A connection whose commit or rollback failed goes on, on another thread."""
    c = engine.connect()
    c.execute(PUT)
    check(op, failing(op, getattr(c, op)), "exc.OperationalError")
    check(op + ", another's", elsewhere(lambda: one(engine)), 1)
    check(op + ", its own", elsewhere(lambda: c.execute(ONE).scalar()), 1)


def one_of(engine, sql):
    with engine.connect() as c:
        return c.execute(sa.text(sql)).scalar()


def one(engine):
    return one_of(engine, "select 1")


def failing(op, f):
    server.fail.add(op)
    try:
        return attempt(f)
    finally:
        server.fail.clear()


# A connection whose commit or rollback failed is closed, not handed on, and
# its place in the pool is free again.
for op in ("commit", "rollback"):
    e = pg(pool_size=1, max_overflow=0)

    def use():
        with Session(e) as s:
            s.execute(PUT)
            getattr(s, op)()

    check(op + " failing", failing(op, use), "exc.OperationalError")
    check("after a failed " + op, elsewhere(lambda: one(e)), 1)

e = pg(pool_size=1, max_overflow=0)


def block():
    with e.begin() as c:
        c.execute(PUT)


for i in range(3):
    check("begin() with a failing commit", failing("commit", block), "exc.OperationalError")
check("after begin()", elsewhere(lambda: one(e)), 1)
check("refused", failing("open", lambda: pg().connect()), "exc.OperationalError")

# The limit, and a place coming free.
held = e.connect()
check("limit", elsewhere(lambda: one(e)), "TimeoutError")
held.close()
check("free again", elsewhere(lambda: one(e)), 1)

for op in ("commit", "rollback"):
    moves_on(pg(), op)
    moves_on(pg(poolclass=StaticPool), op)

# Connections idle over a server restart are replaced where they are used.
for kw in ({}, {"poolclass": StaticPool}):
    e = pg(**kw)
    one(e)
    for db in server.opened:
        db.dead = True
    check("after a restart", one(e), 1)
    for db in server.opened:
        db.dead = True

    def create():
        with e.begin() as c:
            c.execute(sa.text("create table y (a int)"))

    check("create on a dead one", attempt(create), "exc.OperationalError")
    check("create again", attempt(create), None)

# The server being away while a connection reopens is not the end of it.
for db in server.opened:
    db.dead = True
check("still away", failing("open", lambda: one(e)), "exc.OperationalError")
check("back", one(e), 1)

# A session that is not closed after its rollback failed has no connection either.
e = pg(pool_size=1, max_overflow=0)
s = Session(e)
s.execute(PUT)
check("rollback fails", failing("rollback", s.rollback), "exc.OperationalError")
check("not closed", elsewhere(lambda: one(e)), 1)

# pool_size=0 is no limit, and the connections are kept; NullPool keeps none.
for kw, kept in (({"pool_size": 0}, 1), ({"poolclass": NullPool}, 2)):
    e = pg(**kw)
    before = len(server.opened)
    one(e)
    one(e)
    check("kept %r" % kw, len(server.opened) - before, kept)

# Each thread compiles for its own engine's dialect, whatever others do meanwhile.
sa._push(pg().dialect)
check("another thread's dialect", elsewhere(lambda: sa._current().name), "sqlite")
check("this one's", sa._current().name, "postgresql")
sa._pop()
check("no entry left", sa._active, {})

# A pooled connection lent out over dispose() is closed when it comes back.
e = pg(pool_size=1, max_overflow=0)
c = e.connect()
c.execute(PUT)
lent = server.opened[-1]
e.dispose()
c.commit()
check("still good", lent.closed, False)
c.close()
check("closed on return", lent.closed, True)
check("a new one", elsewhere(lambda: one(e)), 1)

# SQLite: a session goes on with its own transaction on another thread.
e = sa.create_engine("sqlite://", pool_timeout=0.3)
with e.begin() as c:
    c.execute(sa.text("create table x (a int)"))
c = e.connect()
c.execute(PUT)
check("moved", elsewhere(lambda: c.execute(sa.text("select count(*) from x")).scalar()), 1)
check("not moved", elsewhere(lambda: one(e)), "TimeoutError")

# raw_connection() waits for the transaction, and does not end it.
check("raw waits", elsewhere(lambda: e.raw_connection().close()), "TimeoutError")
c.commit()
check("kept", c.execute(sa.text("select count(*) from x")).scalar(), 1)
raw = e.raw_connection()
check("driver's own API", raw.execute("select count(*) from x").fetchone(), (1,))
check("inner", one(e), 1)
check("raw holds", elsewhere(lambda: one(e)), "TimeoutError")
raw.close()
check("raw closed", elsewhere(lambda: one(e)), 1)


def raw_mode(name, mode, *sql):
    """Rows of x that a raw connection in this mode keeps without a commit, and
    then a session that rolls back."""
    kept = []
    e = sa.create_engine("sqlite://", pool_timeout=0.3)
    with e.begin() as c:
        c.execute(sa.text("create table x (a int)"))
    raw = e.raw_connection()
    setattr(raw, name, mode)
    check(name + " reads back", getattr(raw, name), mode)
    for q in sql:
        raw.execute(q)
    raw.close()
    kept.append(elsewhere(lambda: one_of(e, "select count(*) from x")))
    with e.connect() as other:
        other.execute(PUT)
        other.rollback()
    kept.append(elsewhere(lambda: one_of(e, "select count(*) from x")))
    return kept


WRITE = "insert into x values (7)"
check("isolation_level None", raw_mode("isolation_level", None, WRITE), [1, 1])
check("isolation_level None, own begin", raw_mode("isolation_level", None, "begin", WRITE), [0, 0])
if MODES:
    check("autocommit True", raw_mode("autocommit", True, WRITE), [1, 1])
    check("autocommit True, own begin", raw_mode("autocommit", True, "begin", WRITE), [0, 0])
    check("autocommit False", raw_mode("autocommit", False, WRITE), [0, 0])
    check("autocommit False, own end", raw_mode("autocommit", False, "commit"), [0, 0])

# Two on one thread, closed in the order they were opened.
mine = sa.create_engine("sqlite://", pool_timeout=0.3)
raw = mine.raw_connection()
raw.isolation_level = None
raw.row_factory = lambda cursor, row: "mine"
inner = mine.raw_connection()
raw.close()
check("goes on in the mode", inner.isolation_level, None)
inner.close()
raw = mine.raw_connection()
check("mode after both", raw.isolation_level is None, False)
check("row factory after both", raw.row_factory, None)
raw.close()

# Two threads that share a StaticPool's, closed at the same moment.
both = sa.create_engine("sqlite://", poolclass=StaticPool)
raws = [both.raw_connection(), both.raw_connection()]
raws[0].isolation_level = None
meet = threading.Barrier(2)
unhold = sa._Lent.unhold
closed = []


def together(self):
    meet.wait(5)
    unhold(self)


sa._Lent.unhold = together
closers = [threading.Thread(target=lambda r=r: closed.append(attempt(r.close))) for r in raws]
for t in closers:
    t.start()
for t in closers:
    t.join(20)
sa._Lent.unhold = unhold
check("both met and closed", closed, [None, None])
raw = both.raw_connection()
check("mode after both at once", raw.isolation_level is None, False)
raw.close()



class Paused:
    """The driver's connection, whose first call of ``name`` stops before it starts."""

    def __init__(self, dbapi, name):
        self._dbapi = dbapi
        self._name = name
        self.reached = threading.Event()
        self.go = threading.Event()

    def __getattr__(self, name):
        if name == self._name and not self.reached.is_set():
            self.reached.set()
            self.go.wait(20)
        return getattr(self._dbapi, name)


def overtaken(opened, name, slow, quick):
    """What a third thread gets while ``slow`` has begun to use the turn that it
    shares with ``quick``, and ``quick`` has finished; and once both have."""
    e = sa.create_engine("sqlite://", pool_timeout=0.3)
    with e.begin() as c:
        c.execute(sa.text("create table x (a int)"))
    pair = [opened(e), opened(e)]
    slot = pair[0]._slot
    paused = slot.dbapi = Paused(slot.dbapi, name)
    out = []
    t = threading.Thread(target=lambda: out.append(attempt(lambda: slow(pair[0]))))
    t.start()
    check("reached " + name, paused.reached.wait(20), True)
    check("the quick one", elsewhere(lambda: quick(pair[1])), None)

    def write():
        with e.begin() as c:
            c.execute(PUT)

    got = [elsewhere(write)]
    paused.go.set()
    t.join(20)
    check("the slow one", out, [None])
    for c in pair:
        c.close()
    return got + [elsewhere(write), elsewhere(lambda: one_of(e, "select count(*) from x"))]


def opened_raw(e):
    raw = e.raw_connection()
    raw.execute(WRITE)
    return raw


def opened_connection(e):
    c = e.connect()
    c.execute(PUT)
    return c


# Whoever uses a turn keeps it until done: a rollback that starts late would
# undo the next one's work, and a statement would run in its transaction.
LATE = ["TimeoutError", None, 1]
check("raw close", overtaken(opened_raw, "rollback", lambda c: c.close(), lambda c: c.close()), LATE)
check("rollback", overtaken(opened_connection, "rollback", lambda c: c.rollback(), lambda c: c.close()), LATE)
check("commit", overtaken(opened_connection, "commit", lambda c: c.commit(), lambda c: c.rollback()), LATE)
check("statement", overtaken(opened_connection, "cursor", lambda c: c.execute(ONE) and None,
                             lambda c: c.rollback()), LATE)

# One whose user closed the driver's connection is not handed out again.
for made in (mine, pg(pool_size=2)):
    kept = made.connect()
    kept.execute(ONE)
    kept.close()
    raw = made.raw_connection()
    raw.driver_connection.close()
    check("closed twice", attempt(raw.close), None)
    check("after a closed one", [elsewhere(lambda: one(made)) for _ in range(3)], [1, 1, 1])
    check("and here", one(made), 1)

served = pg()
raw = served.raw_connection()
check("a server has no autocommit", attempt(lambda: setattr(raw, "autocommit", True)), "AttributeError")
check("nor isolation_level", attempt(lambda: setattr(raw, "isolation_level", None)), "AttributeError")
raw.close()

# dispose() leaves a connection to whoever has it, and holds up nobody.
c.execute(ONE)
e.dispose()
check("reader after dispose", c.execute(sa.text("select count(*) from x")).scalar(), 1)
driver = c._slot.dbapi
c.close()
check("the last user closes", attempt(lambda: driver.execute("select 1")), "ProgrammingError")
check("after dispose", elsewhere(lambda: one(e)), 1)

with tempfile.TemporaryDirectory() as tmp:
    e = sa.create_engine("sqlite:///" + tmp + "/x.db", pool_timeout=0.3)
    with e.begin() as c:
        c.execute(sa.text("create table x (a int)"))
    s = Session(e)
    s.execute(PUT)
    elsewhere(e.dispose)
    s.commit()
    s.close()
    check("commit after dispose", one_of(e, "select count(*) from x"), 1)

    raw = e.raw_connection()
    e.dispose()
    check("beside a raw one", elsewhere(lambda: one(e)), 1)
    raw.close()
    check("after the raw one", elsewhere(lambda: one(e)), 1)
    check("and here", one(e), 1)
    e.dispose()

# The isolation level is the connection's, so one that replaces another gets it too.
LEVEL = "SET SESSION CHARACTERISTICS AS TRANSACTION ISOLATION LEVEL READ COMMITTED"
e = pg(isolation_level="read_committed")
del server.ran[:]
check("isolation", one(e), 1)
check("set first", [sql for db, sql in server.ran], [LEVEL, "select 1"])
server.opened[-1].dead = True
del server.ran[:]
check("isolation after a restart", one(e), 1)
check("set again", [sql for db, sql in server.ran], [LEVEL, "select 1"])
e.dispose()
del server.ran[:]
check("no level", one(pg()), 1)
check("none set", [sql for db, sql in server.ran], ["select 1"])
check("unknown level", attempt(lambda: pg(isolation_level="SOME")), "ArgumentError")
check("sqlite level", attempt(lambda: sa.create_engine("sqlite://", isolation_level="READ COMMITTED")), "ArgumentError")

# A shared lock with an option: MySQL takes it after the newer words only, and
# MariaDB knows only the older ones.
for name, words in (("mysql", "FOR SHARE"), ("mariadb", "LOCK IN SHARE MODE")):
    lock = sa._dialect_for(sa.make_url(name + "://h/d")).for_update_clause
    check(name + " nowait", lock(True, True, False), " " + words + " NOWAIT")
    check(name + " skip locked", lock(False, True, True), " " + words + " SKIP LOCKED")
    check(name + " shared", lock(False, True, False), " LOCK IN SHARE MODE")

if failures:
    print("\n".join(failures))
    sys.exit(1)
print("ok")
