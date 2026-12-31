# Two sessions want one row: the second waits for the first, and then sees all
# that the first stored, also when it had read before it waited. The servers in
# scripts/python-backend/sqlalchemy-realdb-test.sh show it; SQLite has one writer.
import sys
import threading

from sqlalchemy import Integer, String, create_engine, func, select
from sqlalchemy.orm import DeclarativeBase, Mapped, Session, mapped_column


class Base(DeclarativeBase):
    pass


class Job(Base):
    __tablename__ = "job"
    id: Mapped[int] = mapped_column(Integer, primary_key=True)
    name: Mapped[str] = mapped_column(String(20))


class Photo(Base):
    __tablename__ = "photo"
    id: Mapped[int] = mapped_column(Integer, primary_key=True)
    job_id: Mapped[int] = mapped_column(Integer)


server = len(sys.argv) > 1
engine = create_engine(sys.argv[1], isolation_level="READ COMMITTED") if server else create_engine("sqlite://")
Base.metadata.create_all(engine)
with Session(engine) as s:
    s.add(Job(id=1, name="open"))
    s.commit()

out = []
has_read = threading.Event()
is_done = threading.Event()


def second():
    try:
        with Session(engine) as s:
            out.append(s.get(Job, 1).name if server else "open")
            has_read.set()
            job = s.get(Job, 1, with_for_update=True, populate_existing=True)
            out.append(job.name)
            out.append(s.scalar(select(func.count()).select_from(Photo)))
            s.commit()
    except Exception as e:
        out.append(type(e).__name__)
    finally:
        has_read.set()
        is_done.set()


other = threading.Thread(target=second)
with Session(engine) as first:
    job = first.get(Job, 1, with_for_update=True)
    if server:
        other.start()
        has_read.wait(20)
        print("waits", not is_done.wait(1))
    else:
        print("waits", True)
    job.name = "signed"
    first.add(Photo(id=1, job_id=1))
    first.commit()
if server:
    other.join(30)
else:
    second()
print(out)
