# Python twin of record-entity-line.
from sqlalchemy import ForeignKey, String
from sqlalchemy.orm import Mapped, mapped_column, relationship
from developer_guide.snippets.record_entity_customer import Base


# tag::record-entity-line[]
class Line(Base):
    __tablename__ = "line"
    id: Mapped[int] = mapped_column(primary_key=True)
    label: Mapped[str] = mapped_column(String(200))
    purchase_id: Mapped[int] = mapped_column(ForeignKey("purchase.id"))
    purchase: Mapped["Purchase"] = relationship(back_populates="lines")
# end::record-entity-line[]
