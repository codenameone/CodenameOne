# Python twin of record-entity-customer. Base is the declarative base that
# the record entity twins of this edition share, so their relationships line up.
from sqlalchemy import String
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column


class Base(DeclarativeBase):
    pass


# tag::record-entity-customer[]
class Customer(Base):
    __tablename__ = "customer"
    id: Mapped[int] = mapped_column(primary_key=True)
    name: Mapped[str] = mapped_column(String(200))
# end::record-entity-customer[]
