"""``sqlalchemy.pool``: the pool classes, for code that names one.

The Codename One engine keeps one DB-API connection per engine already --
what SQLAlchemy's ``StaticPool`` and ``SingletonThreadPool`` do -- so an
in-memory SQLite database is one database for every session. These classes
exist so that ``create_engine(url, poolclass=StaticPool,
connect_args={"check_same_thread": False})``, the line every CPython server
and test needs for an in-memory database, runs unchanged here;
``create_engine`` accepts and ignores them.
"""

__all__ = ["Pool", "StaticPool", "SingletonThreadPool", "QueuePool", "NullPool", "AssertionPool"]


class Pool:
    """The base of the pool classes; never instantiated by the engine here."""

    def __init__(self, creator=None, **kw):
        self._creator = creator


class StaticPool(Pool):
    pass


class SingletonThreadPool(Pool):
    pass


class QueuePool(Pool):
    pass


class NullPool(Pool):
    pass


class AssertionPool(Pool):
    pass
