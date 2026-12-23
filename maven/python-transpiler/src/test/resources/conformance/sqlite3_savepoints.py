import sqlite3

# A savepoint outside a transaction opens one: SQLite starts it, and CPython's
# in_transaction reads the engine, so it says so. The DML inside it must not
# get an implicit BEGIN, and releasing the savepoint that opened the
# transaction commits it. SQLAlchemy's Session.begin_nested() is this shape.
con = sqlite3.connect(":memory:")
con.execute("CREATE TABLE t(x)")
print("start", con.in_transaction)
for i in range(3):
    # The same texts every time, as SQLAlchemy sends them.
    con.execute("SAVEPOINT sa_savepoint_1")
    print("savepoint", i, con.in_transaction)
    con.execute("INSERT INTO t VALUES (?)", (i,))
    con.execute("UPDATE t SET x = x WHERE x = ?", (i,))
    print("dml", i, con.in_transaction)
    con.execute("RELEASE SAVEPOINT sa_savepoint_1")
    print("released", i, con.in_transaction)
con.rollback()
print("kept by the release", con.execute("SELECT x FROM t ORDER BY x").fetchall())

# Nested: only the outermost release ends the transaction.
con.execute("SAVEPOINT a")
con.execute("SAVEPOINT b")
con.execute("INSERT INTO t VALUES (10)")
con.execute("RELEASE b")
print("inner released", con.in_transaction)
con.execute("RELEASE SAVEPOINT a")
print("outer released", con.in_transaction)

# Releasing an outer savepoint releases the ones inside it.
con.execute("SAVEPOINT a")
con.execute("SAVEPOINT b")
con.execute("SAVEPOINT c")
con.execute("RELEASE a")
print("released through", con.in_transaction)

# ROLLBACK TO keeps the savepoint and the transaction.
con.execute("SAVEPOINT a")
con.execute("INSERT INTO t VALUES (20)")
con.execute("SAVEPOINT b")
con.execute("ROLLBACK TO a")
print("rolled back to", con.in_transaction, con.execute("SELECT count(*) FROM t WHERE x = 20").fetchone())
con.execute("ROLLBACK TRANSACTION TO SAVEPOINT a")
con.execute("RELEASE a")
print("released after rollback to", con.in_transaction)

# Names compare without case, quoted or not.
con.execute('SAVEPOINT "Mixed Name"')
con.execute("INSERT INTO t VALUES (30)")
con.execute('RELEASE "mixed name"')
print("quoted", con.in_transaction)
con.execute("SAVEPOINT [Br]")
con.execute("RELEASE br ;")
print("bracketed", con.in_transaction)

# Inside a transaction someone else began, a release never ends it.
con.execute("INSERT INTO t VALUES (40)")
print("implicit", con.in_transaction)
con.execute("SAVEPOINT s")
con.execute("RELEASE s")
print("inside implicit", con.in_transaction)
con.commit()
print("committed", con.in_transaction)

# A commit or rollback ends a transaction a savepoint opened, savepoints and all.
con.execute("SAVEPOINT x")
con.execute("INSERT INTO t VALUES (50)")
con.commit()
print("commit ends it", con.in_transaction)
con.execute("SAVEPOINT y")
con.execute("INSERT INTO t VALUES (60)")
con.rollback()
print("rollback ends it", con.in_transaction, con.execute("SELECT count(*) FROM t WHERE x = 60").fetchone())
con.execute("SAVEPOINT y")
print("a fresh one", con.in_transaction)
con.execute("RELEASE y")
print("and its release", con.in_transaction)

# A name that is not open: the engine refuses, and nothing changes.
con.execute("SAVEPOINT p")
try:
    con.execute("RELEASE q")
except sqlite3.OperationalError as e:
    print("refused", type(e).__name__)
print("still open", con.in_transaction)
con.execute("RELEASE p")
print("closed", con.in_transaction)

