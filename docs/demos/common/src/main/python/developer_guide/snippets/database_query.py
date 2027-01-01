# Python twin of database-query.


# tag::database-query[]
def long_trails(db, km):
    return db.query("SELECT name FROM trail WHERE km > ? ORDER BY name",
                    lambda row: row.getString(0), [km])
# end::database-query[]
