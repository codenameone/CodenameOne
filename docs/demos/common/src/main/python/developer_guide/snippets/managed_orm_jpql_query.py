# Python twin of managed-orm-jpql-query. The Python edition has no JPQL
# string: the same query is a select over the mapped Order and Customer, with
# the name bound as a parameter.
from sqlalchemy import bindparam, select
from developer_guide.snippets.managed_orm_builder_query import Customer, Order


def snippet(session):
    # tag::managed-orm-jpql-query[]
    orders = session.scalars(
        select(Order)
        .join(Order.customer)
        .where(Customer.name == bindparam("name"))
        .order_by(Order.id),
        {"name": "Alice"}).all()
    # end::managed-orm-jpql-query[]
    return orders
