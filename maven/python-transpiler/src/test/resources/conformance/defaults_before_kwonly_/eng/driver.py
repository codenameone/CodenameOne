# remote


class Cursor:
    def __init__(self, conn):
        self._left = ["x"]

    def fetchmany(self, size=None):
        out = self._left[:size]
        self._left = self._left[size:]
        return out


class Connection:
    def __init__(self, where):
        self.where = where

    def cursor(self):
        return Cursor(self)


def connect(where):
    return Connection(where)
