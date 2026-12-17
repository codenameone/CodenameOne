import builtin_driver as _builtin
from . import driver


def _rows(cur):
    out = []
    while True:
        batch = cur.fetchmany(2)
        if not batch:
            return out
        out.extend(batch)


class Engine:
    def __init__(self, builtin):
        self.builtin = builtin
        self._conn = None

    def _raw_connection(self):
        if self._conn is None:
            if self.builtin:
                self._conn = _builtin.connect("memory")
            else:
                self._conn = driver.connect("remote")
        return self._conn

    def rows(self):
        return _rows(self._raw_connection().cursor())
