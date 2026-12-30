# Session.get() with a lock and populate_existing, as a server reads a row that
# others change: what is stored, not what the session remembers.
from sqlalchemy import Integer, String, create_engine, select
from sqlalchemy.dialects import mysql, postgresql, sqlite
from sqlalchemy.orm import DeclarativeBase, Mapped, Session, mapped_column


class Base(DeclarativeBase):
    pass


class Row(Base):
    __tablename__ = "item"
    id: Mapped[int] = mapped_column(Integer, primary_key=True)
    name: Mapped[str] = mapped_column(String(20))
    size: Mapped[int] = mapped_column(Integer)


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
    try:
        s.get(Row, 1, no_such_option=True)
    except TypeError:
        print("an unknown option is refused")

for dialect in (postgresql.dialect(), mysql.dialect(), sqlite.dialect()):
    for options in ({}, {"nowait": True}, {"skip_locked": True}, {"read": True},
                    {"read": True, "nowait": True}):
        sql = select(table.c.id).with_for_update(**options).compile(dialect=dialect)
        print(dialect.name, options, " ".join(str(sql).split()))
