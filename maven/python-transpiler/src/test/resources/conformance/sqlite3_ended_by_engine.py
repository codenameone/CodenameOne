# A conflict or a trigger can make SQLite end the transaction by itself. The
# rollback that follows has nothing to do, and the next transaction is whole.
import sqlite3

db = sqlite3.connect(":memory:")
db.executescript("""
CREATE TABLE u (v INTEGER UNIQUE);
CREATE TABLE guarded (v INTEGER);
CREATE TRIGGER refuse BEFORE INSERT ON guarded BEGIN SELECT RAISE(ROLLBACK, 'refused'); END;
INSERT INTO u VALUES (1);
""")


def rows():
    return [r[0] for r in db.execute("SELECT v FROM u ORDER BY v")]


for ending in ("INSERT OR ROLLBACK INTO u VALUES (1)", "INSERT INTO guarded VALUES (1)"):
    db.execute("INSERT INTO u VALUES (2)")
    try:
        db.execute(ending)
    except sqlite3.DatabaseError:
        print("refused")
    db.rollback()
    print(db.in_transaction, rows())
    db.execute("INSERT INTO u VALUES (3)")
    print(db.in_transaction)
    db.rollback()
    print(rows())
    db.execute("INSERT INTO u VALUES (4)")
    db.commit()
    db.execute("DELETE FROM u WHERE v = 4")
    db.commit()

try:
    with db:
        db.execute("INSERT INTO u VALUES (5)")
        db.execute("INSERT OR ROLLBACK INTO u VALUES (1)")
except sqlite3.IntegrityError as e:
    print("with", type(e).__name__, rows())

# Going on after the failure is a transaction of its own.
for parameters in ((), (1,)):
    db.execute("INSERT INTO u VALUES (6)")
    try:
        db.execute("INSERT OR ROLLBACK INTO u VALUES (%s)" % ("?" if parameters else "1"), parameters)
    except sqlite3.IntegrityError:
        print("refused", db.in_transaction, rows())
    db.execute("INSERT INTO u VALUES (7)")
    db.rollback()
    print(rows())
    db.execute("INSERT INTO u VALUES (6)")
    try:
        db.executemany("INSERT OR ROLLBACK INTO u VALUES (?)", [(8,), (1,)])
    except sqlite3.IntegrityError:
        print("refused", db.in_transaction, rows())
    db.execute("INSERT INTO u VALUES (7)")
    db.commit()
    print(rows())
    db.execute("DELETE FROM u WHERE v = 7")
    db.commit()

# One that only fails the statement leaves the transaction open.
db.execute("INSERT INTO u VALUES (9)")
try:
    db.execute("INSERT INTO u VALUES (1)")
except sqlite3.IntegrityError:
    print("refused", db.in_transaction, rows())
db.rollback()
print(rows())

always = sqlite3.connect(":memory:", autocommit=False)
always.execute("CREATE TABLE u (v INTEGER UNIQUE)")
always.execute("INSERT INTO u VALUES (1)")
always.commit()
try:
    always.execute("INSERT OR ROLLBACK INTO u VALUES (1)")
except sqlite3.IntegrityError:
    print("refused", always.in_transaction)
always.close()
try:
    always.execute("SELECT 1")
except sqlite3.ProgrammingError as e:
    print(e)

try:
    db.execute("ROLLBACK")
except sqlite3.OperationalError as e:
    print(e)
db.close()
