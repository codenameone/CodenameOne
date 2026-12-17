"""The mysql dialect; ``dialect()`` makes one, for ``compile(dialect=...)``."""

from .. import MySQLDialect as dialect
from .. import _LongText as LONGTEXT  # noqa: E402,F401
