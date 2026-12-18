from sqlalchemy import Column, Double, Float, Integer, MetaData, Table, Text, create_engine, insert, select
from sqlalchemy.dialects import mysql, postgresql, sqlite
from sqlalchemy.dialects.mysql import LONGTEXT

# A coordinate needs eight bytes: FLOAT is single precision on MySQL.
for t in (Float(), Double()):
    print(t.compile(dialect=mysql.dialect()), t.compile(dialect=postgresql.dialect()),
          t.compile(dialect=sqlite.dialect()))

# MySQL's TEXT holds 64 KB; TEXT(n) is not valid on PostgreSQL, so a large
# text column is a variant.
big = Text().with_variant(LONGTEXT(), "mysql", "mariadb")
print(big.compile(dialect=mysql.dialect()), big.compile(dialect=postgresql.dialect()),
      big.compile(dialect=sqlite.dialect()))
print(LONGTEXT().compile(dialect=mysql.dialect()))

engine = create_engine("sqlite://")
meta = MetaData()
rows = Table("rows", meta, Column("id", Integer, primary_key=True), Column("lat", Double),
             Column("body", big))
meta.create_all(engine)
with engine.begin() as conn:
    conn.execute(insert(rows).values(id=1, lat=45.5231, body="x" * 70000))
    for r in conn.execute(select(rows.c.lat, rows.c.body)):
        print(r[0], len(r[1]))
