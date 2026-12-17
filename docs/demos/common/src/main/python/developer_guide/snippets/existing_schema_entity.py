# Python twin of existing-schema-entity: a class over a table an older schema
# already defines, so every column and table name is given explicitly.
from datetime import date, datetime
from typing import List, Optional
from sqlalchemy import Date, DateTime, ForeignKey, String, event
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column, relationship


class Base(DeclarativeBase):
    pass


# tag::existing-schema-entity[]
class LegacyCustomerTag(Base):
    __tablename__ = "legacy_customer_tag"
    id: Mapped[int] = mapped_column(primary_key=True)
    customer_no: Mapped[int] = mapped_column(ForeignKey("legacy_customer.customer_no"))
    tag: Mapped[str] = mapped_column(String(200))


class LegacyCustomer(Base):
    __tablename__ = "legacy_customer"
    id: Mapped[int] = mapped_column("customer_no", primary_key=True)     # <1>
    name: Mapped[str] = mapped_column("full_name", String(200), nullable=False)
    signed_up: Mapped[Optional[datetime]] = mapped_column("signed_up", DateTime)  # <2>
    birthday: Mapped[Optional[date]] = mapped_column(Date)
    last_seen: Mapped[Optional[datetime]] = mapped_column("last_seen", DateTime)  # <3>
    # The Java set is one row per tag.
    tags: Mapped[List[LegacyCustomerTag]] = relationship(                # <4>
        cascade="all, delete-orphan")


# The @PrePersist callback, as a before_insert listener. The default applies
# when the attribute is never set, which is when a new customer is inserted.
@event.listens_for(LegacyCustomer, "before_insert")
def defaults(mapper, connection, target):
    if target.signed_up is None:
        target.signed_up = datetime.now()  # <5>
# end::existing-schema-entity[]
