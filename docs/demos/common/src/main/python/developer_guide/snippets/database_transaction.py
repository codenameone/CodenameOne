# Python twin of database-transaction.


# tag::database-transaction[]
def move(db, source, target, cents):
    def work():
        db.execute("UPDATE account SET cents = cents - ? WHERE id = ?", [cents, source])
        db.execute("UPDATE account SET cents = cents + ? WHERE id = ?", [cents, target])

    db.transaction(work)
# end::database-transaction[]
