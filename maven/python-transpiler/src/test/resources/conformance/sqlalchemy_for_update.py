# Session.get() with a lock and populate_existing, as a server reads a row that
# others change: what is stored, not what the session remembers.
from sqlalchemy import ForeignKey, Integer, String, create_engine, select
from sqlalchemy.dialects import mysql, postgresql, sqlite
from sqlalchemy.orm import DeclarativeBase, Mapped, Session, mapped_column, relationship


class Base(DeclarativeBase):
    pass


class Row(Base):
    __tablename__ = "item"
    id: Mapped[int] = mapped_column(Integer, primary_key=True)
    name: Mapped[str] = mapped_column(String(20))
    size: Mapped[int] = mapped_column(Integer)


class Box(Base):
    __tablename__ = "box"
    id: Mapped[int] = mapped_column(Integer, primary_key=True)
    things: Mapped[list["Thing"]] = relationship(back_populates="box")


class Thing(Base):
    __tablename__ = "thing"
    id: Mapped[int] = mapped_column(Integer, primary_key=True)
    box_id: Mapped[int] = mapped_column(ForeignKey("box.id"))
    box: Mapped["Box"] = relationship(back_populates="things")


engine = create_engine("sqlite://")
Base.metadata.create_all(engine)
table = Row.__table__


def behind(s, name):
    s.connection().execute(table.update().where(table.c.id == 1).values(name=name))


with Session(engine) as s:
    s.add(Row(id=1, name="first", size=1))
    s.commit()
    row = s.get(Row, 1)
    behind(s, "second")
    print("remembered", s.get(Row, 1).name)
    print("the same", s.get(Row, 1, populate_existing=True) is row, row.name)
    behind(s, "third")
    print("locked", s.get(Row, 1, with_for_update=True, populate_existing=True).name)
    row.size = 7
    print("what was not stored yet", s.get(Row, 1, populate_existing=True).size)
    behind(s, "fourth")
    print("select", s.scalars(select(Row)).one().name)
    print("select again", s.scalars(select(Row).execution_options(populate_existing=True)).one().name)
    print("none", s.get(Row, 2, with_for_update=True, populate_existing=True))
    print("not locked", s.get(Row, 1, with_for_update=None).name)
    s.commit()
    print("stored", row.name, row.size)
    # What a row refers to goes with its foreign key.
    s.add_all([Box(id=1), Box(id=2), Thing(id=1, box_id=1)])
    s.commit()
    thing = s.get(Thing, 1)
    print("in", thing.box.id, [t.id for t in thing.box.things])
    things = Thing.__table__
    s.connection().execute(things.update().values(box_id=2))
    print("moved", s.get(Thing, 1, populate_existing=True).box_id, thing.box.id)
    s.commit()
    print("stays", thing.box_id, thing.box.id)
    try:
        s.get(Row, 1, no_such_option=True)
    except TypeError:
        print("an unknown option is refused")

for dialect in (postgresql.dialect(), mysql.dialect(), sqlite.dialect()):
    for options in ({}, {"nowait": True}, {"skip_locked": True}, {"read": True}):
        sql = select(table.c.id).with_for_update(**options).compile(dialect=dialect)
        print(dialect.name, options, " ".join(str(sql).split()))
