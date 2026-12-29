# A pool of one: sessions on two threads take the one connection of an
# in-memory database in turn, so neither's rollback undoes the other's work.
import threading

from sqlalchemy import String, create_engine, select
from sqlalchemy.orm import DeclarativeBase, Mapped, Session, mapped_column
from sqlalchemy.pool import QueuePool


class Base(DeclarativeBase):
    pass


class Room(Base):
    __tablename__ = "room"
    id: Mapped[str] = mapped_column(String(8), primary_key=True)
    state: Mapped[str] = mapped_column(String(16))


def overlap(engine):
    Base.metadata.create_all(engine)
    with Session(engine) as s:
        s.add(Room(id="r", state="scheduled"))
        s.commit()
    flushed = threading.Event()
    seen = []

    def reader():
        flushed.wait(10)
        with Session(engine) as other:
            seen.append(other.get(Room, "r").state)

    t = threading.Thread(target=reader)
    t.start()
    with Session(engine) as s:
        s.get(Room, "r").state = "live"
        s.flush()
        flushed.set()
        # Long enough for the reader to finish, or to be waiting its turn.
        t.join(0.5)
        s.commit()
    t.join(10)
    with Session(engine) as s:
        print("reader saw", seen, "stored", s.scalars(select(Room.state)).all())


# One connection that sessions take in turn: the reader waits for the commit.
overlap(create_engine("sqlite://", poolclass=QueuePool, pool_size=1, max_overflow=0,
                      connect_args={"check_same_thread": False}))
