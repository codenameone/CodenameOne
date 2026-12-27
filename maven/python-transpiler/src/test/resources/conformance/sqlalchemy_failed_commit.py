# A commit the database refuses, with a pool of one: the connection is free
# again, nothing of the transaction is stored, and the next one works.
import sys

from sqlalchemy import create_engine, exc, text
from sqlalchemy.orm import Session
from sqlalchemy.pool import QueuePool

url = sys.argv[1] if len(sys.argv) > 1 else "sqlite://"
engine = create_engine(url, poolclass=QueuePool, pool_size=1, max_overflow=0, pool_timeout=5)
sqlite = engine.dialect.name == "sqlite"
# MySQL checks a foreign key at once, so there it is the insert that is refused.
deferred = " DEFERRABLE INITIALLY DEFERRED" if engine.dialect.name in ("sqlite", "postgresql") else ""

with engine.begin() as c:
    c.execute(text("CREATE TABLE owner (id INTEGER PRIMARY KEY)"))
    c.execute(text("CREATE TABLE pet (id INTEGER PRIMARY KEY, owner_id INTEGER, "
                   "FOREIGN KEY (owner_id) REFERENCES owner (id)" + deferred + ")"))
if sqlite:
    raw = engine.raw_connection()
    cursor = raw.cursor()
    cursor.execute("PRAGMA foreign_keys = ON")
    raw.close()


def stray(n):
    try:
        with engine.begin() as c:
            c.execute(text("INSERT INTO pet VALUES (:id, 99)"), {"id": n})
        return "stored"
    except exc.IntegrityError:
        return "refused"


print([stray(n) for n in range(3)])
with Session(engine) as s:
    try:
        s.execute(text("INSERT INTO pet VALUES (7, 99)"))
        s.commit()
        print("stored")
    except exc.IntegrityError:
        s.rollback()
        print("refused", s.execute(text("SELECT COUNT(*) FROM pet")).scalar())
with Session(engine) as s:
    s.execute(text("INSERT INTO owner VALUES (1)"))
    s.execute(text("INSERT INTO pet VALUES (1, 1)"))
    s.commit()
with Session(engine) as s:
    print("pets", s.execute(text("SELECT COUNT(*) FROM pet")).scalar())
raw = engine.raw_connection()
cursor = raw.cursor()
cursor.execute("SELECT owner_id FROM pet")
print("raw", [tuple(r) for r in cursor.fetchall()])
raw.close()


def cut_off():
    # What a server restart does to an idle connection.
    if sqlite:
        return
    pg = engine.dialect.name == "postgresql"
    with Session(engine) as s:
        pid = s.execute(text("SELECT pg_backend_pid()" if pg else "SELECT CONNECTION_ID()")).scalar()
    other = create_engine(url)
    with other.connect() as c:
        c.execute(text("SELECT pg_terminate_backend(%d)" % pid if pg else "KILL %d" % pid))
    other.dispose()


# SQLAlchemy itself needs pool_pre_ping for this, so CPython runs it on SQLite alone.
cut_off()
with Session(engine) as s:
    print("after losing the connection", s.execute(text("SELECT COUNT(*) FROM pet")).scalar())
