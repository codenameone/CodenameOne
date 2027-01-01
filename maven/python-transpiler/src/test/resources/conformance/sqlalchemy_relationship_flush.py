# What a flush writes for a relationship: the changes made through it, and
# nothing for what was only read.
from sqlalchemy import ForeignKey, Integer, create_engine, select, text
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import DeclarativeBase, Mapped, Session, mapped_column, relationship


class Base(DeclarativeBase):
    pass


class Box(Base):
    __tablename__ = "box"
    id: Mapped[int] = mapped_column(Integer, primary_key=True)
    things: Mapped[list["Thing"]] = relationship(back_populates="box", order_by="Thing.id")


class Thing(Base):
    __tablename__ = "thing"
    id: Mapped[int] = mapped_column(Integer, primary_key=True)
    n: Mapped[int] = mapped_column(Integer, default=0)
    box_id: Mapped[int | None] = mapped_column(ForeignKey("box.id"))
    box: Mapped["Box"] = relationship(back_populates="things")


engine = create_engine("sqlite://")
Base.metadata.create_all(engine)
things = Thing.__table__


def stored(s):
    return [tuple(r) for r in s.execute(select(things.c.id, things.c.box_id).order_by(things.c.id))]


def behind(s, box):
    s.connection().execute(things.update().where(things.c.id == 1).values(box_id=box))


def refreshed(s, b, t):
    behind(s, 2)
    print("row", s.get(Thing, 1, populate_existing=True).box_id, "list", [x.id for x in b.things])


def refreshed_and_changed(s, b, t):
    refreshed(s, b, t)
    t.n = 5


def refreshed_and_added(s, b, t):
    refreshed(s, b, t)
    b.things.append(Thing(id=9))


def key_list_loaded(s, b, t):
    t.box_id = 2


def key_both_loaded(s, b, t):
    print("box", t.box.id)
    t.box_id = 2


def key_none(s, b, t):
    print("box", t.box.id)
    t.box_id = None


def object_set(s, b, t):
    t.box = s.get(Box, 2)
    print("list", [x.id for x in b.things])


def object_none(s, b, t):
    print("box", t.box.id)
    t.box = None


def removed(s, b, t):
    b.things.remove(t)


def appended(s, b, t):
    c = s.get(Box, 2)
    c.things.append(t)
    s.flush()
    print("from", [x.id for x in b.things], "to", [x.id for x in c.things])


def replaced(s, b, t):
    b.things = [Thing(id=9)]


def new_box(s, b, t):
    t.box = Box(id=9)


def new_box_with(s, b, t):
    s.add(Box(id=9, things=[t]))


def twice(s, b, t):
    t.box = s.get(Box, 2)
    s.flush()
    print("flushed", stored(s))
    t.box = b
    s.flush()
    print("back", stored(s))
    b.things.remove(t)


def flushed_then_key(s, b, t):
    t.box = s.get(Box, 2)
    s.flush()
    t.box_id = 1


def rolled_back(s, b, t):
    t.box = s.get(Box, 2)
    s.flush()
    s.rollback()
    print("after", t.box_id, t.box.id, [x.id for x in b.things])


def expired_then_appended(s, b, t):
    s.commit()
    c = s.get(Box, 2)
    c.things.append(t)
    s.flush()
    print("to", [x.id for x in c.things])


def set_again(s, b, t):
    print("box", t.box.id)
    behind(s, 2)
    s.expire(t)
    t.box = b


def added_again(s, b, t):
    c = Box(id=9, things=[Thing(id=9)])
    s.add(c)
    s.flush()
    s.rollback()
    s.add(c)


for keep in (True, False):
    for change in (refreshed, refreshed_and_changed, refreshed_and_added, key_list_loaded, key_both_loaded,
                   key_none, object_set, object_none, removed, appended, replaced, new_box, new_box_with, twice,
                   flushed_then_key, rolled_back, expired_then_appended, set_again, added_again):
        with Session(engine, expire_on_commit=not keep) as s:
            s.execute(things.delete())
            s.execute(Box.__table__.delete())
            s.add_all([Box(id=1), Box(id=2), Thing(id=1, box_id=1), Thing(id=2, box_id=1)])
            s.commit()
        with Session(engine, expire_on_commit=not keep) as s:
            b = s.get(Box, 1)
            t = b.things[0]
            print(change.__name__)
            change(s, b, t)
            s.commit()
            print("  stored", stored(s), "key", t.box_id)


# One side only: nothing but the collection knows of the change.
class Shelf(Base):
    __tablename__ = "shelf"
    id: Mapped[int] = mapped_column(Integer, primary_key=True)
    books: Mapped[list["Book"]] = relationship(order_by="Book.id")


class Book(Base):
    __tablename__ = "book"
    id: Mapped[int] = mapped_column(Integer, primary_key=True)
    shelf_id: Mapped[int | None] = mapped_column(ForeignKey("shelf.id"))


Base.metadata.create_all(engine)
books = Book.__table__
with Session(engine) as s:
    s.add_all([Shelf(id=1, books=[Book(id=1), Book(id=2), Book(id=3)]), Shelf(id=2)])
    s.commit()
    one, two = s.get(Shelf, 1), s.get(Shelf, 2)
    first, second, third = one.books

    def rows():
        return [tuple(r) for r in s.execute(select(books.c.id, books.c.shelf_id).order_by(books.c.id))]

    one.books.remove(first)
    print("taken off", rows())
    one.books.remove(second)
    two.books.append(second)
    print("moved", rows())
    one.books = [first]
    print("replaced", rows())
    third.shelf_id = 1
    print("by key", rows(), [x.id for x in one.books])
    s.commit()
    print("read again", [x.id for x in one.books], [x.id for x in two.books])
    s.delete(one)
    s.commit()
    print("without a shelf", rows())

