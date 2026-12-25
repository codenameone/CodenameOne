import sqlite3

# total_changes is SQLite's own count: rows a trigger or a foreign key action
# changed are in it, and so is a statement led by WITH.
c = sqlite3.connect(":memory:")
print("connected", c.total_changes)
c.execute("CREATE TABLE p(id INTEGER PRIMARY KEY)")
c.execute("CREATE TABLE k(pid INTEGER REFERENCES p(id) ON DELETE CASCADE)")
c.execute("CREATE TABLE log(x)")
c.execute("CREATE TRIGGER tr AFTER INSERT ON p BEGIN INSERT INTO log VALUES (new.id); END")
c.execute("PRAGMA foreign_keys = ON")
print("ddl", c.total_changes)
cur = c.execute("WITH q(a) AS (VALUES (7)) INSERT INTO p SELECT a FROM q")
# Led by WITH: not DML to CPython, so no rowcount and no implicit BEGIN.
print("with", cur.rowcount, c.in_transaction, c.total_changes)
cur = c.execute("INSERT INTO p VALUES (8)")
print("trigger", cur.rowcount, c.total_changes)
c.execute("INSERT INTO k VALUES (8)")
c.execute("INSERT INTO k VALUES (8)")
cur = c.execute("DELETE FROM p WHERE id = 8")
print("cascade", cur.rowcount, c.total_changes)
c.commit()
c.executescript("WITH q(a) AS (VALUES (9)) INSERT INTO p SELECT a FROM q;")
print("script", c.total_changes)
print("fetchall after an insert", repr(c.execute("INSERT INTO log VALUES (0)").fetchall()))
c.close()
try:
    c.total_changes
except sqlite3.ProgrammingError as e:
    print("closed:", e)

# A RETURNING clause's rows: rowcount is 0 until the fetch that hands out the
# last of them, as SQLite counts the changes when the statement finishes.
for mode in ("legacy", False, True):
    print("== mode", mode)
    c = sqlite3.connect(":memory:") if mode == "legacy" else sqlite3.connect(":memory:", autocommit=mode)
    c.execute("CREATE TABLE t(id INTEGER PRIMARY KEY, x)")
    if mode is not True:
        c.commit()
    cur = c.cursor()
    for _ in range(2):
        # Twice: the second run is the one a cached plan would take.
        cur.execute("INSERT INTO t(x) VALUES (?) RETURNING id", (1,))
        print("insert", cur.rowcount, cur.description is not None)
        print(cur.fetchone(), cur.rowcount, cur.fetchone(), cur.rowcount)
    cur.execute("INSERT INTO t(x) VALUES (7), (8) RETURNING id")
    print("two", cur.rowcount, cur.fetchone(), cur.rowcount, cur.fetchone(), cur.rowcount, cur.fetchone(), cur.rowcount)
    cur.execute("UPDATE t SET x = x RETURNING id")
    print("update", cur.rowcount, len(cur.fetchall()), cur.rowcount)
    cur.execute("DELETE FROM t WHERE 0 RETURNING id")
    print("none", cur.rowcount, cur.description is not None, cur.fetchall())
    print("iterated", [r for r in c.execute("UPDATE t SET x = 1 WHERE id < 3 RETURNING id")])
    cur = c.cursor()
    try:
        cur.executemany("INSERT INTO t(x) VALUES (?) RETURNING id, x", [(1,), (2,), (3,)])
        print("no error")
    except sqlite3.InterfaceError as e:
        print("executemany:", e)
    print("after", cur.rowcount, cur.description is not None, cur.fetchall(), c.in_transaction)
    print("rows", c.execute("SELECT count(*) FROM t").fetchone())
    cur.executemany("INSERT INTO t(x) VALUES (?) RETURNING x", [(5,)])
    print("one set", cur.rowcount, cur.description is not None)
    print(cur.fetchone(), cur.rowcount, cur.fetchone(), cur.rowcount)
    cur.executemany("DELETE FROM t WHERE x = ? RETURNING x", [(99,), (5,)])
    print("last set's rows", cur.rowcount, cur.fetchall(), cur.rowcount)
    cur.executemany("INSERT INTO t(x) VALUES (?) RETURNING x", [])
    print("no sets", cur.rowcount, cur.description)
    cur.executemany("INSERT INTO t(x) VALUES (?)", [(1,), (2,)])
    print("plain", cur.rowcount, cur.description, cur.fetchall())
    c.close()

# executemany refuses what SQLite calls read-only. Of the pragmas, those that
# write the database header or the journal are not.
c = sqlite3.connect(":memory:", autocommit=True)
for p in ("user_version = 3", "user_version", "main.user_version = 4", "user_version(5)", '"user_version" = 6',
          "application_id = 7", "schema_version", "journal_mode", "journal_mode = memory", "wal_checkpoint",
          "incremental_vacuum", "foreign_keys = ON", "table_info(t)", "cache_size = 100", "busy_timeout = 10",
          "auto_vacuum"):
    try:
        cur = c.executemany("PRAGMA " + p, [()])
        print("pragma", p, "runs", cur.rowcount)
    except sqlite3.ProgrammingError as e:
        print("pragma", p, "refused:", e)
print("user_version", c.execute("PRAGMA user_version").fetchone())

# A statement still on its rows is stepped, not run again, by parameters with
# nothing to bind; parameters with something are checked, then refused.
def stepped(sql, sets, label):
    s = sqlite3.connect(":memory:", autocommit=True)
    s.execute("CREATE TABLE t(id INTEGER PRIMARY KEY, x, y)")
    cur = s.cursor()
    try:
        cur.executemany(sql, sets)
        r = "ok"
    except sqlite3.Error as e:
        r = type(e).__name__ + ": " + str(e)
    print(label, r, cur.rowcount, cur.fetchall(), cur.rowcount, s.execute("SELECT count(*) FROM t").fetchone()[0],
          s.total_changes)
    s.close()


for n in (2, 3, 4, 5):
    stepped("INSERT INTO t(x) VALUES (1) RETURNING id", [()] * n, "one row x%d" % n)
for n in (2, 3, 4, 7):
    stepped("INSERT INTO t(x) VALUES (1), (2) RETURNING id", [()] * n, "two rows x%d" % n)
stepped("INSERT INTO t(x) VALUES (1) RETURNING id", [(), {}], "an empty dict")
stepped("INSERT INTO t(x) VALUES (1) RETURNING id", [(), (1,)], "a value too many")
stepped("INSERT INTO t(x) VALUES (1) RETURNING id", [(), None], "None")
stepped("INSERT INTO t(x, y) VALUES (?, ?) RETURNING id", [(1, 1), (2, 3, 4)], "the wrong count")
stepped("INSERT INTO t(x, y) VALUES (?, ?) RETURNING id", [(1, 1), (object(), 1)], "an object first")
stepped("INSERT INTO t(x, y) VALUES (?, ?) RETURNING id", [(1, 1), (1, object())], "an object second")
stepped("INSERT INTO t(x) VALUES (:a) RETURNING id", [{"a": 1}, {}], "a missing name")
stepped("PRAGMA journal_mode", [(), (), ()], "a pragma x3")
stepped("DELETE FROM t RETURNING id", [(), ()], "no rows x2")
for args in (None, 5):
    try:
        c.execute("SELECT 1", args)
    except sqlite3.ProgrammingError as e:
        print("execute", args, e)
