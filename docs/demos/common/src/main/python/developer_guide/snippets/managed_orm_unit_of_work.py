# Python twin of managed-orm-unit-of-work. Customer is declared in
# managed_orm_builder_query.py.
from sqlalchemy.orm import Session
from developer_guide.snippets.managed_orm_builder_query import Customer


def snippet(engine, customer_id):
    # tag::managed-orm-unit-of-work[]
    session = Session(engine)
    try:
        customer = session.get(Customer, customer_id)
        customer.name = "Updated name"
        session.commit()
    finally:
        session.close()
    # end::managed-orm-unit-of-work[]
