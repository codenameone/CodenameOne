class Cursor:
    def __init__(self, conn):
        self._rows = [(conn.where, 1), (conn.where, 2), (conn.where, 3)]

    def fetchmany(self, size=None):
        out = self._rows[:size]
        del self._rows[:size]
        return out


class Connection:
    def __init__(self, where, timeout, *, mode=None):
        self.where = where
        self.timeout = timeout
        self.mode = mode

    def cursor(self, factory=Cursor):
        return factory(self)


# The class default sits before a keyword-only parameter, as in sqlite3's
# connect(): it must type `factory`, not the float before it.
def connect(where, timeout=5.0, factory=Connection, *, mode=None):
    return factory(where, timeout, mode=mode)
