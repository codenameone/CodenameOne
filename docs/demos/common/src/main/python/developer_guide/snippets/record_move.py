# Python twin of record-move. Customer and Purchase are declared in the
# record entity twins.
from developer_guide.snippets.record_entity_customer import Customer


def snippet(session, p, ada_id):
    # tag::record-move[]
    ada = session.get(Customer, ada_id)
    p.customer = ada                 # the purchase now belongs to Ada
    p.reviewer = None                # and has no reviewer
    moved = session.merge(p)
    # end::record-move[]
    return moved
