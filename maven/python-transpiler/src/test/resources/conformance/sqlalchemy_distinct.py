# distinct() over a column, as an aggregate's argument and as a method,
# next to Select.distinct().
from sqlalchemy import Column, Integer, MetaData, String, Table, create_engine, distinct, func, insert, select

metadata = MetaData()
runs = Table("runs", metadata, Column("id", Integer, primary_key=True), Column("who", String(20)),
             Column("day", String(10)))
engine = create_engine("sqlite://")
metadata.create_all(engine)
with engine.connect() as conn:
    for i, (who, day) in enumerate([("a", "d1"), ("a", "d1"), ("a", "d2"), ("b", "d1")]):
        conn.execute(insert(runs).values(id=i + 1, who=who, day=day))
    print(conn.execute(select(func.count(distinct(runs.c.day)))).scalar())
    print(conn.execute(select(func.count(runs.c.day.distinct())).where(runs.c.who == "a")).scalar())
    print(conn.execute(select(func.count(runs.c.day))).scalar())
    print(sorted(r[0] for r in conn.execute(select(runs.c.who).distinct())))
