# A sqlite3 Connection's own state across the autocommit modes: a commit that
# fails, isolation_level None, ending a transaction the SQL already ended, and
# a closed connection's attributes.
import sqlite3

L = sqlite3.LEGACY_TRANSACTION_CONTROL


def name(mode):
    return "legacy" if mode is L else str(mode)


def schema(mode):
    c = sqlite3.connect(":memory:", autocommit=True)
    c.execute("PRAGMA foreign_keys=ON")
    c.execute("CREATE TABLE p(id INTEGER PRIMARY KEY)")
    c.execute("CREATE TABLE k(p REFERENCES p(id) DEFERRABLE INITIALLY DEFERRED)")
    c.autocommit = mode
    return c


def count(c):
    return c.execute("SELECT count(*) FROM k").fetchone()[0]


# A commit that a deferred foreign key refuses. Whether the transaction
# outlives it depends on the engine; what follows it does not.
for mode in (L, False):
    c = schema(mode)
    c.execute("INSERT INTO k VALUES (5)")
    try:
        c.commit()
    except sqlite3.IntegrityError as e:
        print(name(mode), "failed commit", type(e).__name__)
    c.rollback()
    print(name(mode), "rollback after it", c.in_transaction, count(c))
    c.execute("INSERT INTO k VALUES (6)")
    print(name(mode), "the next insert is in a transaction", c.in_transaction)
    try:
        with c:
            pass
    except sqlite3.IntegrityError as e:
        print(name(mode), "with", type(e).__name__, c.in_transaction, count(c))
    c.execute("INSERT INTO p VALUES (1)")
    c.execute("INSERT INTO k VALUES (1)")
    c.commit()
    c.rollback()
    print(name(mode), "committed after", count(c))
    c.execute("INSERT INTO k VALUES (7)")
    try:
        c.commit()
    except sqlite3.IntegrityError:
        pass
    c.close()
    print(name(mode), "closed")

# The same through a COMMIT statement: the next INSERT is deferred again.
for mode in (L, False):
    c = schema(mode)
    c.execute("INSERT INTO k VALUES (5)")
    try:
        c.execute("COMMIT")
    except sqlite3.IntegrityError as e:
        print(name(mode), "failed COMMIT", type(e).__name__)
    c.rollback()
    print(name(mode), "rollback after the statement", c.in_transaction, count(c))
    c.execute("INSERT INTO k VALUES (6)")
    print(name(mode), "still deferred", c.in_transaction, count(c))
    c.rollback()
    c.close()

# And through the autocommit setter, which takes the mode before it commits.
c = schema(False)
c.execute("INSERT INTO k VALUES (5)")
try:
    c.autocommit = True
except sqlite3.IntegrityError as e:
    print("autocommit True", type(e).__name__, c.autocommit)
c.close()

# isolation_level None commits in every mode.
for mode in (L, False, True):
    c = sqlite3.connect(":memory:", autocommit=mode)
    c.execute("CREATE TABLE t(v)")
    if mode is True:
        c.execute("BEGIN")
    c.execute("INSERT INTO t VALUES (1)")
    c.isolation_level = None
    print(name(mode), "isolation None", c.in_transaction, end=" ")
    c.rollback()
    print(c.execute("SELECT count(*) FROM t").fetchone()[0], c.isolation_level)
    c.close()

# Under autocommit False, commit() and rollback() run their statement even
# when the SQL ended the transaction, and so refuse; nothing begins after.
c = sqlite3.connect(":memory:", autocommit=False)
c.execute("COMMIT")
for f in (c.commit, c.rollback):
    try:
        f()
        print(f.__name__, "ran", c.in_transaction)
    except sqlite3.OperationalError as e:
        print(f.__name__, "refused:", e, c.in_transaction)
c.execute("BEGIN")
c.commit()
print("and then again", c.in_transaction)
try:
    c.in_transaction = False
except AttributeError:
    print("in_transaction is read only")
try:
    c.total_changes = 3
except AttributeError:
    print("total_changes is read only")
c.close()

# A closed connection's attributes refuse as its methods do.
c = sqlite3.connect(":memory:")
c.execute("CREATE TABLE t(v)")
c.execute("INSERT INTO t VALUES (1), (2)")
print("total_changes", c.total_changes)
c.close()
for label, f in (("get autocommit", lambda: c.autocommit),
                 ("set autocommit", lambda: setattr(c, "autocommit", True)),
                 ("set autocommit False", lambda: setattr(c, "autocommit", False)),
                 ("get in_transaction", lambda: c.in_transaction),
                 ("get isolation_level", lambda: c.isolation_level),
                 ("set isolation_level None", lambda: setattr(c, "isolation_level", None)),
                 ("get total_changes", lambda: c.total_changes)):
    try:
        print(label, "answers", f())
    except sqlite3.ProgrammingError as e:
        print(label, "ProgrammingError", e)
print("row_factory", c.row_factory)
