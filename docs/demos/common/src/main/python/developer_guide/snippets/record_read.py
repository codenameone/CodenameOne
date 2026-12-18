# Python twin of record-read. Purchase is declared in record_entity_purchase.py.
from developer_guide.snippets.record_entity_purchase import Purchase


def snippet(session, purchase_id):
    # tag::record-read[]
    p = session.get(Purchase, purchase_id)
    customer_key = p.customer_id                       # no query
    has_one = p.customer_id is not None                # no query
    name = p.customer.name                             # reads the customer now
    reviewer = p.reviewer.name if p.reviewer is not None else "nobody"
    lines = len(p.lines)                               # reads the lines now
    # end::record-read[]
    return (customer_key, has_one, name, reviewer, lines)
