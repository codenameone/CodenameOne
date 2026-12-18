# Index in a Table and in a model's __table_args__: created with the table,
# a unique one enforced, and the trailing keyword dict of __table_args__
# left out of the schema items.
from sqlalchemy import Column, Index, Integer, MetaData, String, Table, create_engine, func, insert, select, text
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import DeclarativeBase, Mapped, Session, mapped_column


class Base(DeclarativeBase):
    pass


class Entry(Base):
    __tablename__ = "entry"
    __table_args__ = (Index("entry_key", "key", unique=True), Index("entry_time", "created_at"), {})
    id: Mapped[int] = mapped_column(Integer, primary_key=True)
    key: Mapped[str] = mapped_column(String(40))
    created_at: Mapped[int] = mapped_column(Integer)


metadata = MetaData()
runs = Table("runs", metadata, Column("id", Integer, primary_key=True), Column("who", String(20)),
             Index("runs_who", "who"))
engine = create_engine("sqlite://")
Base.metadata.create_all(engine)
metadata.create_all(engine)
with engine.connect() as conn:
    names = conn.execute(text("SELECT name FROM sqlite_master WHERE type = 'index' AND name NOT LIKE 'sqlite_%'"
                              " ORDER BY name")).fetchall()
    print([n[0] for n in names])
    conn.execute(insert(runs).values(id=1, who="a"))
    print(conn.execute(text("SELECT COUNT(*) FROM runs")).scalar())
with Session(engine) as s:
    s.add(Entry(id=1, key="k", created_at=1))
    s.commit()
    s.add(Entry(id=2, key="k", created_at=2))
    try:
        s.commit()
        print("duplicate kept")
    except IntegrityError:
        s.rollback()
        print("duplicate refused")
    print(s.scalar(select(func.count()).select_from(Entry)))
