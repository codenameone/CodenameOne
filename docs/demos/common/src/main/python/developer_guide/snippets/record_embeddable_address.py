# Python twin of record-embeddable-address. Like Geo, it is a value that an
# entity maps as columns.
from dataclasses import dataclass
from developer_guide.snippets.record_embeddable_geo import Geo


# tag::record-embeddable-address[]
@dataclass(frozen=True)
class Address:
    street: str
    city: str
    geo: Geo
# end::record-embeddable-address[]
