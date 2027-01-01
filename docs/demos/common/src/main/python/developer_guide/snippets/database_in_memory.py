# Python twin of database-in-memory.
from java.com.codename1.db import Database


# tag::database-in-memory[]
def count_once():
    db = Database.openInMemory()
    try:
        db.execute("CREATE TABLE visit (id INTEGER PRIMARY KEY)")
        db.execute("INSERT INTO visit DEFAULT VALUES")
        return db.query("SELECT COUNT(*) FROM visit", lambda row: row.getLong(0), []).get(0)
    finally:
        db.close()
# end::database-in-memory[]
