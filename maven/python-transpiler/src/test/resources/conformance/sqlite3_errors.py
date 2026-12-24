# The exception class CPython picks from SQLite's result code, which the module
# reads from the engine's message.
import os
import sqlite3

# By its absolute path: a bare name opens in the platform's database
# directory on a device, which is not where open() puts a file.
notdb = os.path.abspath("notdb.sqlite")
with open(notdb, "w") as f:
    f.write("not a database, but long enough to be read as a header. " * 4)
c = sqlite3.connect(notdb)
print("connected")
try:
    c.execute("SELECT * FROM sqlite_master")
except sqlite3.Error as e:
    print(type(e).__name__, e, isinstance(e, sqlite3.DatabaseError))
c.close()

c = sqlite3.connect(":memory:")
# The server's engine quotes the statement after the message, in brackets: a
# statement with " [" in it, and a savepoint name with one, keep the message whole.
for sql in ("SELECT zeroblob(2000000000)", "SELECT * FROM nope", "SELECT json('{bad')",
            'SELECT "a [b" FROM nope', 'RELEASE "a [b"', "SELECT [x] FROM nope"):
    try:
        c.execute(sql).fetchall()
    except sqlite3.Error as e:
        print(type(e).__name__, e)
c.execute("CREATE TABLE t(x UNIQUE)")
c.execute("INSERT INTO t VALUES (1)")
try:
    c.execute("INSERT INTO t VALUES (1)")
except sqlite3.Error as e:
    print(type(e).__name__, e)
c.close()
