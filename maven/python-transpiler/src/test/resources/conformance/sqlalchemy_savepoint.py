# Session.begin_nested(): a block that raises is rolled back to its
# savepoint and the work before it stays; one that ends normally is kept;
# a row rolled back is transient again and can be added once more.
from sqlalchemy import Integer, String, create_engine, func, select
from sqlalchemy.orm import DeclarativeBase, Mapped, Session, mapped_column


class Base(DeclarativeBase):
    pass


class Row(Base):
    __tablename__ = "row"
    id: Mapped[int] = mapped_column(Integer, primary_key=True)
    name: Mapped[str] = mapped_column(String(20))


def count(s):
    return s.scalar(select(func.count()).select_from(Row))


engine = create_engine("sqlite://")
Base.metadata.create_all(engine)
with Session(engine) as s:
    s.add(Row(id=1, name="outer"))
    s.flush()
    lost = Row(id=2, name="inner")
    try:
        with s.begin_nested():
            s.add(lost)
            s.flush()
            print("inside", count(s))
            raise ValueError("refused")
    except ValueError as e:
        print("raised", e)
    print("after rollback", count(s))
    with s.begin_nested():
        s.add(Row(id=3, name="kept"))
    print("after release", count(s))
    s.add(Row(id=2, name="again"))
    s.commit()
    print(sorted(r.name for r in s.scalars(select(Row))))