# Through a cursor, and with isolation_level None (no implicit BEGIN at all).
cur = con.cursor()
cur.execute("SAVEPOINT c1")
print("cursor", con.in_transaction, cur.rowcount, cur.description)
cur.execute("RELEASE c1")
print("cursor released", con.in_transaction)
auto = sqlite3.connect(":memory:", isolation_level=None)
auto.execute("CREATE TABLE u(x)")
auto.execute("SAVEPOINT z")
print("isolation None", auto.in_transaction)
auto.execute("INSERT INTO u VALUES (1)")
auto.execute("RELEASE z")
print("isolation None released", auto.in_transaction)
# The name is read where the grammar puts it: no space before a quoted one, and
# a comment after it. A "to" in a comment does not make a ROLLBACK a ROLLBACK TO.
con.execute("SAVEPOINT q")
con.execute("INSERT INTO t VALUES (70)")
con.execute("SAVEPOINT r")
con.execute("INSERT INTO t VALUES (71)")
con.execute('ROLLBACK TO"r"')
print("unspaced", con.in_transaction, con.execute("SELECT count(*) FROM t WHERE x >= 70").fetchone())
con.execute("ROLLBACK TO[q]")
print("unspaced bracket", con.in_transaction, con.execute("SELECT count(*) FROM t WHERE x >= 70").fetchone())
con.execute("RELEASE q -- done")
print("released before a comment", con.in_transaction)
con.execute("INSERT INTO t VALUES (72)")
print("implicit again", con.in_transaction)
con.commit()
print("and committed", con.in_transaction, con.execute("SELECT count(*) FROM t WHERE x = 72").fetchone())
con.execute("SAVEPOINT w /* outer */")
con.execute("INSERT INTO t VALUES (80)")
con.execute("ROLLBACK -- go back to the start")
print("rollback before a comment", con.in_transaction, con.execute("SELECT count(*) FROM t WHERE x = 80").fetchone())
con.execute("SAVEPOINT v")
con.execute("RELEASE SAVEPOINT v /* x */;")
print("released before a block comment", con.in_transaction)

# executemany() runs DML only, and a transaction control statement is not DML.
for sql in ("SAVEPOINT m", "RELEASE m", "ROLLBACK TO m", "BEGIN", "COMMIT", "END", "ROLLBACK"):
    try:
        con.executemany(sql, [(), ()])
        print("executemany ran", sql)
    except sqlite3.ProgrammingError as e:
        print("executemany", sql, e, con.in_transaction)
# What it refuses is what SQLite calls read-only, a WITH read as its main
# statement; BEGIN IMMEDIATE and EXCLUSIVE take the write lock, and run.
for sql in ("BEGIN DEFERRED", "VALUES (3)", "WITH c(x) AS (SELECT 1) SELECT x FROM c",
            "WITH a(x) AS (SELECT 1), b AS MATERIALIZED (SELECT x FROM a) SELECT * FROM b",
            "EXPLAIN QUERY PLAN SELECT 1", "ATTACH ':memory:' AS a", "DETACH a", "PRAGMA user_version"):
    try:
        con.executemany(sql, [()])
        print("executemany ran", sql)
    except sqlite3.ProgrammingError:
        print("executemany refused", sql)
for sql in ("BEGIN IMMEDIATE", "begin exclusive transaction"):
    con.executemany(sql, [()])
    print("executemany", sql, con.in_transaction)
    con.commit()
con.executemany("WITH c(x) AS (SELECT ?) INSERT INTO t SELECT x FROM c", [(90,), (91,)])
print("with insert", con.in_transaction)
con.commit()
# A blank statement is read-only to SQLite; the parameters are iterated before
# anything else is looked at; and a statement that is not DML counts no rows.
for sql in ("", "-- nothing"):
    try:
        con.executemany(sql, [])
        print("executemany ran %r" % sql)
    except sqlite3.ProgrammingError:
        print("executemany refused %r" % sql)
try:
    con.executemany("SELECT 1", 5)
except TypeError:
    print("executemany iterates the parameters first")
cur = con.cursor()
cur.executemany("CREATE TABLE IF NOT EXISTS z(a)", [()])
print("ddl rowcount", cur.rowcount)
cur.executemany("WITH c(x) AS (SELECT ?) INSERT INTO t SELECT x FROM c", [(92,), (93,)])
print("with rowcount", cur.rowcount)
cur.executemany("INSERT INTO t VALUES (?)", [])
print("no rows", cur.rowcount)
cur.executemany("UPDATE t SET x = x WHERE x > ?", [(91,), (92,)])
print("updated", cur.rowcount)
con.commit()
print(sorted(r[0] for r in con.execute("SELECT x FROM t")))
