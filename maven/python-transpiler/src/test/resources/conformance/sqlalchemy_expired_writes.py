# After expire_all (and commit, which expires), an object written without
# being read, one read then written, and a collection appended to are all
# flushed; objects only expired write nothing. A long session posting many
# rows stays linear: each flush looks only at what changed since.
from typing import List

from sqlalchemy import ForeignKey, Integer, String, create_engine, func, select
from sqlalchemy.orm import DeclarativeBase, Mapped, Session, mapped_column, relationship


class Base(DeclarativeBase):
    pass


class Account(Base):
    __tablename__ = "account"
    id: Mapped[int] = mapped_column(Integer, primary_key=True)
    balance: Mapped[int] = mapped_column(Integer)
    notes: Mapped[List["Note"]] = relationship(back_populates="account")


class Note(Base):
    __tablename__ = "note"
    id: Mapped[int] = mapped_column(Integer, primary_key=True)
    account_id: Mapped[int] = mapped_column(ForeignKey("account.id"))
    text: Mapped[str] = mapped_column(String(20))
    account: Mapped["Account"] = relationship(back_populates="notes")


engine = create_engine("sqlite://")
Base.metadata.create_all(engine)
with Session(engine) as s:
    a, b, c = Account(id=1, balance=10), Account(id=2, balance=20), Account(id=3, balance=30)
    s.add_all([a, b, c])
    s.commit()
    a.balance = 11
    s.flush()
    s.expire_all()
    print(b.balance)
    b.balance = b.balance + 1
    c.notes.append(Note(id=1, text="hello"))
    s.commit()
    for i in range(2, 400):
        s.add(Note(id=i, account_id=1, text="n%d" % i))
        s.flush()
        s.expire_all()
    s.commit()
with Session(engine) as s:
    print([(x.id, x.balance) for x in s.scalars(select(Account).order_by(Account.id))])
    print([n.text for n in s.get(Account, 3).notes])
    print(s.scalar(select(func.count()).select_from(Note)))
