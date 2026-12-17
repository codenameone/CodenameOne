# Python twin of record-entity-purchase.
from typing import List, Optional
from sqlalchemy import ForeignKey, String
from sqlalchemy.orm import Mapped, mapped_column, relationship
from developer_guide.snippets.record_entity_customer import Base, Customer


# tag::record-entity-purchase[]
class PurchaseTag(Base):
    # The set of tags is one row per tag: a relationship, not a column.
    __tablename__ = "purchase_tag"
    id: Mapped[int] = mapped_column(primary_key=True)
    purchase_id: Mapped[int] = mapped_column(ForeignKey("purchase.id"))
    tag: Mapped[str] = mapped_column(String(64))


class Purchase(Base):
    __tablename__ = "purchase"
    id: Mapped[int] = mapped_column(primary_key=True)
    code: Mapped[str] = mapped_column(String(200))
    # A reference to the customer: the id is a column, the customer loads
    # when it is read.
    customer_id: Mapped[int] = mapped_column(ForeignKey("customer.id"))
    customer: Mapped[Customer] = relationship(foreign_keys=[customer_id],
                                              cascade="save-update")
    reviewer_id: Mapped[Optional[int]] = mapped_column(ForeignKey("customer.id"))
    reviewer: Mapped[Optional[Customer]] = relationship(foreign_keys=[reviewer_id])
    lines: Mapped[List["Line"]] = relationship(back_populates="purchase")
    tags: Mapped[List[PurchaseTag]] = relationship(cascade="all, delete-orphan")
    # Plain column: this edition has no optimistic lock mapping.
    version: Mapped[int] = mapped_column(nullable=False)
# end::record-entity-purchase[]
