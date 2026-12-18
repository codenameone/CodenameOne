# Table.primary_key is a constraint: its columns are read through .columns,
# and it is also iterated, indexed and tested for membership directly.
from sqlalchemy import Column, Integer, MetaData, String, Table, create_engine, insert, select, update
from sqlalchemy.orm import DeclarativeBase, Mapped, Session, mapped_column


class Base(DeclarativeBase):
    pass


class Card(Base):
    __tablename__ = "cards"
    id: Mapped[str] = mapped_column(String(20), primary_key=True)
    owner: Mapped[str] = mapped_column(String(20))


metadata = MetaData()
pair = Table("pair", metadata, Column("a", Integer, primary_key=True), Column("b", Integer, primary_key=True),
             Column("v", String(10)))

engine = create_engine("sqlite://")
Base.metadata.create_all(engine)
metadata.create_all(engine)

pk = Card.__table__.primary_key
column = list(pk.columns)[0]
print(column.name, len(pk), list(pk)[0] is column, "id" in pk.columns, "owner" in pk.columns)
print([c.name for c in pair.primary_key], [c.name for c in pair.primary_key.columns], len(pair.primary_key.columns))
print(bool(pair.primary_key))

with Session(engine) as s:
    s.add(Card(id="c1", owner="ann"))
    s.commit()
    print(s.execute(update(Card).where(column == "c1").values({column.name: "c1"})).rowcount)
    print(s.execute(update(Card).where(column == "zz").values({column.name: "zz"})).rowcount)
    s.commit()

with engine.connect() as conn:
    conn.execute(insert(pair).values(a=1, b=2, v="x"))
    print(conn.execute(select(pair.c.v).where(pair.primary_key.columns.a == 1)).scalar())