# A parent under another key: the children that were read know, and their rows
# are left to the database's ON UPDATE unless they are written anyway.
def only_read(s, b, t):
    pass


def with_a_new_one(s, b, t):
    b.things.append(Thing(id=9))


def and_changed(s, b, t):
    t.n = 5


def and_moved(s, b, t):
    t.box = s.get(Box, 2)


def and_moved_by_key(s, b, t):
    t.box_id = 2


def and_taken_out(s, b, t):
    b.things.remove(t)


def and_deleted(s, b, t):
    s.delete(t)


def changed_later(s, b, t):
    b.id = 3
    s.flush()
    print("  flushed", t.box_id, stored(s))
    t.n = 6


for loaded in ("list", "object", "both"):
    for change in (only_read, with_a_new_one, and_changed, and_moved, and_moved_by_key, and_taken_out, and_deleted,
                   changed_later):
        with Session(engine, expire_on_commit=False) as s:
            s.execute(things.delete())
            s.execute(Box.__table__.delete())
            s.add_all([Box(id=1), Box(id=2), Thing(id=1, box_id=1), Thing(id=2, box_id=1)])
            s.commit()
        with Session(engine, expire_on_commit=False) as s:
            t = s.get(Thing, 1)
            b = s.get(Box, 1)
            if loaded != "object":
                print("list", [x.id for x in b.things])
            if loaded != "list":
                print("box", t.box.id)
            print(loaded, change.__name__)
            change(s, b, t)
            b.id = 3
            s.flush()
            print("  renamed", t.box_id, stored(s))
            s.commit()
            print("  stored", t.box_id, stored(s))


# A row that was deleted stays so, whatever still holds the object.
def deleted(s, b, t):
    s.delete(t)


def deleted_and_flushed(s, b, t):
    s.delete(t)
    s.flush()
    b.things.append(Thing(id=9))


def deleted_and_rolled_back(s, b, t):
    s.delete(t)
    s.flush()
    s.rollback()
    s.get(Thing, 1).n = 7


def parent_deleted(s, b, t):
    s.delete(b)


for keep in (True, False):
    for change in (deleted, deleted_and_flushed, deleted_and_rolled_back, parent_deleted):
        with Session(engine) as s:
            s.execute(things.delete())
            s.execute(Box.__table__.delete())
            s.add_all([Box(id=1), Thing(id=1, box_id=1), Thing(id=2, box_id=1)])
            s.commit()
        with Session(engine, expire_on_commit=not keep) as s:
            b = s.get(Box, 1)
            t = s.get(Thing, 1)
            print("list", [x.id for x in b.things], change.__name__)
            change(s, b, t)
            print("  flushed", stored(s), len(s.new))
            s.commit()
            print("  stored", stored(s))
            s.commit()
            print("  again", stored(s), t in s)


# Tables made by somebody else, where the database checks the keys and has the
# children follow. One child has the key of its parent for its own.
class Crate(Base):
    __tablename__ = "crate"
    id: Mapped[int] = mapped_column(Integer, primary_key=True)
    items: Mapped[list["Item"]] = relationship(order_by="Item.id")
    labels: Mapped[list["Tag"]] = relationship()


class Item(Base):
    __tablename__ = "item"
    id: Mapped[int] = mapped_column(Integer, primary_key=True)
    n: Mapped[int] = mapped_column(Integer, default=0)
    crate_id: Mapped[int | None] = mapped_column(ForeignKey("crate.id"))


class Tag(Base):
    __tablename__ = "tag"
    id: Mapped[int] = mapped_column(ForeignKey("crate.id"), primary_key=True)
    n: Mapped[int] = mapped_column(Integer, default=0)


strict = create_engine("sqlite://")
with strict.connect() as c:
    c.execute(text("PRAGMA foreign_keys = ON"))
    print("checks", c.execute(text("PRAGMA foreign_keys")).scalar())
    c.execute(text("CREATE TABLE crate (id INTEGER PRIMARY KEY)"))
    c.execute(text("CREATE TABLE item (id INTEGER PRIMARY KEY, n INTEGER,"
                   " crate_id INTEGER REFERENCES crate(id) ON UPDATE CASCADE)"))
    c.execute(text("CREATE TABLE tag (id INTEGER PRIMARY KEY REFERENCES crate(id) ON UPDATE CASCADE, n INTEGER)"))
    c.commit()
items = Item.__table__
tags = Tag.__table__


def kept(s):
    return ([tuple(r) for r in s.execute(select(items.c.id, items.c.n, items.c.crate_id).order_by(items.c.id))],
            [tuple(r) for r in s.execute(select(tags.c.id, tags.c.n))])


with Session(strict) as s:
    s.add_all([Crate(id=1), Crate(id=2)])
    s.flush()
    s.add_all([Item(id=1, crate_id=1), Item(id=2, crate_id=1), Tag(id=1)])
    s.commit()
    # The children are read before their parent.
    first, tag = s.get(Item, 1), s.get(Tag, 1)
    crate = s.get(Crate, 1)
    print(len(crate.items), len(crate.labels))
    first.n = 5
    tag.n = 6
    crate.id = 3
    s.commit()
    print("followed", kept(s), first.crate_id)
with Session(strict) as s:
    crate = s.get(Crate, 3)
    first = crate.items[0]
    crate.id = 2
    try:
        s.flush()
    except IntegrityError:
        print("taken")
    s.rollback()
    first.crate_id = 2
    s.commit()
    print("after it failed", kept(s))
