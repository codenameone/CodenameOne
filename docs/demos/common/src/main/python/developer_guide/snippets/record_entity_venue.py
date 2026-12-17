# Python twin of record-entity-venue. Each embedded address is flattened into
# columns of the venue, and a property reads it back as an Address.
from sqlalchemy import Float, String
from sqlalchemy.orm import Mapped, mapped_column
from developer_guide.snippets.record_entity_customer import Base
from developer_guide.snippets.record_embeddable_address import Address
from developer_guide.snippets.record_embeddable_geo import Geo


# tag::record-entity-venue[]
class Venue(Base):
    __tablename__ = "venue"
    id: Mapped[int] = mapped_column(primary_key=True)
    name: Mapped[str] = mapped_column(String(200))
    home_street: Mapped[str] = mapped_column(String(200))
    home_city: Mapped[str] = mapped_column(String(200))
    home_lat: Mapped[float] = mapped_column(Float)
    home_lng: Mapped[float] = mapped_column(Float)
    billing_street: Mapped[str] = mapped_column(String(200))
    billing_city: Mapped[str] = mapped_column(String(200))
    billing_lat: Mapped[float] = mapped_column(Float)
    billing_lng: Mapped[float] = mapped_column(Float)
    # Plain column: this edition has no optimistic lock mapping.
    version: Mapped[int] = mapped_column(nullable=False)

    @property
    def home(self) -> Address:
        return Address(self.home_street, self.home_city,
                       Geo(self.home_lat, self.home_lng))

    @property
    def billing(self) -> Address:
        return Address(self.billing_street, self.billing_city,
                       Geo(self.billing_lat, self.billing_lng))
# end::record-entity-venue[]
