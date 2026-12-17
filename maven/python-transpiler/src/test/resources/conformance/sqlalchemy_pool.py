# create_engine with a poolclass, as CPython code sharing an in-memory
# SQLite database between sessions writes it: every session sees one database.
from sqlalchemy import create_engine, String, select
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column, Session
from sqlalchemy.pool import StaticPool, NullPool, QueuePool, SingletonThreadPool, Pool


class Base(DeclarativeBase):
    pass


class Item(Base):
    __tablename__ = "item"
    id: Mapped[str] = mapped_column(String(8), primary_key=True)


engine = create_engine("sqlite://", poolclass=StaticPool, connect_args={"check_same_thread": False})
Base.metadata.create_all(engine)
with Session(engine) as s:
    s.add(Item(id="a"))
    s.commit()
with Session(engine) as s:
    print(s.scalars(select(Item.id)).all())
print([issubclass(c, Pool) for c in (StaticPool, NullPool, QueuePool, SingletonThreadPool)])
