"""``sqlalchemy.pool``: the pool classes, for code that names one.

``create_engine`` reads ``poolclass``, ``pool_size``, ``max_overflow`` and
``pool_timeout``; ``Engine`` says how. SQLite always has one connection. Under
``StaticPool`` it is everybody's at any time, transactions included, as in
SQLAlchemy; under any other class threads take it in turn. ``QueuePool`` with
``pool_size=1, max_overflow=0`` is that on CPython too, and is what a server
on an in-memory database wants.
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
