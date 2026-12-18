from sqlalchemy import LargeBinary
from sqlalchemy.dialects import mysql, postgresql, sqlite

# MySQL's BLOB holds 64 KB, so a column for megabytes is sized by its length.
for n in (None, 100, 1000, 100000, 8 * 1024 * 1024, 2 ** 32 - 1):
    t = LargeBinary(n)
    print(n, t.compile(dialect=mysql.dialect()), t.compile(dialect=postgresql.dialect()),
          t.compile(dialect=sqlite.dialect()))
