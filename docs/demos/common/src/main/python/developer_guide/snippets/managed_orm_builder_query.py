# Python twin of managed-orm-builder-query. The Customer and Order entities
# are declared here, outside the guide's region; the other managed-ORM twins
# import them.
from sqlalchemy import ForeignKey, String, select
from sqlalchemy.orm import DeclarativeBase, Mapped, joinedload, mapped_column, relationship


class Base(DeclarativeBase):
    pass


class Customer(Base):
    __tablename__ = "customer"
    id: Mapped[int] = mapped_column(primary_key=True)
    name: Mapped[str] = mapped_column(String(200))


class Order(Base):
    __tablename__ = "orders"
    id: Mapped[int] = mapped_column(primary_key=True)
    customer_id: Mapped[int] = mapped_column(ForeignKey("customer.id"))
    customer: Mapped[Customer] = relationship()


def snippet(session):
    # tag::managed-orm-builder-query[]
    orders = session.scalars(
        select(Order)
        .join(Order.customer)
        .where(Customer.name == "Alice")
        .order_by(Order.id)
        .limit(20)
        .options(joinedload(Order.customer))).all()
    # end::managed-orm-builder-query[]
    return orders
