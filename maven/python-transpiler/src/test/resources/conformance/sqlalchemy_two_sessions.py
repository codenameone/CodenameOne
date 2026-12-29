# Two sessions on two threads are two transactions: closing or rolling back
# one leaves what the other has not committed yet alone, and cannot see it.
import os
import sys
import tempfile
import threading

from sqlalchemy import String, create_engine, select, update
from sqlalchemy.orm import DeclarativeBase, Mapped, Session, mapped_column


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
        print("reads", len(seen), "stored", s.scalars(select(Room.state)).all())


# A file, or the server sqlalchemy-realdb-test.sh names. With a connection for
# each session the reader sees the old state; one that waits its turn sees the
# new. Neither may lose the write.
url = sys.argv[1] if len(sys.argv) > 1 else "sqlite:///" + os.path.join(tempfile.mkdtemp(), "two.db")
engine = create_engine(url)
Base.metadata.drop_all(engine)
overlap(engine)

# A session left open after reading holds up nobody.
left_open = Session(engine)
print(left_open.get(Room, "r").state)
done = []


def writer():
    with Session(engine) as s:
        s.add(Room(id="w", state="new"))
        s.commit()
    done.append(True)


t = threading.Thread(target=writer)
t.start()
t.join(4)
print("written", done)
left_open.close()

# A session inside another, on one thread.
with Session(engine) as outer:
    outer.get(Room, "r").state = "ended"
    outer.commit()
    with Session(engine) as inner:
        print("inner", inner.get(Room, "r").state)
        inner.get(Room, "w").state = "old"
        inner.commit()
    outer.expire_all()
    print("outer", outer.get(Room, "w").state)

# Two writers of one row: the second waits in the database for the first,
# which must be able to go on and commit.
wrote = threading.Event()


def second():
    wrote.wait(10)
    with Session(engine) as s:
        s.get(Room, "w").state += "+second"
        s.commit()


t = threading.Thread(target=second)
t.start()
with Session(engine) as s:
    s.execute(update(Room).where(Room.id == "w").values(state="first"))
    wrote.set()
    t.join(0.5)
    s.commit()
t.join(10)
with Session(engine) as s:
    print("both wrote", s.get(Room, "w").state in ("first+second", "old+second"), t.is_alive())
